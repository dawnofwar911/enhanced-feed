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
import android.os.Build
import dev.dawnofwar911.enhancedfeed.BuildConfig
import dev.dawnofwar911.enhancedfeed.blur.FoldScreenWallpapers
import dev.dawnofwar911.enhancedfeed.blur.LiveWallpaperCapture
import dev.dawnofwar911.enhancedfeed.blur.deviceHasWindowBlur
import dev.dawnofwar911.enhancedfeed.blur.hasCompositorBlur
import dev.dawnofwar911.enhancedfeed.blur.hasWallpaperAccess
import dev.dawnofwar911.enhancedfeed.blur.isLiveWallpaper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the feed did last, for Settings > About & troubleshooting > Copy feed diagnostics and the shared debug
 * logs (Origami's FeedDiagnostics, every field kept). Plain fields written by the overlay, the
 * reader and the repository; reading them never fails and never touches the feed itself.
 *
 * Origami's launcher-side fields map onto the overlay protocol: "selected" is a launcher having
 * bound the overlay service, "enabled" the launcher's feed option (client options bit 0), and
 * "workspace has overlay" the launcher reporting the overlay attached with content.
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

    /** Match reports of teams you don't follow hidden by the last ranking ([MatchReports]); -1 before one, -2 with the setting off. */
    @Volatile var matchReportsHidden = -1
    @Volatile var matchReportCardsHidden = -1
    @Volatile var stripCount = -1

    /** Club stories of teams you don't follow left out of sport topics by the last ranking ([SportTeams]). Counts only. */
    @Volatile var sportTeams = "team stories in sport topics: not ranked yet"

    /**
     * How the feed mixes generic news, exploring and related topics (docs/LEARNING.md): the learning
     * maturity, the generic share of the first cards, exploring cards by kind, the related-topic
     * searches the last refresh ran. Counts only, never the topics themselves.
     */
    @Volatile var maturity = "learning maturity: not ranked yet"
    @Volatile var genericShare = "generic share: not ranked yet"
    @Volatile var exploration = "exploring: not ranked yet"
    @Volatile var related = "related searches: not run yet"

    /** Repeats the last ranking removed, by reason ([StoryDedupe], [FeedRanker.lastEventDedupes]). Counts only. */
    @Volatile var dedupes = "duplicates removed: not ranked yet"

    /** The feed view lock ([FeedViewLock]): repeated opens, merged refreshes, rankings held back. Counts only. */
    @Volatile var viewLock = "feed view: not shown yet"

    /** What the last weather load did (FeedStrip), never the place. */
    @Volatile var weather = "weather: not loaded yet"
    @Volatile var recoveries = 0
    @Volatile var lastError = ""
    @Volatile var lastErrorAt = 0L

    // Enhanced Feed additions: which launcher is the client and how glass is drawn.
    @Volatile var overlayClient = ""
    @Volatile var overlayClientOptions = -1
    @Volatile var lanes = 0

    /** How the feed's glass is drawn now: off, compositor, wallpaper copy, or Material surfaces. */
    @Volatile var glassMode = ""

    /** What the panel draws on its glass: the style in effect (launcher's or ours) and any grain. */
    @Volatile var glassDrawn = ""
    @Volatile var backdropSource = ""
    @Volatile var lastFling = ""

    /** The glass keys the launcher sent (windowAttached2), empty when it sends none. */
    @Volatile var hostGlass = ""

    /** The last windowAttached2 bundle exactly as received (glass keys, types, values), and when. */
    @Volatile var hostBundle = ""
    @Volatile var hostBundleAt = 0L

    /** How the host glass was last applied: "first attach", "re-attach (same window)", "new window", "before opening". */
    @Volatile var hostGlassApplied = ""

    /** windowAttached calls and window adds since this process started, and unbinds. */
    @Volatile var attachCalls = 0
    @Volatile var windowAdds = 0
    @Volatile var overlayUnbinds = 0

    /**
     * Whether the launcher window the overlay is attached to is visible. False while the launcher
     * is on screen means the launcher attached the feed to another (hidden) launcher activity's
     * window, and its swipes go nowhere: a launcher-side problem.
     */
    @Volatile var launcherWindowVisible: Boolean? = null
    @Volatile var launcherWindowHiddenSince = 0L

    /** The opening swipe the launcher last sent (startScroll), for "it won't open" reports. */
    @Volatile var lastStartScrollAt = 0L

    /** Activity starts from the overlay that Android blocked (background activity launch). */
    @Volatile var blockedStarts = 0

    /** How the browser showed the last story from the -1 page (StoryTab), from its layout callback. */
    @Volatile var storyTabLayout = ""

    fun error(message: String) {
        lastError = message
        lastErrorAt = System.currentTimeMillis()
    }

    private fun time(t: Long) = if (t <= 0L) "never" else SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(t))

    private inline fun safe(block: () -> Any?): String = try {
        block().toString()
    } catch (t: Throwable) {
        "? (${t.javaClass.simpleName})"
    }

    /** One "key: value" line each, safe to call from any thread. */
    fun statusText(context: Context): String {
        val prefs = FeedPrefs.get(context)
        return buildString {
            appendLine("Enhanced Feed diagnostics ${time(System.currentTimeMillis())}")
            appendLine("version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) Android ${Build.VERSION.RELEASE} sdk=${Build.VERSION.SDK_INT}")
            val c = context.resources.configuration
            appendLine(
                "display: ${safe { FoldScreenWallpapers.screenOf(context) }} (smallestWidthDp=${c.smallestScreenWidthDp}, " +
                    "${c.screenWidthDp}x${c.screenHeightDp}dp, dpi=${context.resources.displayMetrics.densityDpi}), lanes: $lanes",
            )
            appendLine("feed provider: ${overlayClient.ifEmpty { "(no launcher has bound the overlay)" }}")
            appendLine("enhanced feed selected: ${overlaySelected ?: "unknown"} (launcher client options: ${if (overlayClientOptions < 0) "unknown" else overlayClientOptions})")
            appendLine("feed enabled in launcher: ${overlayEnabled ?: "unknown"}")
            appendLine("overlay attached: $overlayAttached (launcher shows -1 page: ${workspaceHasOverlay ?: "unknown"})")
            appendLine("last attach: ${time(lastAttachAt)} $lastAttachReason (attach calls: $attachCalls, windows added: $windowAdds, unbinds: $overlayUnbinds)")
            appendLine(
                "launcher window visible: ${launcherWindowVisible ?: "unknown"}" +
                    if (launcherWindowVisible == false) " since ${time(launcherWindowHiddenSince)} (if the home screen was showing, the launcher attached the feed to a hidden launcher window)" else "",
            )
            appendLine("last swipe from launcher (startScroll): ${time(lastStartScrollAt)}")
            appendLine("panel built: $panelBuilt, progress: $progress")
            appendLine("last open attempt: ${time(lastOpenAt)}, last fully opened: ${time(lastOpenedAt)}")
            appendLine("last refresh: ${time(lastRefreshAt)} $lastRefreshResult")
            appendLine("last background refresh: ${safe { FeedPrefetchJob.lastRun(context)?.let { (at, result) -> "${time(at)} $result" } ?: "never" }}")
            appendLine("stories: $storiesCount, cards: $cardsCount, strip items: $stripCount")
            appendLine(maturity)
            appendLine(genericShare)
            appendLine(exploration)
            appendLine(related)
            appendLine(dedupes)
            appendLine(viewLock)
            appendLine(
                when {
                    matchReportsHidden == -2 -> "match reports hidden: setting off (showing all)"
                    matchReportsHidden < 0 -> "match reports hidden: not ranked yet"
                    else -> "match reports hidden (last ranking): $matchReportsHidden stories, $matchReportCardsHidden cards"
                },
            )
            appendLine(sportTeams)
            // Which followed topics are people or teams (FollowKinds): counts only, never the names.
            appendLine(safe { FollowKinds.summary(FeedStore.get(context).topicKinds()) })
            // Story pictures and Google News lookups: counts, skips and the last error (PictureHealth), no logcat needed.
            runCatching { FeedImages.healthLines(context) }
                .getOrElse { listOf("pictures: ? (${it.javaClass.simpleName})") }
                .forEach { appendLine(it) }
            appendLine(weather)
            appendLine("panel recoveries in the last minute: $recoveries")
            appendLine(
                "overlay activity starts blocked: $blockedStarts (display over other apps: " +
                    "${safe { android.provider.Settings.canDrawOverlays(context) }})",
            )
            appendLine("last story tab: ${storyTabLayout.ifEmpty { "none reported" }}")
            appendLine("last fling: ${lastFling.ifEmpty { "none" }}")
            appendLine(
                "glass: pref=${safe { prefs.glassBlurEnabled.getBlocking() }} style=${safe { prefs.glassBlurStyle.getBlocking() }} " +
                    "radius=${safe { prefs.glassBlurRadius.getBlocking() }}dp mode=${glassMode.ifEmpty { "not drawn yet" }} " +
                    "drawn=${glassDrawn.ifEmpty { "-" }} " +
                    "backdrop=${backdropSource.ifEmpty { "none" }}",
            )
            appendLine("launcher glass: ${hostGlass.ifEmpty { "none (our own settings)" }}${if (hostGlassApplied.isNotEmpty()) " applied on $hostGlassApplied" else ""}")
            appendLine("launcher bundle (windowAttached2): ${hostBundle.ifEmpty { "none received" }}${if (hostBundleAt > 0) " at ${time(hostBundleAt)}" else ""}")
            appendLine(
                "blur: compositor=${safe { hasCompositorBlur(context) }} deviceSupports=${safe { deviceHasWindowBlur(context) }} " +
                    "live=${safe { isLiveWallpaper(context, refresh = true) }} wallpaperAccess=${safe { hasWallpaperAccess(context) }}",
            )
            appendLine(
                "live wallpaper capture: pref=${safe { prefs.glassLiveWallpaperCapture.getBlocking() }} " +
                    "shizuku=${safe { LiveWallpaperCapture.isShizukuRunning() }} permission=${safe { LiveWallpaperCapture.hasPermission() }} " +
                    "connected=${LiveWallpaperCapture.isConnected} fps=${safe { prefs.glassLiveWallpaperFps.getBlocking() }}",
            )
            appendLine(
                "wallpaper live on: cover=${safe { FoldScreenWallpapers.wasLive(context, FoldScreenWallpapers.Screen.COVER) ?: "not seen" }} " +
                    "inner=${safe { FoldScreenWallpapers.wasLive(context, FoldScreenWallpapers.Screen.INNER) ?: "not seen" }}",
            )
            appendLine("last error: ${if (lastError.isEmpty()) "none" else "${time(lastErrorAt)} $lastError"}")
        }
    }
}
