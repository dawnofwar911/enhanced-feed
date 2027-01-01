/*
 * Copyright (C) 2026 dawnofwar911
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
package dev.dawnofwar911.enhancedfeed.setup

import android.content.Context
import androidx.core.content.edit
import dev.dawnofwar911.enhancedfeed.BuildConfig
import dev.dawnofwar911.enhancedfeed.update.UpdateVersion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * First-run setup, What's new and health check state ("app_setup"). [init] runs in
 * Application.onCreate, before anything opens the feed's own store, so "has feed data" sees the
 * device as it was before this start.
 */
object SetupPrefs {
    private const val FILE = "app_setup"
    private const val KEY_STATE = "first_run"
    private const val KEY_LAST_SEEN = "whats_new_last_seen"
    private const val KEY_WHATS_NEW = "whats_new_enabled"
    private const val KEY_HEALTH = "health_card"
    private const val KEY_NOTES_BUILD = "notes_build"
    private const val KEY_NOTES_BODY = "notes_body"
    /** The commit of the build last seen (whats_new_last_seen), where the next Updates sheet's commits start. */
    private const val KEY_LAST_SEEN_SHA = "whats_new_last_seen_sha"
    /** The stable version whose release notes were last shown after an update. */
    private const val KEY_NOTES_VERSION = "whats_new_notes_version"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** This install's CI build number (0 for a local build). */
    val installedBuild: Int get() = UpdateVersion.installed(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME).build

    fun init(context: Context) {
        val p = prefs(context)
        if (p.contains(KEY_STATE) && p.contains(KEY_LAST_SEEN)) return
        val feed = context.getSharedPreferences("fold_feed", Context.MODE_PRIVATE)
        val hasFeedData = feed.contains("sources") || feed.contains("learning_v2") || feed.contains("last_launcher")
        @Suppress("DEPRECATION")
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val state = FirstRun.decide(p.getString(KEY_STATE, null), hasFeedData, info?.firstInstallTime ?: 0L, info?.lastUpdateTime ?: 0L)
        p.edit {
            putString(KEY_STATE, state.key)
            if (!p.contains(KEY_LAST_SEEN)) {
                val seen = WhatsNewGate.initialLastSeen(state, installedBuild)
                putInt(KEY_LAST_SEEN, seen)
                if (seen == installedBuild) markSeen(this, installedId)
            }
        }
    }

    fun state(context: Context): FirstRun.State = FirstRun.State.fromKey(prefs(context).getString(KEY_STATE, null)) ?: FirstRun.State.DONE

    fun markSetupDone(context: Context) = prefs(context).edit { putString(KEY_STATE, FirstRun.State.DONE.key) }

    fun whatsNewEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_WHATS_NEW, true)

    fun setWhatsNewEnabled(context: Context, on: Boolean) = prefs(context).edit { putBoolean(KEY_WHATS_NEW, on) }

    private val installedId: UpdateVersion.BuildId get() = UpdateVersion.installed(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)

    /** What to show once after an update ([AfterUpdate]) and where the build last seen was. */
    data class AfterUpdateSheet(val sheet: AfterUpdate.Sheet, val lastSeenBuild: Int, val lastSeenSha: String?)

    private fun markSeen(editor: android.content.SharedPreferences.Editor, installed: UpdateVersion.BuildId) {
        editor.putInt(KEY_LAST_SEEN, installed.build)
        if (installed.sha.isNotEmpty()) editor.putString(KEY_LAST_SEEN_SHA, installed.sha)
        if (installed.isStable) editor.putString(KEY_NOTES_VERSION, installed.version)
    }

    /**
     * Once per update, the one sheet to open now ([AfterUpdate]: the Updates sheet of commits for a
     * nightly, the release notes for a new stable release, or none), with where the last seen build
     * was. The build then counts as seen (its number, commit and stable version), whatever shows, so
     * a sheet opens in only one place (the reader or settings, whichever opens first) and never again.
     */
    fun takeAfterUpdate(context: Context): AfterUpdateSheet {
        val p = prefs(context)
        val installed = installedId
        val lastSeen = p.getInt(KEY_LAST_SEEN, installed.build)
        val lastSha = p.getString(KEY_LAST_SEEN_SHA, null)
        if (lastSeen >= installed.build) {
            // Seen already; keep its commit for the next update's list when it wasn't kept yet.
            if (lastSeen == installed.build && lastSha == null && installed.sha.isNotEmpty()) p.edit { putString(KEY_LAST_SEEN_SHA, installed.sha) }
            return AfterUpdateSheet(AfterUpdate.Sheet.NONE, lastSeen, lastSha)
        }
        val sheet = AfterUpdate.decide(
            enabled = whatsNewEnabled(context),
            setupPending = state(context) == FirstRun.State.PENDING,
            lastSeen = lastSeen,
            installed = installed,
            lastNotesVersion = p.getString(KEY_NOTES_VERSION, null),
        )
        p.edit { markSeen(this, installed) }
        return AfterUpdateSheet(sheet, lastSeen, lastSha)
    }

    @Volatile private var health: MutableStateFlow<Boolean>? = null

    /** Whether the settings home shows the health check (About › Help › Health check). */
    fun healthCard(context: Context): StateFlow<Boolean> = health ?: synchronized(this) {
        health ?: MutableStateFlow(prefs(context).getBoolean(KEY_HEALTH, true)).also { health = it }
    }

    fun setHealthCard(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(KEY_HEALTH, on) }
        (healthCard(context) as MutableStateFlow).value = on
    }

    /** The release notes of [build], when the updater or What's new has read them. */
    fun cachedNotes(context: Context, build: Int): String? {
        val p = prefs(context)
        return if (build > 0 && p.getInt(KEY_NOTES_BUILD, 0) == build) p.getString(KEY_NOTES_BODY, null) else null
    }

    fun cacheNotes(context: Context, build: Int, body: String) {
        if (build <= 0) return
        prefs(context).edit {
            putInt(KEY_NOTES_BUILD, build)
            putString(KEY_NOTES_BODY, body)
        }
    }
}
