/*
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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
import android.net.Uri
import dev.dawnofwar911.enhancedfeed.BuildConfig
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.setup.SetupPrefs
import dev.dawnofwar911.enhancedfeed.update.UpdatePrefs
import dev.dawnofwar911.enhancedfeed.update.UpdateVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Backup & restore on the phone: gathers what [Backup] writes from the stores, reads and writes the
 * file the user picked through the Storage Access Framework, and applies a backup through each
 * store's own setters so the feed and settings change at once.
 */
object BackupIo {
    /** Writes a backup to [uri]; returns how many saved stories went in. */
    suspend fun export(context: Context, uri: Uri, linksOnly: Boolean): Int = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val store = FeedStore.get(app)
        val prefs = FeedPrefs.get(app)
        val raw = mapOf(
            Backup.FILE_FEED to store.storedValues(),
            Backup.FILE_PREFS to prefs.snapshot(),
            Backup.FILE_UPDATES to app.getSharedPreferences(Backup.FILE_UPDATES, Context.MODE_PRIVATE).all.toMap(),
            Backup.FILE_SETUP to app.getSharedPreferences(Backup.FILE_SETUP, Context.MODE_PRIVATE).all.toMap(),
        )
        val teams = GlanceFootballTeams.decode(
            prefs.smartspaceFootballTeams.get(),
            prefs.smartspaceFootballTeamId.get(),
            prefs.smartspaceFootballLeague.get(),
        )
        val saved = store.saved.value
        val content = Backup.Content(Backup.filterSettings(raw), store.sources.value, teams, saved, linksOnly, store.choices())
        val meta = Backup.Meta(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, System.currentTimeMillis())
        val text = Backup.encode(content, meta)
        val out = app.contentResolver.openOutputStream(uri, "wt") ?: error("can't write the file")
        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        saved.size
    }

    /** Reads the backup at [uri] (at most [MAX_BYTES]); nothing changes until [apply]. */
    suspend fun read(context: Context, uri: Uri): Backup.Parsed = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var tooBig = false
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_BYTES) {
                    tooBig = true
                    break
                }
            }
            if (tooBig) null else out.toString(Charsets.UTF_8.name())
        }
        if (text == null) Backup.Parsed.Error(Backup.Reason.NOT_A_BACKUP) else Backup.decode(text)
    }

    /**
     * Applies a backup: settings, topics and publications and football teams replace the current
     * ones (when the file has them); its saved stories, follows and mutes are added to the current ones.
     */
    suspend fun apply(context: Context, parsed: Backup.Parsed.Ok) {
        val app = context.applicationContext
        val store = FeedStore.get(app)
        val prefs = FeedPrefs.get(app)
        val c = parsed.content
        withContext(Dispatchers.IO) {
            store.importSettings(c.settings[Backup.FILE_FEED].orEmpty())
            prefs.importValues(c.settings[Backup.FILE_PREFS].orEmpty())
            c.settings[Backup.FILE_UPDATES]?.let { u ->
                (u["update_channel"] as? String)?.let { UpdatePrefs.setChannel(app, UpdateVersion.Channel.fromKey(it)) }
                (u["auto_check"] as? Boolean)?.let { UpdatePrefs.setAutoCheck(app, it) }
            }
            c.settings[Backup.FILE_SETUP]?.let { s ->
                (s["whats_new_enabled"] as? Boolean)?.let { SetupPrefs.setWhatsNewEnabled(app, it) }
                (s["health_card"] as? Boolean)?.let { SetupPrefs.setHealthCard(app, it) }
            }
            c.sources?.let { store.saveSources(Backup.mergeSources(it, FeedDefaults.sources(store.edition.value), FeedDefaults::forExistingInstall)) }
            c.footballTeams?.let { prefs.smartspaceFootballTeams.set(GlanceFootballTeams.encode(it)) }
            store.importSaved(c.saved)
            // Follows and mutes are added to the current ones (the learned scores stay as they are).
            c.choices?.let { store.importChoices(it) }
        }
    }

    /** A backup is a few hundred KB at most (500 saved stories); anything far bigger isn't one. */
    private const val MAX_BYTES = 8 * 1024 * 1024
}
