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
import android.content.Intent
import android.os.Process
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Origami's FoldDebugReport, cut to what a separate app has: the feed diagnostics and this
 * process's logcat now, shared as text through the share sheet (no zip or file provider).
 */
object FeedDebugReport {
    /** Logcat kept: the newest part, small enough to cross the share intent. */
    private const val MAX_LOG_CHARS = 200_000

    suspend fun share(context: Context) {
        val text = withContext(Dispatchers.IO) {
            buildString {
                append(runCatching { FeedDiagnostics.statusText(context) }.getOrElse { "diagnostics failed: $it\n" })
                appendLine()
                appendLine("---- logcat (this app) ----")
                append(ownLogcat())
            }
        }
        try {
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Enhanced Feed debug logs")
                .putExtra(Intent.EXTRA_TEXT, text)
            context.startActivity(Intent.createChooser(send, "Share Enhanced Feed debug logs"))
        } catch (t: Throwable) {
            Log.w(FeedDiagnostics.FEED_TAG, "debug report share failed", t)
            runCatching { Toast.makeText(context, "Couldn't open the share sheet", Toast.LENGTH_SHORT).show() }
        }
    }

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
