/*
 * Copyright (c) 2026 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedfeed.feed

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

private val Context.feedPrefsStore: DataStore<Preferences> by preferencesDataStore(name = "feed_prefs")

/**
 * The launcher-wide settings Origami's feed reads from PreferenceManager / PreferenceManager2,
 * kept here in one DataStore with the same keys and defaults:
 * - Glass & blur (pref_glassBlurEnabled, pref_glassBlurStyle, pref_glassBlurRadius), which decides
 *   whether the feed is frosted glass over the blurred wallpaper or Material surfaces.
 * - The football teams the strip follows (smartspace_football_teams, plus the older single-team
 *   smartspace_football_team_id / smartspace_football_league it migrates from).
 *
 * The feed's own state (sources, learning, hidden stories, strip switches, backdrop opacity) stays
 * in [FeedStore]'s "fold_feed" SharedPreferences exactly as in Origami.
 */
class FeedPrefs private constructor(context: Context) {

    private val store = context.applicationContext.feedPrefsStore

    class Pref<T>(private val store: DataStore<Preferences>, val key: Preferences.Key<T>, val default: T) {
        val flow: Flow<T> = store.data.map { it[key] ?: default }
        suspend fun get(): T = flow.first()
        suspend fun set(value: T) {
            store.edit { it[key] = value }
        }
        /** For the few places that need the value before the first frame (the window theme). */
        fun getBlocking(): T = runBlocking { get() }
    }

    val glassBlurEnabled = Pref(store, booleanPreferencesKey("pref_glassBlurEnabled"), false)
    val glassBlurStyle = Pref(store, stringPreferencesKey("pref_glassBlurStyle"), GLASS_STYLE_STANDARD)
    val glassBlurRadius = Pref(store, intPreferencesKey("pref_glassBlurRadius"), 24)

    // Origami's Glass & blur: copies a live wallpaper through Shizuku (see LiveWallpaperCapture),
    // and the frame rate of that copy (0 follows the display).
    val glassLiveWallpaperCapture = Pref(store, booleanPreferencesKey("pref_glassLiveWallpaperCapture"), false)
    val glassLiveWallpaperFps = Pref(store, intPreferencesKey("pref_glassLiveWallpaperFps"), 0)

    val smartspaceFootballTeamId = Pref(store, stringPreferencesKey("smartspace_football_team_id"), "367")
    val smartspaceFootballLeague = Pref(store, stringPreferencesKey("smartspace_football_league"), "all")
    val smartspaceFootballTeams = Pref(store, stringPreferencesKey("smartspace_football_teams"), "")

    /**
     * The Origami keys import_settings may fill (docs/LAUNCHER_INTEGRATION.md, section 6): glass &
     * blur and the followed football teams, by Origami's PreferenceManager / PreferenceManager2 names.
     */
    val importable: List<Pref<*>> by lazy {
        listOf(
            glassBlurEnabled, glassBlurStyle, glassBlurRadius, glassLiveWallpaperCapture, glassLiveWallpaperFps,
            smartspaceFootballTeamId, smartspaceFootballLeague, smartspaceFootballTeams,
        )
    }

    /** The stored value of each set key, by name (an unset key is absent). */
    suspend fun storedByName(): Map<String, Any?> = store.data.first().asMap().mapKeys { it.key.name }

    /** import_settings: writes [values] (key name to a value of the key's type) in one edit. */
    suspend fun writeImported(values: Map<String, Any>) {
        if (values.isEmpty()) return
        val byName = importable.associateBy { it.key.name }
        store.edit { p ->
            values.forEach { (name, value) ->
                val pref = byName[name] ?: return@forEach
                @Suppress("UNCHECKED_CAST")
                p[pref.key as Preferences.Key<Any>] = value
            }
        }
    }

    companion object {
        const val GLASS_STYLE_STANDARD = "standard"
        const val GLASS_STYLE_LIQUID = "liquid_glass"

        @Volatile private var instance: FeedPrefs? = null

        fun get(context: Context): FeedPrefs = instance ?: synchronized(this) {
            instance ?: FeedPrefs(context).also { instance = it }
        }
    }
}
