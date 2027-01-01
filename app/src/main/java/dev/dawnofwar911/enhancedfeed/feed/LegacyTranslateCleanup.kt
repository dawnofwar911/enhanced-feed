/*
 * Copyright (C) 2027 dawnofwar911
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
import android.util.Log
import androidx.core.content.edit
import java.io.File

/**
 * Story Translate used Google ML Kit until January 2027; the app no longer includes it. Once, on
 * the first launch after the update, this removes what it left behind: the "translate_mobile_data"
 * setting and ML Kit's own files (its downloaded language models, about 30 MB each, and its
 * install id, config and settings), kept in the app's private storage under "com.google.mlkit."
 * names.
 * Plain file deletes, no ML Kit needed; anything missed is still removed when the app is.
 */
object LegacyTranslateCleanup {
    private const val TAG = "LegacyTranslateCleanup"
    private const val PREFS = "app_setup_cleanup"
    private const val KEY_DONE = "mlkit_translate_removed"
    private const val OLD_SETTING = "translate_mobile_data"
    private const val MLKIT_PREFIX = "com.google.mlkit."

    /** Runs the clean-up once; call off the main thread. */
    fun runOnce(context: Context) {
        val done = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (done.getBoolean(KEY_DONE, false)) return
        runCatching {
            val feed = context.getSharedPreferences(Backup.FILE_FEED, Context.MODE_PRIVATE)
            if (feed.contains(OLD_SETTING)) feed.edit { remove(OLD_SETTING) }
            var removed = 0
            for (dir in listOfNotNull(context.noBackupFilesDir, context.filesDir).distinct()) {
                dir.listFiles()?.filter { isMlKitLeftover(it.name) }?.forEach { f ->
                    if (f.deleteRecursively()) removed++
                }
            }
            // ML Kit's own settings files (shared_prefs/com.google.mlkit.*.xml), if it made any.
            File(context.dataDir, "shared_prefs").listFiles()?.filter { isMlKitLeftover(it.name) }?.forEach { f ->
                if (context.deleteSharedPreferences(f.name.removeSuffix(".xml"))) removed++
            }
            if (removed > 0) Log.i(TAG, "removed $removed ML Kit file(s) left by the old story Translate")
        }.onFailure { Log.w(TAG, "clean-up failed: ${it.javaClass.simpleName}") }
        done.edit { putBoolean(KEY_DONE, true) }
    }

    /** ML Kit's own files in the app's storage ("com.google.mlkit.translate.models", ".InstallationId", ...). */
    fun isMlKitLeftover(name: String): Boolean = name.startsWith(MLKIT_PREFIX)
}
