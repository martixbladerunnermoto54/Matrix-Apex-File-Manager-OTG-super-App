package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.AudioPlayerState
import com.example.data.AudioTrack
import com.example.data.RepeatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AudioPlaybackController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(AudioPlayerState())
    val state: StateFlow<AudioPlayerState> = _state.asStateFlow()

    private val _albumArtBitmap = MutableStateFlow<Bitmap?>(null)
    val albumArtBitmap: StateFlow<Bitmap?> = _albumArtBitmap.asStateFlow()

    private var player: ExoPlayer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var positionJob: Job? = null
    private var sleepTimerJob: Job? = null

    val eqPresets: Map<String, List<Int>> = mapOf(
        "Flat" to listOf(0, 0, 0, 0, 0),
        "Bass Boost" to listOf(700, 450, 100, 0, 150),
        "Vocal Clarity" to listOf(-200, 100, 550, 450, 200),
        "Rock" to listOf(500, 250, -150, 300, 600),
        "Pop" to listOf(-100, 300, 450, 200, -100),
        "Jazz" to listOf(350, 150, -100, 250, 400),
        "Electronic" to listOf(650, 350, 0, 350, 600)
    )

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val exo = ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) startPositionTicker() else positionJob?.cancel()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = exo.currentMediaItemIndex
                val q = _state.value.queue
                val track = q.getOrNull(idx)
                _state.update {
                    it.copy(
                        currentIndex = idx,
                        currentTrack = track,
                        durationMs = exo.duration.coerceAtLeast(track?.durationMs ?: 0L),
                        positionMs = 0L
                    )
                }
                if (track != null) loadAlbumArt(track)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    attachAudioEffects(exo.audioSessionId)
                    _state.update {
                        it.copy(durationMs = exo.duration.coerceAtLeast(it.currentTrack?.durationMs ?: 0L))
                    }
                }
            }
        })
        player = exo
        return exo
    }

    private fun attachAudioEffects(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        if (equalizer != null) return
        runCatching {
            val eq = Equalizer(0, sessionId)
            val bands = eq.numberOfBands.toInt().coerceIn(1, 5)
            val range = eq.bandLevelRange
            val freqs = List(bands) { b -> eq.getCenterFreq(b.toShort()) / 1000 }
            val levels = List(bands) { b -> eq.getBandLevel(b.toShort()).toInt() }
            eq.enabled = _state.value.eqEnabled
            equalizer = eq
            _state.update {
                it.copy(
                    eqBandFreqsHz = freqs,
                    eqBandLevels = levels,
                    eqMinLevelMb = range[0].toInt(),
                    eqMaxLevelMb = range[1].toInt()
                )
            }
        }
        runCatching {
            val bb = BassBoost(0, sessionId)
            bb.enabled = _state.value.eqEnabled && _state.value.bassBoostStrength > 0
            bassBoost = bb
        }
    }

    fun playQueue(tracks: List<AudioTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val exo = ensurePlayer()
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        val items = tracks.map { MediaItem.fromUri(Uri.parse(it.uriString)) }
        exo.setMediaItems(items, safeIdx, 0L)
        exo.prepare()
        exo.play()

        val active = tracks[safeIdx]
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIdx,
                currentTrack = active,
                durationMs = active.durationMs,
                positionMs = 0L,
                isPlaying = true
            )
        }
        loadAlbumArt(active)
        startPositionTicker()
    }

    fun addToQueue(track: AudioTrack) {
        val current = _state.value.queue
        if (current.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        val exo = ensurePlayer()
        exo.addMediaItem(MediaItem.fromUri(Uri.parse(track.uriString)))
        _state.update { it.copy(queue = it.queue + track) }
    }

    fun jumpToQueueIndex(index: Int) {
        val exo = player ?: return
        val q = _state.value.queue
        if (index !in q.indices) return
        exo.seekTo(index, 0L)
        exo.play()
        _state.update { it.copy(currentIndex = index, currentTrack = q[index], positionMs = 0L) }
        loadAlbumArt(q[index])
    }

    fun removeFromQueue(index: Int) {
        val exo = player ?: return
        val q = _state.value.queue.toMutableList()
        if (index !in q.indices) return
        q.removeAt(index)
        exo.removeMediaItem(index)
        val newIdx = exo.currentMediaItemIndex.coerceIn(-1, q.lastIndex)
        _state.update {
            it.copy(
                queue = q,
                currentIndex = newIdx,
                currentTrack = q.getOrNull(newIdx)
            )
        }
    }

    fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) exo.pause() else exo.play()
    }

    fun next() {
        val exo = player ?: return
        if (exo.hasNextMediaItem()) {
            exo.seekToNextMediaItem()
            exo.play()
        }
    }

    fun previous() {
        val exo = player ?: return
        if (exo.currentPosition > 3500L) {
            exo.seekTo(0L)
        } else if (exo.hasPreviousMediaItem()) {
            exo.seekToPreviousMediaItem()
            exo.play()
        } else {
            exo.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        val exo = player ?: return
        exo.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs) }
    }

    fun toggleShuffle() {
        val exo = ensurePlayer()
        val next = !_state.value.shuffleEnabled
        exo.shuffleModeEnabled = next
        _state.update { it.copy(shuffleEnabled = next) }
    }

    fun cycleRepeatMode() {
        val exo = ensurePlayer()
        val next = when (_state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        exo.repeatMode = when (next) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        _state.update { it.copy(repeatMode = next) }
    }

    fun setSpeedAndPitch(speed: Float, pitch: Float) {
        val s = speed.coerceIn(0.5f, 2.0f)
        val p = pitch.coerceIn(0.5f, 2.0f)
        player?.playbackParameters = PlaybackParameters(s, p)
        _state.update { it.copy(playbackSpeed = s, playbackPitch = p) }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        runCatching { equalizer?.enabled = enabled }
        runCatching { bassBoost?.enabled = enabled && _state.value.bassBoostStrength > 0 }
        _state.update { it.copy(eqEnabled = enabled) }
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) {
        val clamped = levelMb.coerceIn(_state.value.eqMinLevelMb, _state.value.eqMaxLevelMb)
        runCatching {
            equalizer?.let { eq ->
                if (bandIndex < eq.numberOfBands) {
                    eq.setBandLevel(bandIndex.toShort(), clamped.toShort())
                }
            }
        }
        _state.update { st ->
            val updated = st.eqBandLevels.toMutableList()
            if (bandIndex in updated.indices) updated[bandIndex] = clamped
            st.copy(eqBandLevels = updated, eqPresetName = "Custom", eqEnabled = true)
        }
        runCatching { equalizer?.enabled = true }
    }

    fun applyEqPreset(presetName: String) {
        val levels = eqPresets[presetName] ?: return
        runCatching {
            equalizer?.let { eq ->
                eq.enabled = true
                levels.forEachIndexed { i, lvl ->
                    if (i < eq.numberOfBands) {
                        val c = lvl.coerceIn(_state.value.eqMinLevelMb, _state.value.eqMaxLevelMb)
                        eq.setBandLevel(i.toShort(), c.toShort())
                    }
                }
            }
        }
        _state.update {
            it.copy(
                eqEnabled = true,
                eqPresetName = presetName,
                eqBandLevels = levels.take(it.eqBandLevels.size)
            )
        }
    }

    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = clamped > 0
                bb.setStrength(clamped.toShort())
            }
        }
        _state.update { it.copy(bassBoostStrength = clamped) }
    }

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerMinutes = 0, sleepTimerRemainingSec = 0L) }
            return
        }
        val totalSec = minutes * 60L
        _state.update { it.copy(sleepTimerMinutes = minutes, sleepTimerRemainingSec = totalSec) }
        sleepTimerJob = scope.launch {
            var remaining = totalSec
            while (remaining > 0L && isActive) {
                delay(1000L)
                remaining--
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
            }
            if (remaining <= 0L) {
                player?.pause()
                _state.update { it.copy(sleepTimerMinutes = 0, sleepTimerRemainingSec = 0L) }
            }
        }
    }

    fun stopAndClear() {
        positionJob?.cancel()
        sleepTimerJob?.cancel()
        player?.stop()
        player?.clearMediaItems()
        _albumArtBitmap.value = null
        _state.update {
            it.copy(
                currentTrack = null,
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L
            )
        }
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                val exo = player
                if (exo != null && exo.isPlaying) {
                    _state.update {
                        it.copy(
                            positionMs = exo.currentPosition.coerceAtLeast(0L),
                            durationMs = exo.duration.coerceAtLeast(it.durationMs)
                        )
                    }
                }
                delay(400L)
            }
        }
    }

    private fun loadAlbumArt(track: AudioTrack) {
        scope.launch(Dispatchers.IO) {
            val bmp = runCatching {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, Uri.parse(track.uriString))
                    val artBytes = mmr.embeddedPicture
                    if (artBytes != null) BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size) else null
                } finally {
                    mmr.release()
                }
            }.getOrNull()
            withContext(Dispatchers.Main) {
                _albumArtBitmap.value = bmp
            }
        }
    }

    fun release() {
        positionJob?.cancel()
        sleepTimerJob?.cancel()
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { player?.release() }
        equalizer = null
        bassBoost = null
        player = null
    }
}
