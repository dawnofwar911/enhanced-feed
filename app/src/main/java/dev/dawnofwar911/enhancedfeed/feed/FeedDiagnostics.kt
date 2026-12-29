/*
 * Copyright (c) 2024, Lawnchair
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Fold Launcher: what the Fold feed did last, for Settings > About > Copy feed diagnostics and the
 * shared debug logs. Plain fields written by the overlay and the repository; reading them never
 * fails and never touches the feed itself.
 */
object FeedDiagnostics {
    /** Logcat tag for every feed line (Origami used "FoldFeed"). */
    const val FEED_TAG = "EnhancedFeed"

    @Volatile var overlaySelected: Boolean? = null
    @Volatile var overlayEnabled: Boolean? = null
    @Volatile var overlayAttached = false
    @Volatile var workspaceHasOverlay: Boolean? = null
    @Volatile var panelBuilt = false
    @Volatile var progress = 0f
    @Volatile var lastAttachAt = 0L
    @Volatile var lastAttachReason = ""
    @Volatile var lastOpenAt = 0L
    @Volatile var lastOpenedAt = 0L
    @Volatile var lastRefreshAt = 0L
    @Volatile var lastRefreshResult = ""
    @Volatile var storiesCount = -1
    @Volatile var cardsCount = -1
    @Volatile var stripCount = -1
    @Volatile var recoveries = 0
    @Volatile var lastError = ""
    @Volatile var lastErrorAt = 0L

    fun error(message: String) {
        lastError = message
        lastErrorAt = System.currentTimeMillis()
    }

    private fun time(t: Long) = if (t <= 0L) "never" else SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(t))

    /** One "key: value" line each, safe to call from any thread. */
    fun statusText(context: Context): String {
        val glass = runCatching { FeedPrefs.get(context).glassBlurEnabled.getBlocking().toString() }.getOrElse { "? (${it.javaClass.simpleName})" }
        return buildString {
            appendLine("Enhanced Feed diagnostics ${time(System.currentTimeMillis())}")
            appendLine("glass background pref: $glass")
            appendLine("launcher overlay: ${if (overlayAttached) "attached ($lastAttachReason, ${time(lastAttachAt)})" else "not attached"}, panel built: $panelBuilt, progress: $progress, recoveries: $recoveries")
            appendLine("last open: ${time(lastOpenAt)}, last fully opened: ${time(lastOpenedAt)}")
            appendLine("last refresh: ${time(lastRefreshAt)} $lastRefreshResult")
            appendLine("stories: $storiesCount, cards: $cardsCount, strip items: $stripCount")
            appendLine("last error: ${if (lastError.isEmpty()) "none" else "${time(lastErrorAt)} $lastError"}")
        }
    }
}
