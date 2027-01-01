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

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Enhanced Feed: how story pictures are doing, for the "pictures" lines of the diagnostics header
 * (Settings › About & troubleshooting › Copy feed diagnostics and the shared debug logs). Pure
 * Kotlin, unit tested (PictureHealthTest); [FeedImages] feeds it and keeps it on disk, so a report
 * copied long after the lookups ran still says what happened, without logcat.
 *
 * Nothing personal is kept: counts, reasons, times and host names only (never a headline, a URL
 * path or a search).
 */
object PictureHealth {

    /**
     * Retry with backoff, per key: after the n-th failure in a row the key waits
     * [baseMs] × 2^(n-1), at most [maxMs], then may be tried again. A success clears it.
     * Never final, so a failure is never cached for good.
     */
    class Backoff(
        private val baseMs: Long,
        private val maxMs: Long,
        private val maxEntries: Int = 800,
    ) {
        private val failures = LinkedHashMap<String, Pair<Long, Int>>()

        /** How long the [count]-th failure in a row waits. */
        fun delayFor(count: Int): Long {
            var d = baseMs
            repeat((count - 1).coerceIn(0, 30)) { d = (d * 2).coerceAtMost(maxMs) }
            return d.coerceAtMost(maxMs)
        }

        @Synchronized
        fun fail(key: String, now: Long): Long {
            val count = (failures.remove(key)?.second ?: 0) + 1
            failures[key] = now to count
            while (failures.size > maxEntries) failures.remove(failures.keys.first())
            return delayFor(count)
        }

        @Synchronized
        fun clear(key: String) {
            failures.remove(key)
        }

        /** Whether [key] may be tried now (never failed, or its wait is over). */
        @Synchronized
        fun due(key: String, now: Long): Boolean {
            val (at, count) = failures[key] ?: return true
            return now - at >= delayFor(count)
        }

        /** When [key] may be tried again, or 0 when it may be tried now. */
        @Synchronized
        fun retryAt(key: String, now: Long): Long {
            val (at, count) = failures[key] ?: return 0L
            val t = at + delayFor(count)
            return if (t > now) t else 0L
        }

        @Synchronized
        fun size(): Int = failures.size

        @Synchronized
        fun toJson(): JSONObject = JSONObject().apply {
            failures.forEach { (k, v) -> put(k, org.json.JSONArray().put(v.first).put(v.second)) }
        }

        @Synchronized
        fun fromJson(o: JSONObject?) {
            o ?: return
            o.keys().forEach { k ->
                val a = o.optJSONArray(k) ?: return@forEach
                val at = a.optLong(0, -1L)
                val count = a.optInt(1, 0)
                if (at >= 0 && count > 0) failures[k] = at to count
            }
        }
    }

    /** Why a Google News story wasn't looked up just now. */
    enum class Skip(val label: String) {
        PAUSED("Google refusing (paused)"),
        HOURLY_CAP("hourly cap"),
        BACKOFF("earlier failure, waiting to retry"),
        /** Nearer stories filled the lane's queue; the story is asked again when there is room. */
        QUEUE_FULL("lookup queue full (queued for later)"),
        /** Scrolled past before its turn; asked again if it comes back into view. */
        SCROLLED_PAST("scrolled past before its turn"),
        /** Its feed's Google News page is about to be read, which usually has the picture ([GoogleNewsPages]). */
        WAITING_FOR_PAGE("waiting for its Google News page"),
    }

    /**
     * The counters. Thread safe; [toJson]/[fromJson] keep them across restarts. [since] is when
     * they started (they start again on a new build, so a report describes the installed version).
     */
    class Stats(@Volatile var since: Long = 0L, @Volatile var build: Int = 0) {
        // Google News article lookups (publisher URL behind news.google.com).
        var googleOk = 0; private set
        var googleCached = 0; private set
        var googleOldStyle = 0; private set
        var googleFailed = 0; private set
        var googleRefused = 0; private set
        /** batchexecute calls made by the lane, each for up to a batch of stories. */
        var googleBatches = 0; private set
        val skipped = LinkedHashMap<Skip, Int>()

        // Publisher pages read for og:image (RSS stories and resolved Google stories).
        var pageFound = 0; private set
        var pageNone = 0; private set
        var pageError = 0; private set
        /** Pictures taken from the publisher's own RSS feed after its page refused us (PublisherFeeds). */
        var pageFeedFallback = 0; private set
        var borrowed = 0; private set
        /** Publisher feeds read after a refusal, unreadable, and read without a matching story. */
        var publisherFeedsRead = 0; private set
        var publisherFeedsFailed = 0; private set
        var publisherFeedNoMatch = 0; private set

        // Google News web pages read for their stories' pictures (GoogleNewsPages).
        var pagesFetched = 0; private set
        var pagesRefused = 0; private set
        var pagesFailed = 0; private set
        var pageThumbs = 0; private set
        var pageLinks = 0; private set
        var lastPageAt = 0L; private set

        // Google News feeds (the stories themselves) that Google refused (HTTP 429/403).
        var feedsRefused = 0; private set
        var feedsRefusedAt = 0L; private set

        /** Publisher pages that refused the Chrome headers and answered the app's old User-Agent. */
        var uaFallbackOk = 0; private set

        // Bing News RSS headline searches (PictureSources.Bing), when its setting is on.
        var bingOk = 0; private set
        var bingNone = 0; private set
        var bingFailed = 0; private set

        var lastError = ""; private set
        var lastErrorAt = 0L; private set
        var lastGoogleOkAt = 0L; private set

        @Synchronized fun googleOk(now: Long) { googleOk++; lastGoogleOkAt = now }
        @Synchronized fun googleCached() { googleCached++ }
        @Synchronized fun googleBatch() { googleBatches++ }
        @Synchronized fun googleOldStyle() { googleOldStyle++ }
        @Synchronized fun googleFailed(now: Long, reason: String) { googleFailed++; error(now, "Google lookup: $reason") }
        @Synchronized fun googleRefused(now: Long, reason: String) { googleRefused++; error(now, "Google refused: $reason") }
        @Synchronized fun skipped(why: Skip) { skipped[why] = (skipped[why] ?: 0) + 1 }
        @Synchronized fun pageFound() { pageFound++ }
        @Synchronized fun pageNone() { pageNone++ }
        @Synchronized fun pageError(now: Long, reason: String) { pageError++; error(now, "picture page: $reason") }
        @Synchronized fun pageFeedFallback() { pageFeedFallback++ }
        @Synchronized fun borrowed(n: Int) { borrowed = n }
        @Synchronized fun publisherFeed(read: Boolean) { if (read) publisherFeedsRead++ else publisherFeedsFailed++ }
        @Synchronized fun publisherFeedNoMatch() { publisherFeedNoMatch++ }
        @Synchronized fun googlePage(now: Long, thumbs: Int, links: Int) { pagesFetched++; pageThumbs += thumbs; pageLinks += links; lastPageAt = now }
        @Synchronized fun googlePageRefused(now: Long, reason: String) { pagesRefused++; error(now, "Google News page refused: $reason") }
        @Synchronized fun googlePageFailed(now: Long, reason: String) { pagesFailed++; error(now, "Google News page: $reason") }
        @Synchronized fun uaFallback() { uaFallbackOk++ }
        @Synchronized fun bing(found: Boolean) { if (found) bingOk++ else bingNone++ }
        @Synchronized fun bingFailed(now: Long, reason: String) { bingFailed++; error(now, "Bing News: $reason") }
        @Synchronized fun feedRefused(now: Long, code: Int) { feedsRefused++; feedsRefusedAt = now; error(now, "Google News feed: HTTP $code") }

        @Synchronized
        private fun error(now: Long, text: String) {
            lastError = text.take(160)
            lastErrorAt = now
        }

        @Synchronized
        fun toJson(): String = JSONObject()
            .put("v", 1)
            .put("since", since).put("build", build)
            .put("gOk", googleOk).put("gCached", googleCached).put("gOld", googleOldStyle)
            .put("gFailed", googleFailed).put("gRefused", googleRefused)
            .put("skipped", JSONObject().apply { skipped.forEach { (k, v) -> put(k.name, v) } })
            .put("pFound", pageFound).put("pNone", pageNone).put("pError", pageError).put("pFeed", pageFeedFallback)
            .put("fRefused", feedsRefused).put("fRefusedAt", feedsRefusedAt)
            .put("pfRead", publisherFeedsRead).put("pfFailed", publisherFeedsFailed).put("pfNoMatch", publisherFeedNoMatch)
            .put("gpOk", pagesFetched).put("gpRefused", pagesRefused).put("gpFailed", pagesFailed)
            .put("gpThumbs", pageThumbs).put("gpLinks", pageLinks).put("gpAt", lastPageAt)
            .put("gBatches", googleBatches).put("uaApp", uaFallbackOk).put("bOk", bingOk).put("bNone", bingNone).put("bFailed", bingFailed)
            .put("err", lastError).put("errAt", lastErrorAt).put("gOkAt", lastGoogleOkAt)
            .toString()

        /** Loads saved counters; junk or another build leaves them empty. */
        @Synchronized
        fun fromJson(text: String, currentBuild: Int) {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return
            if (o.optInt("v") != 1 || o.optInt("build") != currentBuild) return
            since = o.optLong("since"); build = currentBuild
            googleOk = o.optInt("gOk"); googleCached = o.optInt("gCached"); googleOldStyle = o.optInt("gOld")
            googleFailed = o.optInt("gFailed"); googleRefused = o.optInt("gRefused")
            skipped.clear()
            o.optJSONObject("skipped")?.let { s -> Skip.entries.forEach { k -> s.optInt(k.name, 0).takeIf { it > 0 }?.let { skipped[k] = it } } }
            pageFound = o.optInt("pFound"); pageNone = o.optInt("pNone"); pageError = o.optInt("pError"); pageFeedFallback = o.optInt("pFeed")
            feedsRefused = o.optInt("fRefused"); feedsRefusedAt = o.optLong("fRefusedAt")
            publisherFeedsRead = o.optInt("pfRead"); publisherFeedsFailed = o.optInt("pfFailed"); publisherFeedNoMatch = o.optInt("pfNoMatch")
            pagesFetched = o.optInt("gpOk"); pagesRefused = o.optInt("gpRefused"); pagesFailed = o.optInt("gpFailed")
            pageThumbs = o.optInt("gpThumbs"); pageLinks = o.optInt("gpLinks"); lastPageAt = o.optLong("gpAt")
            googleBatches = o.optInt("gBatches"); uaFallbackOk = o.optInt("uaApp"); bingOk = o.optInt("bOk"); bingNone = o.optInt("bNone"); bingFailed = o.optInt("bFailed")
            lastError = o.optString("err"); lastErrorAt = o.optLong("errAt"); lastGoogleOkAt = o.optLong("gOkAt")
        }
    }

    /** What the cards on screen have: the lead story of each. */
    data class Coverage(
        val cards: Int = 0,
        val withPicture: Int = 0,
        val noPicture: Int = 0,
        val waiting: Int = 0,
        val google: Int = 0,
        val googleWithPicture: Int = 0,
        /** Google News leads whose picture came from their feed's Google News page. */
        val googleFromPages: Int = 0,
    )

    /** The state of the Google lookup lane right now. */
    data class Lane(
        val pausedUntil: Long = 0L,
        val callsLastHour: Int = 0,
        val perHour: Int = 0,
        val queued: Int = 0,
        val linksKnown: Int = 0,
        val linksBackingOff: Int = 0,
        val storiesBackingOff: Int = 0,
        /** Stories a lookup was skipped for (queue full, scrolled past, paused, hourly cap) that are asked again later. */
        val queuedForLater: Int = 0,
        /** When the lane can take lookups again (pause over or hourly cap frees), 0 when it can now. */
        val opensAt: Long = 0L,
        /** Google News pages read in the last hour, the cap, and pages still to read this round. */
        val pagesLastHour: Int = 0,
        val pagesPerHour: Int = 0,
        val pagesPending: Int = 0,
    )

    private fun time(t: Long) = if (t <= 0L) "never" else SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(t))

    /** The diagnostics lines, each starting "pictures". Always says something, even when every lookup was skipped. */
    fun lines(stats: Stats, coverage: Coverage, lane: Lane, now: Long): List<String> = synchronized(stats) {
        val skips = if (stats.skipped.isEmpty()) "none" else stats.skipped.entries.joinToString { "${it.key.label} ${it.value}" }
        val paused = if (lane.pausedUntil > now) "paused until ${time(lane.pausedUntil)}" else "not paused"
        listOf(
            "pictures (cards on screen): ${coverage.cards} cards, ${coverage.withPicture} with a picture, " +
                "${coverage.noPicture} without, ${coverage.waiting} still looking; Google News leads ${coverage.google} " +
                "(${coverage.googleWithPicture} with a picture, ${stats.borrowed} borrowed by headline this rank)",
            "pictures Google lookups since ${time(stats.since)}: ok ${stats.googleOk}, cached ${stats.googleCached}, " +
                "decoded locally ${stats.googleOldStyle}, failed ${stats.googleFailed}, refused ${stats.googleRefused}; " +
                "skipped: $skips",
            "pictures Google lane: $paused, ${lane.callsLastHour}/${lane.perHour} lookups in the last hour, ${lane.queued} queued, " +
                "${lane.linksKnown} links known, ${lane.linksBackingOff} links and ${lane.storiesBackingOff} stories waiting to retry, " +
                "last ok ${time(stats.lastGoogleOkAt)}",
            "pictures queued for later: ${lane.queuedForLater} stories, asked again " +
                (if (lane.opensAt > now) "after ${time(lane.opensAt)}" else "as the lane frees") +
                " (nearest the screen first)",
            "pictures publisher pages: found ${stats.pageFound}, no picture ${stats.pageNone}, errors ${stats.pageError}, " +
                "from the publisher's feed after a refusal ${stats.pageFeedFallback} (feeds read ${stats.publisherFeedsRead}, " +
                "unreadable ${stats.publisherFeedsFailed}, no matching story ${stats.publisherFeedNoMatch}); " +
                "answered the old app UA after refusing Chrome's ${stats.uaFallbackOk}; " +
                "Google News feeds refused ${stats.feedsRefused}" + if (stats.feedsRefusedAt > 0) " (last ${time(stats.feedsRefusedAt)})" else "",
            "pictures Google pages: fetched ${stats.pagesFetched}, refused ${stats.pagesRefused}, failed ${stats.pagesFailed}, " +
                "thumbnails found ${stats.pageThumbs}, matched to stories ${coverage.googleFromPages} (cards on screen), " +
                "publisher links learned ${stats.pageLinks}; ${lane.pagesLastHour}/${lane.pagesPerHour} pages in the last hour, " +
                "${lane.pagesPending} to read, last ${time(stats.lastPageAt)}",
            "pictures last error: " + if (stats.lastError.isEmpty()) "none" else "${time(stats.lastErrorAt)} ${stats.lastError}",
        )
    }

    /** An error's text without anything personal: the exception's message with URLs cut to their host. */
    fun reason(e: Throwable): String {
        val msg = e.message.orEmpty().replace(Regex("""https?://([^/\s]+)\S*""")) { it.groupValues[1] }
        return (e.javaClass.simpleName + if (msg.isNotBlank()) ": $msg" else "").take(120)
    }
}
