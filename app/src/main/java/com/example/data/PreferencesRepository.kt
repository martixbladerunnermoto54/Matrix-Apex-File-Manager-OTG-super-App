package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.matrixDataStore: DataStore<Preferences> by preferencesDataStore(name = "matrix_apex_prefs")

data class UserPreferences(
    val appMode: AppMode = AppMode.SIMPLE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val viewLayout: ViewLayout = ViewLayout.LIST,
    val sortOption: SortOption = SortOption.NAME_ASC,
    val showHiddenFiles: Boolean = false,
    val safTreeUris: Set<String> = emptySet(),
    val playlists: List<AudioPlaylist> = emptyList()
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val APP_MODE = stringPreferencesKey("app_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val VIEW_LAYOUT = stringPreferencesKey("view_layout")
        val SORT_OPTION = stringPreferencesKey("sort_option")
        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden_files")
        val SAF_TREE_URIS = stringSetPreferencesKey("saf_tree_uris")
        val PLAYLISTS_JSON = stringPreferencesKey("audio_playlists_json")
    }

    val preferencesFlow: Flow<UserPreferences> = context.matrixDataStore.data.map { prefs ->
        UserPreferences(
            appMode = runCatching { AppMode.valueOf(prefs[Keys.APP_MODE] ?: AppMode.SIMPLE.name) }
                .getOrDefault(AppMode.SIMPLE),
            themeMode = runCatching { ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name) }
                .getOrDefault(ThemeMode.SYSTEM),
            viewLayout = runCatching { ViewLayout.valueOf(prefs[Keys.VIEW_LAYOUT] ?: ViewLayout.LIST.name) }
                .getOrDefault(ViewLayout.LIST),
            sortOption = runCatching { SortOption.valueOf(prefs[Keys.SORT_OPTION] ?: SortOption.NAME_ASC.name) }
                .getOrDefault(SortOption.NAME_ASC),
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN] ?: false,
            safTreeUris = prefs[Keys.SAF_TREE_URIS] ?: emptySet(),
            playlists = parsePlaylists(prefs[Keys.PLAYLISTS_JSON])
        )
    }

    suspend fun setAppMode(mode: AppMode) {
        context.matrixDataStore.edit { it[Keys.APP_MODE] = mode.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.matrixDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setViewLayout(layout: ViewLayout) {
        context.matrixDataStore.edit { it[Keys.VIEW_LAYOUT] = layout.name }
    }

    suspend fun setSortOption(option: SortOption) {
        context.matrixDataStore.edit { it[Keys.SORT_OPTION] = option.name }
    }

    suspend fun setShowHiddenFiles(show: Boolean) {
        context.matrixDataStore.edit { it[Keys.SHOW_HIDDEN] = show }
    }

    suspend fun addSafTreeUri(uriString: String) {
        context.matrixDataStore.edit { prefs ->
            val current = prefs[Keys.SAF_TREE_URIS]?.toMutableSet() ?: mutableSetOf()
            current.add(uriString)
            prefs[Keys.SAF_TREE_URIS] = current
        }
    }

    suspend fun removeSafTreeUri(uriString: String) {
        context.matrixDataStore.edit { prefs ->
            val current = prefs[Keys.SAF_TREE_URIS]?.toMutableSet() ?: mutableSetOf()
            current.remove(uriString)
            prefs[Keys.SAF_TREE_URIS] = current
        }
    }

    suspend fun savePlaylists(playlists: List<AudioPlaylist>) {
        context.matrixDataStore.edit { prefs ->
            prefs[Keys.PLAYLISTS_JSON] = serializePlaylists(playlists)
        }
    }

    private fun parsePlaylists(json: String?): List<AudioPlaylist> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                val idsArr = obj.optJSONArray("trackIds") ?: JSONArray()
                val ids = List(idsArr.length()) { j -> idsArr.getString(j) }
                AudioPlaylist(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    trackIds = ids
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun serializePlaylists(playlists: List<AudioPlaylist>): String {
        val arr = JSONArray()
        playlists.forEach { pl ->
            val obj = JSONObject().apply {
                put("id", pl.id)
                put("name", pl.name)
                put("trackIds", JSONArray(pl.trackIds))
            }
            arr.put(obj)
        }
        return arr.toString()
    }
}
