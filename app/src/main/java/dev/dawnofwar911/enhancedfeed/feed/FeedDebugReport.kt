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

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Process
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import dev.dawnofwar911.enhancedfeed.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Origami's FoldDebugReport, cut to what a separate app has: the feed diagnostics and this
 * process's logcat now, shared through the share sheet. The full report goes as a text file
 * (FileProvider, EXTRA_STREAM with a read grant), because a few hundred KB of logcat inline in the
 * intent can exceed the Binder transaction limit (TransactionTooLargeException) and the share sheet
 * never opens. The diagnostics header alone goes along as EXTRA_TEXT, for apps that only take text.
 *
 * The file: the diagnostics (version, device, Android version, the feed's state), then every stored
 * setting by file and key with secrets, locations and long values left out ([DebugRedaction]), then
 * this process's logcat with emails and coordinates taken out.
 */
object FeedDebugReport {
    /** Logcat kept in the file: the newest part. */
    private const val MAX_LOG_CHARS = 200_000

    private const val DIR = "debug_reports"
    private const val FILE_NAME = "enhanced-feed-debug.txt"

    suspend fun share(context: Context) {
        val report = withContext(Dispatchers.IO) {
            runCatching {
                val header = runCatching { FeedDiagnostics.statusText(context) }.getOrElse { "diagnostics failed: $it\n" }
                val dir = File(context.cacheDir, DIR).apply { mkdirs() }
                // One file, overwritten each time, so old reports don't pile up in the cache.
                val file = File(dir, FILE_NAME)
                file.bufferedWriter().use { w ->
                    w.write(header)
                    w.write("\n---- settings (secrets, locations and long values left out) ----\n")
                    w.write(runCatching { DebugRedaction.dump(settings(context)) }.getOrElse { "settings dump failed: $it\n" })
                    w.write("\n---- logcat (this app) ----\n")
                    w.write(DebugRedaction.text(ownLogcat()))
                }
                Report(summary(header), file)
            }
        }.getOrElse { t ->
            Log.w(FeedDiagnostics.FEED_TAG, "debug report couldn't be written", t)
            runCatching { Toast.makeText(context, R.string.debug_report_write_failed, Toast.LENGTH_SHORT).show() }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.debugreport", report.file)
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Enhanced Feed debug logs")
                .putExtra(Intent.EXTRA_TEXT, report.summary)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // ClipData carries the read grant through the chooser to the app picked.
            send.clipData = ClipData.newRawUri("Enhanced Feed debug logs", uri)
            val chooser = Intent.createChooser(send, "Share Enhanced Feed debug logs")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (t: Throwable) {
            Log.w(FeedDiagnostics.FEED_TAG, "debug report share failed", t)
            runCatching { Toast.makeText(context, R.string.debug_report_share_failed, Toast.LENGTH_SHORT).show() }
        }
    }

    private class Report(val summary: String, val file: File)

    /**
     * Every SharedPreferences file in this app's data directory and the feed_prefs DataStore, by file
     * name. Read only, from the IO dispatcher.
     */
    private suspend fun settings(context: Context): Map<String, Map<String, Any?>> {
        val out = sortedMapOf<String, Map<String, Any?>>()
        val dir = File(context.applicationInfo.dataDir, "shared_prefs")
        dir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }.orEmpty().forEach { f ->
            val name = f.name.removeSuffix(".xml")
            out[name] = runCatching { context.getSharedPreferences(name, Context.MODE_PRIVATE).all.toMap() }.getOrDefault(emptyMap())
        }
        out["feed_prefs (DataStore)"] = runCatching { FeedPrefs.get(context).snapshot() }.getOrDefault(emptyMap())
        return out
    }

    /** The diagnostics header for EXTRA_TEXT, capped well below the Binder limit. */
    internal fun summary(header: String, maxChars: Int = MAX_SUMMARY_CHARS): String =
        if (header.length <= maxChars) header else header.take(maxChars) + "\n… (full report in the attached file)\n"

    private const val MAX_SUMMARY_CHARS = 20_000

    private fun ownLogcat(): String = try {
        val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--pid=${Process.myPid()}")
            .redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { reader ->
            val sb = StringBuilder()
            val buf = CharArray(8192)
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                sb.append(buf, 0, n)
                if (sb.length > MAX_LOG_CHARS * 2) sb.delete(0, sb.length - MAX_LOG_CHARS)
            }
            if (sb.length > MAX_LOG_CHARS) sb.delete(0, sb.length - MAX_LOG_CHARS)
            sb.toString()
        }
        runCatching { process.destroy() }
        text
    } catch (t: Throwable) {
        "logcat dump failed: ${t.javaClass.name}: ${t.message}\n"
    }
}
