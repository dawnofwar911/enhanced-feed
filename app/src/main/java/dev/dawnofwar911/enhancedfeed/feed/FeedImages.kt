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
import android.os.SystemClock
import android.util.Log
import coil.imageLoader
import dev.dawnofwar911.enhancedfeed.BuildConfig
import coil.request.ImageRequest
import coil.size.Precision
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Fold Launcher: finds a picture for a story that came without one, lazily, as its card shows.
 *
 * - RSS stories: the article's og:image / twitter:image (read from the page's <head> only).
 * - Google News stories: their links are Google redirect pages ([GoogleNewsLinks]). Older links
 *   carry the publisher URL inside the base64 id, which is decoded locally; newer ones need the
 *   same batchexecute lookup news.google.com makes in the browser (the page that holds its
 *   signature is ~600 KB and the signature sits near the end, so the page is read to the end).
 *   Then the publisher's og:image. The lookup has its own lane ([resolveGoogle]): in batches
 *   ([drainGnews]: signatures a few at a time, then one batchexecute call for up to [BATCH_MAX]
 *   stories, rounds [BATCH_GAP_MS] apart), and it never holds the shared [gate],
 *   so a slow Google lookup can't keep RSS stories from their pictures. Stories wait in a
 *   [LookupQueue], nearest the screen first (cards on screen, then the next ones down; stories
 *   scrolled past are dropped). A story the lane can't take now (queue full of nearer ones,
 *   scrolled past, paused, hourly cap) is "queued for later" ([later]): the feed asks again once
 *   the lane has room, instead of giving up on it for the session (nightly 193 lost 67 that way).
 *   A picture that arrives after its card showed as text ([arrivals]) grows into that card at once
 *   when the card sits wholly below the top of the screen (FeedScreen: nothing above the reading
 *   point moves); a card at or above the top gets it the next time it is laid out off screen
 *   ([promote]), so the text being read never jumps.
 *   After Google refuses one (HTTP 429 or its "sorry" page) lookups pause, 15 min at first and
 *   doubling to 6 h while refusals continue. Google's cookie-consent page (EU and UK) would stand
 *   in for the article, so Google requests carry the consent cookies that skip it.
 *   The publisher URL is kept on disk per id ([GoogleNewsLinks.LinkCache]): the story then opens,
 *   shares and shows its favicon from the publisher's site. A failed lookup waits with backoff and
 *   is tried again; it is never cached for good.
 *
 * - Google News stories, when the setting is on (off by default since nightly 199): their feed's
 *   Google News web page ([GoogleNewsPages]), read once per feed per [PAGE_TTL_MS] ([googlePages]),
 *   lists every story with its thumbnail and the publisher's URL. Pages are read [PAGE_GAP_MS]
 *   apart, at most [PAGES_PER_HOUR] an hour. Nightly 198 showed Google refusing the web page from
 *   the phone while the per-story lookups and the RSS feeds kept working, so the page path backs
 *   off on its own ([PictureSources.Lanes]): one refusal turns it off for the session, its waiting
 *   stories go straight on to the per-story lane, and the per-story lane is never paused by it.
 *   What the refusal was (status, where the redirects ended, size, title) goes in the diagnostics.
 *
 * - Bing News RSS headline search ([PictureSources.Bing]), when its setting is on (off by
 *   default): a Google story's picture before its own Google lookup, and a publisher-page story's
 *   picture after its page and feed had none. Free, no key; its own spacing, cap and pause.
 *
 * - Settings › About › Test picture sources ([testSources]) tries every method once on a few
 *   current stories and keeps the table for the diagnostics, so the sources that work from the
 *   phone can be chosen on evidence.
 *
 * - RSS stories whose feed picture is small or of unknown width ([PictureSize.wantsUpgrade]): the
 *   article's own og:image when it is bigger ([upgrade]), read in the same `<head>` fetch with its
 *   width and `max-image-preview`, which decide whether the card gets the large or the thumbnail
 *   layout ([PictureSize]).
 *
 * - A publisher page that refuses the app (HTTP 403, say): asked once more with the app's old
 *   User-Agent ([PictureSources.PublisherUa], remembered per host), then the picture from that
 *   publisher's own RSS feed when it is a known one ([PublisherFeeds]). Page requests send a
 *   current mobile Chrome's User-Agent, Accept and Accept-Language first, as a browser would.
 *
 * Results are cached on disk per story (= per link), "no picture" too when the page was read and
 * had none. A lookup that failed (network, a refused or broken page, Google) is retried later with
 * backoff ([storyRetry]). Every outcome, skips included, is counted for the diagnostics header
 * ([PictureHealth], [healthLines]), so a report says what happened without logcat.
 */
object FeedImages {
    private const val TAG = "FeedImages"
    /** A current mobile Chrome's (reduced) User-Agent, as Chrome itself sends it. */
    private const val UA = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
    /** The app's User-Agent before nightly 195: some publishers' bot walls let it through and refuse Chrome's. */
    private const val APP_UA = "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36"
    private const val ACCEPT_HTML = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
    private const val MAX_HTML = 512 * 1024
    private const val MAX_GNEWS_PAGE = 2 * 1024 * 1024
    // 60 an hour (two requests each, 1.5 s apart) stays well clear of Google's 429s, which pause the
    // lane anyway; the queue spends them on the cards nearest the screen, and headline borrowing
    // (GoogleNewsLinks.borrow) covers many Google stories with no lookup at all.
    // The lane works in batches (drainGnews): up to BATCH_MAX stories a round, their signatures
    // SIGNATURE_CONCURRENCY at a time, then one batchexecute call; rounds BATCH_GAP_MS apart. The
    // hourly cap is a safety net on signature GETs only, well above what a feed needs.
    private const val BATCH_MAX = 16
    private const val BATCH_GAP_MS = 10_000L
    private const val BATCH_GATHER_MS = 400L
    private const val SIGNATURE_CONCURRENCY = 3
    private const val GNEWS_PER_HOUR = 600
    private const val GNEWS_MAX_PENDING = 40
    private const val LATER_MAX_AGE_MS = 2 * 60 * 60_000L
    private const val GNEWS_RETRY_MS = 15 * 60_000L
    private const val GNEWS_RETRY_MAX_MS = 12 * 60 * 60_000L

    /** A Google News web page is 3 to 4 MB of HTML (about half a megabyte gzipped on the wire). */
    private const val MAX_GNEWS_LIST_PAGE = 5 * 1024 * 1024
    /** Each feed's Google News page is read at most this often. */
    private const val PAGE_TTL_MS = 30 * 60_000L
    private const val PAGE_GAP_MS = 3_000L
    private const val PAGES_PER_HOUR = 30
    private const val MAX_THUMBS = 1_500
    /** How long a card waits for its feed's Google News page before its own lookup. */
    private const val PAGE_WAIT_MS = 90_000L

    /** Consent cookies that skip consent.google.com, so Google News's article pages answer directly. */
    private const val GOOGLE_CONSENT = "SOCS=CAESEwgDEgk0ODE3Nzk3MjQaAmVuIAEaBgiA_LyaBg; CONSENT=PENDING+987"
    /** Bing News RSS: one search at a time, this far apart, at most this many an hour; a refusal pauses it. */
    private const val BING_GAP_MS = 1_500L
    private const val BING_PER_HOUR = 120
    private const val BING_PAUSE_MS = 30 * 60_000L
    private const val PREFS = "fold_feed_pictures"
    private const val KEY_GOOGLE_PAGES = "google_pages"
    private const val KEY_BING = "bing"
    private const val RETRY_MS = 10 * 60_000L
    private const val RETRY_MAX_MS = 6 * 60 * 60_000L
    private const val MAX_CACHE = 600
    private const val NONE = ""

    /** Sent with every lookup: the current edition's language ([Edition.acceptLanguage]), set by FeedRepository. */
    @Volatile var acceptLanguage: String = Edition.LEGACY.acceptLanguage

    /** The edition's Google News parameters and Bing market, set by FeedRepository with [acceptLanguage]. */
    @Volatile var googleNewsParams: String = Edition.LEGACY.googleNewsParams
    @Volatile var bingMarket: String = PictureSources.Bing.market(Edition.LEGACY.language, Edition.LEGACY.country)

    /** The per-story Google lane and the Google News page path, each with its own backoff. */
    private val lanes = PictureSources.Lanes()
    private val pageRound = PictureSources.PageRound()
    private val publisherUa = PictureSources.PublisherUa()

    private val gate = Semaphore(4)
    private val cache = ConcurrentHashMap<String, String>()

    /**
     * What the article's `<head>` decided, per story: "L" (large) or "S" (small), then a tab and the
     * picture to show instead of the feed's ("" keeps the feed's). On disk next to [cache].
     */
    private val sizes = ConcurrentHashMap<String, String>()

    /** Publisher URLs behind Google News links, per article id, on disk ([GoogleNewsLinks.LinkCache]). */
    private val links = GoogleNewsLinks.LinkCache(retryMs = GNEWS_RETRY_MS, maxRetryMs = GNEWS_RETRY_MAX_MS)
    /** Stories waiting for a Google lookup, nearest the screen first; guarded by itself, as are [gnewsWaiters] and [gnewsWorker]. */
    private val gnewsQueue = LookupQueue(GNEWS_MAX_PENDING)
    private val gnewsWaiters = HashMap<String, CompletableDeferred<GoogleAnswer>>()
    private var gnewsWorker: Job? = null
    @Volatile private var gnewsBusy = false
    private var wakeJob: Job? = null

    /** Stories whose Google lookup was skipped by the lane, asked again when it has room: story id to when. */
    private val later = ConcurrentHashMap<String, Long>()

    /** Story cards composed now ([cardShown]); a text card isn't given a late picture while on screen. */
    private val onScreen = ConcurrentHashMap.newKeySet<String>()
    private val promoteWhenHidden = ConcurrentHashMap.newKeySet<String>()

    /** Google News thumbnails from the feeds' web pages ([GoogleNewsPages]): article id to picture, in arrival order. */
    private val thumbsById = object : LinkedHashMap<String, Pair<String, String?>>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, String?>>?) = size > MAX_THUMBS
    }
    /** The same pictures by headline ([GoogleNewsLinks.headlineKey]), for stories whose id differs on the page. */
    private val thumbsByHeadline = ConcurrentHashMap<String, String>()
    /** When each Google News page was last asked for. */
    private val pageFetchedAt = ConcurrentHashMap<String, Long>()
    private val pageCalls = ArrayDeque<Long>()
    private var pagesJob: Job? = null
    /** The Google News feeds of the last rank (source id to RSS URL), for the picture source test. */
    @Volatile private var lastGoogleFeeds: List<Pair<String, String>> = emptyList()
    @Volatile private var thumbsDirty = false

    private val _arrivals = MutableStateFlow(0)

    /** Bumps whenever a picture turns up for a story after it was first asked for, so a card showing as text can take it. */
    val arrivals: StateFlow<Int> = _arrivals.asStateFlow()

    /** Known publishers' RSS feeds ([PublisherFeeds]), fetched when their pages refuse: feed URL to (when, entries). */
    private val publisherFeeds = ConcurrentHashMap<String, Pair<Long, List<FeedParser.Entry>>>()
    private val publisherFeedLock = Mutex()
    @Volatile private var lastGnewsAt = 0L

    /** Stories whose lookup failed (not "no picture": the page or Google couldn't be read), retried with backoff. */
    private val storyRetry = PictureHealth.Backoff(RETRY_MS, RETRY_MAX_MS)

    /** What happened to lookups, for the diagnostics header; on disk ([statsFile]). */
    val stats = PictureHealth.Stats()

    /** The cards' lead stories as last ranked ([noteShown]), for the coverage line. */
    @Volatile private var shown: List<FeedItem> = emptyList()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persisting = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var loaded = false
    @Volatile private var dirty = 0

    private val gnewsCalls = ArrayDeque<Long>()

    // ---- Prefetch (ahead of the viewport) ----

    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val inFlight = ConcurrentHashMap<String, Job>()

    /** When the feed first asked for a story's picture ([SystemClock.elapsedRealtime]). */
    private val requestedAt = ConcurrentHashMap<String, Long>()

    /** Stories whose picture is decoded into Coil's caches, or known to have none / to have failed. */
    private val settledIds = ConcurrentHashMap.newKeySet<String>()

    private val _settled = MutableStateFlow(0)

    /** Bumps each time a prefetch settles, so the feed can reveal the next cards. */
    val settledCount: StateFlow<Int> = _settled.asStateFlow()

    /**
     * Gets a story's picture ready before its card shows: finds the URL (og:image or the Google
     * News lookup) if needed, then has Coil download and decode it at [widthPx]×[heightPx] into
     * its memory and disk caches, which the card's AsyncImage then hits instantly (same data key,
     * a decoded size at least as large as the card's).
     */
    fun prefetch(context: Context, item: FeedItem, widthPx: Int, heightPx: Int, index: Int = LookupQueue.ON_SCREEN) {
        requestedAt.putIfAbsent(item.id, SystemClock.elapsedRealtime())
        ensureLoaded(context)
        // A Google News page brought its picture: kept for the story, and decoded below even if it had settled.
        val fromPage = item.imageUrl == null && cache[item.id].isNullOrEmpty() &&
            googleThumb(item)?.let { useThumb(context, item, it) } != null
        if (inFlight.containsKey(item.id)) return
        if (item.id in settledIds && !fromPage) {
            // Queued for later: asked again once the lane has room, if still on or ahead of the screen.
            if (!later.containsKey(item.id) || !laneHasRoom() || isBehind(index)) return
        }
        // A small feed picture: the article's bigger one is looked up first (resolve).
        val known = if (mayUpgrade(context, item)) null else bestUrl(context, item)
        if (known == NONE || (known == null && !mayFind(context, item) && !mayUpgrade(context, item))) {
            // Say why in the diagnostics: a lookup that never starts logs nothing (once per story).
            if (known == null) noteSkippedOnce(item)
            markSettled(item.id)
            return
        }
        val app = context.applicationContext
        inFlight[item.id] = prefetchScope.launch {
            try {
                val url = known ?: resolve(app, item, index)
                if (url != null && widthPx > 0 && heightPx > 0) {
                    val request = ImageRequest.Builder(app)
                        .data(url)
                        .size(widthPx, heightPx)
                        .precision(Precision.INEXACT)
                        .build()
                    app.imageLoader.execute(request)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "prefetch failed: ${e.javaClass.simpleName}")
            } finally {
                inFlight.remove(item.id)
                markSettled(item.id)
            }
        }
    }

    /** Stories whose skipped lookup is already counted this session. */
    private val skipNoted = ConcurrentHashMap.newKeySet<String>()

    private fun noteSkippedOnce(item: FeedItem) {
        if (!skipNoted.add(item.id)) return
        val now = System.currentTimeMillis()
        val why = when {
            !storyRetry.due(item.id, now) -> PictureHealth.Skip.BACKOFF
            !item.fromGoogleNews -> return
            GoogleNewsLinks.articleId(item.link)?.let { links.lookup(it, now) } == GoogleNewsLinks.LinkCache.Answer.Failed -> PictureHealth.Skip.BACKOFF
            else -> skipReason() ?: return
        }
        // Paused or capped: not lost, asked again when the lane opens.
        if (why != PictureHealth.Skip.BACKOFF) queueForLater(item.id)
        stats.skipped(why)
    }

    // ---- Queued for later ----

    @Volatile private var viewFirst = 0
    @Volatile private var viewLast = -1

    /** The cards on screen now, by position in the feed (FeedScreen), for the lookup queue's order. */
    fun noteViewport(firstVisible: Int, lastVisible: Int) {
        viewFirst = firstVisible
        viewLast = lastVisible
        synchronized(gnewsQueue) { gnewsQueue.viewport(firstVisible, lastVisible) }
    }

    private fun isBehind(index: Int) = index != LookupQueue.ON_SCREEN && index < viewFirst

    private fun laneHasRoom(): Boolean = skipReason() == null && synchronized(gnewsQueue) { gnewsQueue.size } < GNEWS_MAX_PENDING

    private fun queueForLater(id: String) {
        val now = System.currentTimeMillis()
        later[id] = now
        if (later.size > 200) later.entries.removeIf { now - it.value > LATER_MAX_AGE_MS }
        scheduleWake()
    }

    /**
     * When the lane is paused or capped and stories are queued for later, wakes the feed once it
     * opens again ([settledCount]), so it asks for them without waiting for a scroll.
     */
    private fun scheduleWake() {
        val at = laneOpensAt()
        if (at <= 0L) return
        synchronized(gnewsQueue) {
            if (wakeJob?.isActive == true) return
            wakeJob = ioScope.launch {
                delay((at - System.currentTimeMillis()).coerceAtLeast(1_000L) + 1_000L)
                if (later.isNotEmpty()) _settled.value = _settled.value + 1
            }
        }
    }

    /** When the lane can take a lookup again, or 0 when it can now. */
    private fun laneOpensAt(): Long {
        val now = System.currentTimeMillis()
        if (lanes.storyPaused(now)) return lanes.storyPausedUntil
        val cap = lanePerHour(now)
        synchronized(gnewsCalls) {
            while (gnewsCalls.isNotEmpty() && now - gnewsCalls.first() > 3_600_000L) gnewsCalls.removeFirst()
            if (gnewsCalls.size >= cap) return gnewsCalls[gnewsCalls.size - cap] + 3_600_000L
        }
        return 0L
    }

    /** A story card is composed (on screen). */
    fun cardShown(id: String) {
        onScreen.add(id)
    }

    /** A story card left the screen: a picture that arrived while it showed as text is used next time. */
    fun cardHidden(id: String) {
        onScreen.remove(id)
        if (promoteWhenHidden.remove(id) && layouts[id] == PictureSize.Layout.NONE) layouts.remove(id)
    }

    /**
     * A picture found for a story whose card was already laid out as text: its shape is decided
     * again the next time it is laid out, once it is off screen, so the card never jumps in view.
     */
    private fun promote(id: String) {
        if (layouts[id] != PictureSize.Layout.NONE) return
        if (id in onScreen) promoteWhenHidden.add(id) else layouts.remove(id)
    }

    private fun markSettled(id: String) {
        if (settledIds.add(id)) _settled.value = _settled.value + 1
    }

    /** Whether a story's picture question is answered: decoded, none, or failed. */
    fun isSettled(context: Context, item: FeedItem): Boolean {
        if (item.id in settledIds) return true
        if (inFlight.containsKey(item.id)) return false
        if (item.imageUrl != null) return false
        if (googleThumb(item) != null && cache[item.id] == null) return false
        val known = cached(context, item)
        return known == NONE || (known == null && !mayFind(context, item))
    }

    /** How long ago the feed first asked for this story's picture, or 0. */
    fun waitedMs(item: FeedItem): Long = requestedAt[item.id]?.let { SystemClock.elapsedRealtime() - it } ?: 0L

    // ---- Card layout, decided once per story ----

    /** Each story card's shape the first time it showed ([PictureSize.Layout]), so it never changes shape. */
    private val layouts = ConcurrentHashMap<String, PictureSize.Layout>()

    fun layoutFor(id: String): PictureSize.Layout? = layouts[id]

    fun rememberLayout(id: String, layout: PictureSize.Layout): PictureSize.Layout = layouts.putIfAbsent(id, layout) ?: layout

    /** A text card on screen took its late picture (FeedScreen, below the top of the screen): it keeps that shape. */
    fun growLayout(id: String, layout: PictureSize.Layout) {
        layouts[id] = layout
        promoteWhenHidden.remove(id)
    }

    /**
     * Whether the story's picture is big enough for the large layout: what its article's `<head>`
     * said, else the feed's width (unknown counts as large, as before), else null while a bigger
     * picture may still be found.
     */
    fun isLarge(context: Context, item: FeedItem): Boolean? {
        ensureLoaded(context)
        sizes[item.id]?.let { return it.startsWith("L") }
        if (mayUpgrade(context, item)) return null
        return if (item.imageUrl != null) PictureSize.largeFromFeed(item.imageWidth) else true
    }

    /** The picture to show now without any network: the article's bigger one when found, the feed's, or a looked-up one. */
    fun bestUrl(context: Context, item: FeedItem): String? {
        ensureLoaded(context)
        sizes[item.id]?.substringAfter('\t', "")?.takeIf { it.isNotEmpty() }?.let { return it }
        return item.imageUrl ?: cache[item.id]?.takeIf { it.isNotEmpty() } ?: googleThumb(item) ?: cache[item.id]
    }

    /** A Google News story's thumbnail from its feed's web page ([googlePages]), by article id then headline; no network. */
    fun googleThumb(item: FeedItem): String? {
        if (!item.fromGoogleNews || item.imageUrl != null) return null
        GoogleNewsLinks.articleId(item.link)?.let { id -> synchronized(thumbsById) { thumbsById[id]?.first }?.let { return it } }
        val key = GoogleNewsLinks.headlineKey(item.title, item.publisher) ?: return null
        return thumbsByHeadline[key]
    }

    /** Whether a small (or unknown-width) RSS feed picture still has its article to check for a bigger one. */
    fun mayUpgrade(context: Context, item: FeedItem): Boolean {
        if (item.imageUrl == null || item.fromGoogleNews || !PictureSize.wantsUpgrade(item.imageWidth)) return false
        ensureLoaded(context)
        return !sizes.containsKey(item.id)
    }

    private fun noteSize(context: Context, id: String, large: Boolean, replacement: String?) {
        sizes[id] = (if (large) "L" else "S") + "\t" + replacement.orEmpty()
        persistSoon(context)
    }

    /** The feed went back to the top with a fresh list: cards may be laid out afresh. */
    fun forgetLayouts() {
        layouts.clear()
        promoteWhenHidden.clear()
        _layoutEpoch.value = _layoutEpoch.value + 1
    }

    /** The cached answer without any network: null = not looked up yet, "" = no picture. */
    fun cached(context: Context, item: FeedItem): String? {
        ensureLoaded(context)
        return cache[item.id]
    }

    /** Whether [resolve] may still find a picture now, so the card can hold a placeholder for it. */
    fun mayFind(context: Context, item: FeedItem): Boolean {
        if (item.imageUrl != null) return false
        ensureLoaded(context)
        if (cache.containsKey(item.id)) return false
        val now = System.currentTimeMillis()
        if (!storyRetry.due(item.id, now)) return false
        if (!item.fromGoogleNews) return true
        if (googleThumb(item) != null || pageRound.waiting(item.sourceId)) return true
        val id = GoogleNewsLinks.articleId(item.link) ?: return !GoogleNewsLinks.isGoogleNews(item.link)
        return when (links.lookup(id, now)) {
            is GoogleNewsLinks.LinkCache.Answer.Hit -> true
            GoogleNewsLinks.LinkCache.Answer.Failed -> false
            GoogleNewsLinks.LinkCache.Answer.Miss -> GoogleNewsLinks.oldStyleUrl(id) != null || !gnewsLimited()
        }
    }

    /**
     * The publisher's article behind a Google News story when it is known (no network), else null.
     * For opening, sharing and the favicon.
     */
    fun knownArticle(item: FeedItem): String? {
        val id = GoogleNewsLinks.articleId(item.link) ?: return null
        return (links.lookup(id, System.currentTimeMillis()) as? GoogleNewsLinks.LinkCache.Answer.Hit)?.url
            ?: GoogleNewsLinks.oldStyleUrl(id)
    }

    /** The link to open or share: the publisher's article when it is known, else the story's link. */
    fun shareLink(item: FeedItem): String = knownArticle(item) ?: item.link

    /** The site a story's favicon comes from: its publisher's, or the resolved article's when Google is all the feed said. */
    fun faviconSite(item: FeedItem): String? = GoogleNewsLinks.faviconSite(item.publisherSite, knownArticle(item))

    /** [index] is the card's position in the feed, for the lookup queue's order; [LookupQueue.ON_SCREEN] for a card showing now. */
    suspend fun resolve(context: Context, item: FeedItem, index: Int = LookupQueue.ON_SCREEN): String? {
        if (item.imageUrl != null) return if (mayUpgrade(context, item)) upgrade(context, item) else bestUrl(context, item)
        ensureLoaded(context)
        cache[item.id]?.let { return it.ifEmpty { null } }
        if (!storyRetry.due(item.id, System.currentTimeMillis())) return null
        // A Google News story: its feed's Google News page may have its picture already.
        if (item.fromGoogleNews) {
            googleThumb(item)?.let { return useThumb(context, item, it) }
            if (pageRound.waiting(item.sourceId) && GoogleNewsLinks.articleId(item.link)?.let { links.lookup(it, System.currentTimeMillis()) } !is GoogleNewsLinks.LinkCache.Answer.Hit) {
                // Its page is about to be read: wait for it (the card keeps its placeholder) rather
                // than spend a single lookup; only a story the page doesn't have goes on to the lane.
                if (skipNoted.add("page:" + item.id)) stats.skipped(PictureHealth.Skip.WAITING_FOR_PAGE)
                withTimeoutOrNull(PAGE_WAIT_MS) {
                    while (pageRound.waiting(item.sourceId) && googleThumb(item) == null) delay(300)
                }
                googleThumb(item)?.let { return useThumb(context, item, it) }
            }
            // Bing News (when its setting is on): the picture by headline, before spending a Google lookup.
            if (bingEnabled && GoogleNewsLinks.articleId(item.link)?.let { links.lookup(it, System.currentTimeMillis()) } !is GoogleNewsLinks.LinkCache.Answer.Hit) {
                bingPicture(item)?.let { return useFound(context, item, it) }
            }
        }
        // Otherwise it first needs its publisher's URL, in its own lane (never holding the gate).
        val article = if (item.fromGoogleNews) {
            when (val g = resolveGoogle(item.link, index)) {
                is GoogleAnswer.Found -> g.url
                is GoogleAnswer.Skipped -> {
                    googleThumb(item)?.let { return useThumb(context, item, it) }
                    if (g.later) queueForLater(item.id)
                    return null
                }
                GoogleAnswer.Failed -> {
                    later.remove(item.id)
                    storyRetry.fail(item.id, System.currentTimeMillis())
                    persistSoon(context)
                    return null
                }
            }
        } else {
            item.link
        }
        later.remove(item.id)
        val found = gate.withPermit {
            cache[item.id]?.let { return@withPermit it.ifEmpty { null } }
            val head = try {
                withContext(Dispatchers.IO) { pageHead(article) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The publisher refused the page: Google's thumbnail, else its own RSS feed may have the picture.
                (googleThumb(item) ?: fromPublisherFeed(article, item))?.let { url ->
                    storyRetry.clear(item.id)
                    cache[item.id] = url
                    if (googleThumb(item) != url) stats.pageFeedFallback()
                    noteSize(context, item.id, true, null)
                    persistSoon(context)
                    return@withPermit url
                }
                // Bing News by headline, when its setting is on.
                if (bingEnabled) {
                    bingPicture(item)?.let { url ->
                        storyRetry.clear(item.id)
                        cache[item.id] = url
                        noteSize(context, item.id, true, null)
                        persistSoon(context)
                        return@withPermit url
                    }
                }
                // Not "no picture": the page couldn't be read now. Tried again later, with backoff.
                val wait = storyRetry.fail(item.id, System.currentTimeMillis())
                stats.pageError(System.currentTimeMillis(), "${hostOf(article)} ${PictureHealth.reason(e)}")
                Log.d(TAG, "picture page failed (${hostOf(article)}): ${PictureHealth.reason(e)}, retry in ${wait / 60_000} min")
                persistSoon(context)
                return@withPermit null
            }
            storyRetry.clear(item.id)
            val image = head.image
            cache[item.id] = image ?: NONE
            if (image != null) {
                stats.pageFound()
                noteSize(context, item.id, PictureSize.pick(null, null, head).large, null)
            } else {
                stats.pageNone()
            }
            persistSoon(context)
            image
        }
        // Arrived after its card showed as text: it grows in below the reading point, or waits until off screen.
        if (found != null) {
            promote(item.id)
            _arrivals.value = _arrivals.value + 1
        }
        return found
    }

    /** A Google News story takes its feed page's thumbnail: kept per story like a looked-up picture. */
    private fun useThumb(context: Context, item: FeedItem, url: String): String = useFound(context, item, url)

    /** A picture found for a story without its page (a Google News page, Bing): kept per story, and cards showing as text hear of it. */
    private fun useFound(context: Context, item: FeedItem, url: String): String {
        later.remove(item.id)
        storyRetry.clear(item.id)
        if (cache.put(item.id, url) != url) {
            noteSize(context, item.id, true, null)
            promote(item.id)
            persistSoon(context)
            _arrivals.value = _arrivals.value + 1
        }
        return url
    }

    // ---- Google News pages: every story's picture in one request per feed ----

    /**
     * After a rank: reads the Google News web page of each Google News feed in [feeds] (source id
     * to RSS URL) whose cards on screen still lack a picture, most such cards first, in the
     * background. Each page at most once per [PAGE_TTL_MS]; nothing when a round is running.
     */
    fun googlePages(context: Context, feeds: List<Pair<String, String>>) {
        if (feeds.isEmpty()) return
        lastGoogleFeeds = feeds
        ensureLoaded(context)
        // Off by default (Settings › About › Picture sources), and off for the session after a refusal.
        if (!lanes.pagesAllowed()) return
        val app = context.applicationContext
        synchronized(pageCalls) {
            if (pagesJob?.isActive == true) return
            pagesJob = ioScope.launch { runPages(app, feeds) }
        }
    }

    private suspend fun runPages(context: Context, feeds: List<Pair<String, String>>) {
        val wanted = HashMap<String, MutableSet<String>>()
        for (item in shown) {
            if (!item.fromGoogleNews || item.imageUrl != null) continue
            if (!cache[item.id].isNullOrEmpty() || googleThumb(item) != null) continue
            val id = GoogleNewsLinks.articleId(item.link) ?: continue
            wanted.getOrPut(item.sourceId) { HashSet() }.add(id)
        }
        val now = System.currentTimeMillis()
        val todo = feeds
            .filter { (id, url) -> !wanted[id].isNullOrEmpty() && GoogleNewsPages.pageUrl(url)?.let { now - (pageFetchedAt[it] ?: 0L) >= PAGE_TTL_MS } == true }
            .sortedByDescending { wanted[it.first]?.size ?: 0 }
        if (todo.isEmpty()) return
        pageRound.start(todo.map { it.first })
        try {
            for ((sourceId, rss) in todo) {
                val page = GoogleNewsPages.pageUrl(rss) ?: continue
                if (pageSkipReason() != null) break
                val wait = maxOf(lastGnewsAt, lastPageAt) + PAGE_GAP_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                if (pageSkipReason() != null) break
                val at = System.currentTimeMillis()
                synchronized(pageCalls) { pageCalls.addLast(at) }
                pageFetchedAt[page] = at
                try {
                    val want = wanted[sourceId].orEmpty()
                    val html = withContext(Dispatchers.IO) { fetchGooglePage(page) { GoogleNewsPages.hasAll(it, want) } }
                    val stories = withContext(Dispatchers.Default) { GoogleNewsPages.parse(html) }
                    val (thumbs, learned) = keepPage(stories)
                    stats.googlePage(System.currentTimeMillis(), thumbs, learned)
                    Log.d(TAG, "Google News page: ${stories.size} stories, $thumbs pictures, $learned links")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HttpStatusException) {
                    val now = System.currentTimeMillis()
                    if (e.refusal.kind == PictureSources.Kind.ERROR) {
                        stats.googlePageFailed(now, e.refusal.describe())
                        continue
                    }
                    // Refused (sorry page, 429, 403) or stuck on the consent page: the page path is
                    // off for this session; its waiting stories go straight on to their own lookups.
                    lanes.pageRefused(now, e.refusal.describe())
                    stats.googlePageRefused(now, "${e.refusal.kind.label}: ${e.refusal.describe()}; page path off for this session, per-story lookups carry on")
                    Log.i(TAG, "Google News page refused: ${e.refusal.describe()}")
                    pageRound.abort()
                    break
                } catch (e: Exception) {
                    stats.googlePageFailed(System.currentTimeMillis(), PictureHealth.reason(e))
                    Log.d(TAG, "Google News page failed: ${PictureHealth.reason(e)}")
                } finally {
                    // The per-story lane keeps its own spacing (lastGnewsAt): a page doesn't hold it up.
                    lastPageAt = System.currentTimeMillis()
                    pageRound.done(sourceId)
                    // Cards showing as text take their pictures; the feed decodes them and re-asks the rest.
                    _arrivals.value = _arrivals.value + 1
                    _settled.value = _settled.value + 1
                }
            }
        } finally {
            pageRound.abort()
            thumbsDirty = true
            persistSoon(context)
            _settled.value = _settled.value + 1
        }
    }

    @Volatile private var lastPageAt = 0L

    /** Keeps a page's pictures (by id and headline) and the publisher links it gives. Returns (pictures, new links). */
    private fun keepPage(stories: List<GoogleNewsPages.Story>): Pair<Int, Int> {
        var thumbs = 0
        var learned = 0
        val now = System.currentTimeMillis()
        for (s in stories) {
            s.picture?.let { url ->
                thumbs++
                synchronized(thumbsById) { thumbsById[s.articleId] = url to s.headlineKey }
                s.headlineKey?.let { thumbsByHeadline[it] = url }
            }
            val article = s.article ?: continue
            if (links.lookup(s.articleId, now) !is GoogleNewsLinks.LinkCache.Answer.Hit) {
                links.put(s.articleId, article)
                learned++
            }
        }
        if (thumbsByHeadline.size > MAX_THUMBS * 2) {
            val keep = synchronized(thumbsById) { thumbsById.values.mapNotNull { (url, key) -> key?.let { it to url } } }
            thumbsByHeadline.clear()
            keep.forEach { (k, u) -> thumbsByHeadline[k] = u }
        }
        if (learned > 0) linksDirty = true
        return thumbs to learned
    }

    /** Why a Google News page can't be read now (setting off, refused this session, or the hourly cap), or null. Never the per-story lane's pause. */
    private fun pageSkipReason(): String? {
        if (!lanes.pagesAllowed()) return "off"
        val now = System.currentTimeMillis()
        synchronized(pageCalls) {
            while (pageCalls.isNotEmpty() && now - pageCalls.first() > 3_600_000L) pageCalls.removeFirst()
            if (pageCalls.size >= PAGES_PER_HOUR) return "hourly cap"
        }
        return null
    }

    /**
     * A Google News web page. When Google's consent page stands in for it, asked once more with the
     * edition's hl/gl/ceid; a second consent page throws like a refusal ([HttpStatusException]).
     */
    private fun fetchGooglePage(page: String, doneWhen: ((String) -> Boolean)?): String = try {
        http(page, null, MAX_GNEWS_LIST_PAGE, acceptHtml = true, doneWhen = doneWhen)
    } catch (e: HttpStatusException) {
        if (e.refusal.kind != PictureSources.Kind.CONSENT) throw e
        http(GoogleNewsPages.withParams(page, googleNewsParams), null, MAX_GNEWS_LIST_PAGE, acceptHtml = true, doneWhen = doneWhen)
    }

    /** A per-story lookup was refused: only the per-story lane pauses. Returns the pause. */
    private fun noteRefused(): Long {
        val pause = lanes.storyRefused(System.currentTimeMillis())
        Log.i(TAG, "Google lookups paused ${pause / 60_000} min")
        return pause
    }

    /** The per-story lane's safety cap on signature GETs an hour. */
    @Suppress("UNUSED_PARAMETER")
    private fun lanePerHour(now: Long): Int = GNEWS_PER_HOUR

    /**
     * The picture from the publisher's own RSS feed ([PublisherFeeds]) for an article whose page
     * couldn't be read, or null (unknown publisher, feed unreachable, no match). Each feed is
     * fetched at most once per [PublisherFeeds.FEED_TTL_MS].
     */
    private suspend fun fromPublisherFeed(article: String, item: FeedItem): String? {
        val feeds = PublisherFeeds.feedsFor(hostOf(article))
        if (feeds.isEmpty()) return null
        for (feed in feeds) {
            val entries = publisherFeedLock.withLock {
                val now = System.currentTimeMillis()
                // A feed that couldn't be read is asked again after a minute, not after the full TTL.
                publisherFeeds[feed]?.takeIf { now - it.first < if (it.second.isEmpty()) 60_000L else PublisherFeeds.FEED_TTL_MS }?.second
                    ?: (runCatching { withContext(Dispatchers.IO) { FeedParser.parse(http(feed, null, MAX_HTML * 2)).items } }
                        .onFailure {
                            if (it is CancellationException) throw it
                            stats.publisherFeed(read = false)
                            stats.pageError(now, "publisher feed ${hostOf(feed)} ${PictureHealth.reason(it)}")
                        }
                        .onSuccess { stats.publisherFeed(read = true) }
                        .getOrDefault(emptyList()))
                        .also { publisherFeeds[feed] = now to it }
            }
            PublisherFeeds.match(entries, article, item.title, item.publisher)?.let { return it }
        }
        stats.publisherFeedNoMatch()
        return null
    }

    private fun hostOf(url: String): String = runCatching { URL(url).host }.getOrNull() ?: "?"

    private sealed interface GoogleAnswer {
        data class Found(val url: String) : GoogleAnswer
        /**
         * Not asked now: no failure noted. [later] when the lane skipped it (queue full, scrolled
         * past, paused, capped), so the story is asked again once it has room; not when the link is
         * waiting after a failure of its own.
         */
        data class Skipped(val later: Boolean) : GoogleAnswer
        data object Failed : GoogleAnswer
    }

    /**
     * A feed picture that is small or of unknown width: reads the article's `<head>` once and keeps
     * its picture when bigger ([PictureSize.pick]); either way the answer (large or small) is cached.
     */
    private suspend fun upgrade(context: Context, item: FeedItem): String? {
        val feedUrl = item.imageUrl ?: return null
        return gate.withPermit {
            sizes[item.id]?.let { return@withPermit bestUrl(context, item) }
            val head = try {
                withContext(Dispatchers.IO) { pageHead(item.link) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "picture upgrade failed: ${e.javaClass.simpleName}")
                null
            }
            val choice = PictureSize.pick(feedUrl, item.imageWidth, head ?: PictureSize.Head(null, null, null))
            // A page that couldn't be read leaves the feed's picture, sized by its own width.
            val large = if (head == null) PictureSize.largeFromFeed(item.imageWidth) else choice.large
            noteSize(context, item.id, large, choice.url?.takeIf { it != feedUrl })
            choice.url ?: feedUrl
        }
    }

    private fun gnewsLimited(): Boolean = skipReason() != null

    /**
     * The publisher URL behind a news.google.com/rss/articles/… link (kept per id on disk; a
     * failure waits with backoff). A non-Google link is its own article. Every outcome is counted
     * in [stats], skips too, so "nothing in logcat" still shows up in the diagnostics header.
     */
    private suspend fun resolveGoogle(link: String, index: Int): GoogleAnswer {
        if (!GoogleNewsLinks.isGoogleNews(link)) return GoogleAnswer.Found(link)
        val id = GoogleNewsLinks.articleId(link) ?: run {
            stats.googleFailed(System.currentTimeMillis(), "no article id in the link")
            return GoogleAnswer.Failed
        }
        when (val known = links.lookup(id, System.currentTimeMillis())) {
            is GoogleNewsLinks.LinkCache.Answer.Hit -> {
                stats.googleCached()
                return GoogleAnswer.Found(known.url)
            }
            GoogleNewsLinks.LinkCache.Answer.Failed -> {
                stats.skipped(PictureHealth.Skip.BACKOFF)
                return GoogleAnswer.Skipped(later = false)
            }
            GoogleNewsLinks.LinkCache.Answer.Miss -> Unit
        }
        GoogleNewsLinks.oldStyleUrl(id)?.let {
            stats.googleOldStyle()
            links.put(id, it)
            return GoogleAnswer.Found(it)
        }
        skipReason()?.let {
            stats.skipped(it)
            return GoogleAnswer.Skipped(later = true)
        }
        // Wait in the queue, nearest the screen first; the lane's worker answers (no thread held).
        val (waiter, token) = synchronized(gnewsQueue) {
            val added = gnewsQueue.add(id, index)
            if (added == null) {
                stats.skipped(PictureHealth.Skip.QUEUE_FULL)
                return GoogleAnswer.Skipped(later = true)
            }
            for (evicted in added.evicted) {
                stats.skipped(PictureHealth.Skip.QUEUE_FULL)
                gnewsWaiters.remove(evicted)?.complete(GoogleAnswer.Skipped(later = true))
            }
            gnewsWaiters.getOrPut(id) { CompletableDeferred() } to added.token
        }
        ensureGnewsWorker()
        try {
            return waiter.await()
        } catch (e: CancellationException) {
            // The card went away: stop holding its place (others asking for the same story keep it).
            synchronized(gnewsQueue) {
                if (id in gnewsQueue && gnewsQueue.release(id, token)) gnewsWaiters.remove(id)?.complete(GoogleAnswer.Skipped(later = true))
            }
            throw e
        }
    }

    /** Starts the lane's single worker when it isn't running. */
    private fun ensureGnewsWorker() {
        synchronized(gnewsQueue) {
            if (gnewsWorker?.isActive == true) return
            gnewsWorker = ioScope.launch { drainGnews() }
        }
    }

    /**
     * The lane's worker, in batches (the method github.com/mohamidi74/gnews-decoder measured: one
     * signature GET per article, then ONE batchexecute call for all of them). Each round takes up
     * to [BATCH_MAX] waiting stories, nearest the screen first, fetches their article pages'
     * signatures [SIGNATURE_CONCURRENCY] at a time, and decodes them all in one call; rounds are at
     * least [BATCH_GAP_MS] apart while stories wait. A refusal pauses the lane (15 min doubling).
     */
    private suspend fun drainGnews() {
        while (true) {
            // A moment for the cards coming on screen to join this round.
            delay(BATCH_GATHER_MS)
            val wait = lastGnewsAt + BATCH_GAP_MS - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            val reason = skipReason()
            val ids = synchronized(gnewsQueue) {
                if (reason != null) {
                    // Paused or capped: everyone waiting is queued for later and asked again when it opens.
                    for (key in gnewsQueue.clear()) {
                        stats.skipped(reason)
                        gnewsWaiters.remove(key)?.complete(GoogleAnswer.Skipped(later = true))
                    }
                    gnewsWorker = null
                    return
                }
                val taken = ArrayList<String>()
                while (taken.size < BATCH_MAX) {
                    val next = gnewsQueue.next()
                    for (key in next.dropped) {
                        stats.skipped(PictureHealth.Skip.SCROLLED_PAST)
                        gnewsWaiters.remove(key)?.complete(GoogleAnswer.Skipped(later = true))
                    }
                    taken += next.key ?: break
                }
                if (taken.isEmpty()) {
                    gnewsWorker = null
                    return
                }
                taken
            }
            gnewsBusy = true
            val answers = try {
                lookupBatch(ids)
            } finally {
                gnewsBusy = false
            }
            for (id in ids) {
                val answer = answers[id] ?: GoogleAnswer.Skipped(later = true)
                synchronized(gnewsQueue) { gnewsWaiters.remove(id) }?.complete(answer)
            }
            // Lane room again: the feed re-asks for stories queued for later.
            if (later.isNotEmpty()) _settled.value = _settled.value + 1
        }
    }

    /** One round of the lane: signatures for [ids], then one batchexecute call. Every id gets an answer. */
    private suspend fun lookupBatch(ids: List<String>): Map<String, GoogleAnswer> {
        val out = HashMap<String, GoogleAnswer>()
        val todo = ArrayList<String>()
        for (id in ids) {
            val known = links.lookup(id, System.currentTimeMillis()) as? GoogleNewsLinks.LinkCache.Answer.Hit
            when {
                known != null -> {
                    stats.googleCached()
                    out[id] = GoogleAnswer.Found(known.url)
                }
                // A Google News page brought its picture while it waited: no lookup needed.
                synchronized(thumbsById) { thumbsById.containsKey(id) } -> out[id] = GoogleAnswer.Skipped(later = false)
                else -> todo += id
            }
        }
        if (todo.isEmpty()) return out
        try {
            val signatures = signatures(todo)
            val now = System.currentTimeMillis()
            for ((id, result) in signatures) {
                result.exceptionOrNull()?.let { e ->
                    links.fail(id, now)
                    stats.googleFailed(now, "signature: ${PictureHealth.reason(e)}")
                    out[id] = GoogleAnswer.Failed
                }
            }
            val signed = signatures.mapNotNull { (id, r) -> r.getOrNull()?.let { id to it } }
            if (signed.isNotEmpty()) {
                val decoded = withContext(Dispatchers.IO) { decodeBatch(signed) }
                val at = System.currentTimeMillis()
                stats.googleBatch()
                lanes.storyOk()
                for ((id, _) in signed) {
                    val url = decoded[id]
                    if (url != null) {
                        links.put(id, url)
                        stats.googleOk(at)
                        out[id] = GoogleAnswer.Found(url)
                    } else {
                        links.fail(id, at)
                        stats.googleFailed(at, "batchexecute answered without this story's URL")
                        out[id] = GoogleAnswer.Failed
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RefusedException) {
            // Refused: the rest of the round waits for the lane to open again (not a failure of theirs).
            val pause = noteRefused()
            stats.googleRefused(System.currentTimeMillis(), "${e.refusal.describe()}, lookups paused ${pause / 60_000} min")
        } catch (e: Exception) {
            val now = System.currentTimeMillis()
            for (id in todo) if (id !in out) {
                links.fail(id, now)
                out[id] = GoogleAnswer.Failed
            }
            stats.googleFailed(now, "batchexecute: ${PictureHealth.reason(e)}")
            Log.d(TAG, "Google News batch failed: ${PictureHealth.reason(e)}")
        } finally {
            lastGnewsAt = System.currentTimeMillis()
            linksDirty = true
        }
        return out
    }

    /**
     * Each id's article page signature, [SIGNATURE_CONCURRENCY] at a time, or its failure. A
     * refusal (sorry page, 429) throws [RefusedException] for the whole round.
     */
    private suspend fun signatures(ids: List<String>): List<Pair<String, Result<Pair<String, String>>>> = coroutineScope {
        val permits = Semaphore(SIGNATURE_CONCURRENCY)
        ids.map { id ->
            async(Dispatchers.IO) {
                permits.withPermit {
                    noteLaneCall()
                    val r = runCatching { signatureOf(id) }
                    r.exceptionOrNull()?.let { if (it is RefusedException || it is CancellationException) throw it }
                    id to r
                }
            }
        }.awaitAll()
    }

    /** The article page's `data-n-a-ts` and `data-n-a-sg`, read only until they appear (they sit near its end). */
    private fun signatureOf(id: String): Pair<String, String> {
        val page = http("https://news.google.com/rss/articles/$id?$googleNewsParams", null, MAX_GNEWS_PAGE, stopAfter = "data-n-a-sg=")
        return GoogleNewsLinks.signature(page) ?: throw IOException("no signature on the article page (${page.length / 1024} KB read)")
    }

    /** ONE batchexecute call for every (id, signature); the publisher URL per id (rows matched by seq, not order). */
    private fun decodeBatch(signed: List<Pair<String, Pair<String, String>>>): Map<String, String> {
        val ceid = GoogleNewsLinks.ceidOf(googleNewsParams)
        val entries = signed.mapIndexed { i, (id, sig) -> GoogleNewsLinks.batchEntry(id, sig.first, sig.second, ceid, "g$i") }
        val response = http("https://news.google.com/_/DotsSplashUi/data/batchexecute", GoogleNewsLinks.batchBodyMany(entries), MAX_HTML * 2)
        val bySeq = GoogleNewsLinks.parseBatchMany(response)
        if (bySeq.isEmpty()) throw IOException("batchexecute answered without any URL (${response.length} chars)")
        return signed.mapIndexedNotNull { i, (id, _) -> bySeq["g$i"]?.let { id to it } }.toMap()
    }

    private fun noteLaneCall() {
        val now = System.currentTimeMillis()
        synchronized(gnewsCalls) { gnewsCalls.addLast(now) }
    }

    /** Why a Google lookup can't run now, or null when it can. Only the per-story lane's own pause (and a safety cap) counts. */
    private fun skipReason(): PictureHealth.Skip? {
        val now = System.currentTimeMillis()
        if (lanes.storyPaused(now)) return PictureHealth.Skip.PAUSED
        val cap = lanePerHour(now)
        synchronized(gnewsCalls) {
            while (gnewsCalls.isNotEmpty() && now - gnewsCalls.first() > 3_600_000L) gnewsCalls.removeFirst()
            if (gnewsCalls.size >= cap) return PictureHealth.Skip.HOURLY_CAP
        }
        return null
    }

    /** One story on its own: the article page's signature, then a one-entry batchexecute call (the test's row (a)). */
    private fun lookupGoogleNews(id: String): String {
        val (ts, sig) = signatureOf(id)
        val response = http("https://news.google.com/_/DotsSplashUi/data/batchexecute", GoogleNewsLinks.batchBody(id, ts, sig), MAX_HTML)
        return GoogleNewsLinks.parseBatch(response) ?: throw IOException("batchexecute answered without a URL")
    }

    /**
     * A page answered with something other than the page: a non-2xx status, Google's sorry page or
     * its consent page. [refusal] says what it was. The message names the host and path only for
     * Google (a publisher's article path stays out of the diagnostics).
     */
    private open class HttpStatusException(val refusal: PictureSources.Refusal, google: Boolean) :
        IOException(if (google) refusal.describe() else "HTTP ${refusal.code}")

    /** Google said no (429, 403 or its "sorry" page): back off. */
    private class RefusedException(refusal: PictureSources.Refusal) : HttpStatusException(refusal, google = true)

    /**
     * The article's `<head>` ([PictureSize.parseHead]): its picture as a full URL (site logos and
     * Google's own images left out), the picture's width and `max-image-preview`.
     */
    private fun pageHead(url: String): PictureSize.Head {
        val host = hostOf(url)
        if (host.endsWith("google.com")) return pageHeadWith(url, PictureSources.Ua.CHROME)
        val order = publisherUa.order(host)
        for ((i, ua) in order.withIndex()) {
            try {
                val head = pageHeadWith(url, ua)
                publisherUa.worked(host, ua)
                if (i > 0) stats.uaFallback()
                return head
            } catch (e: HttpStatusException) {
                // Refused with one User-Agent (HTTP 403): asked once more with the other.
                if (i == 0 && order.size > 1 && publisherUa.retryOn(e.refusal.code)) continue
                throw e
            }
        }
        throw IOException("no User-Agent left")
    }

    private fun pageHeadWith(url: String, ua: PictureSources.Ua): PictureSize.Head {
        val html = http(url, null, MAX_HTML, stopAfter = "</head>", ua = ua)
        val head = PictureSize.parseHead(html)
        val clean = head.image ?: return head
        if (clean.contains("googleusercontent.com") && url.contains("news.google.com")) return head.copy(image = null)
        // Site logos stand in for a missing picture on some pages; a card is better without them.
        if (LOGO.containsMatchIn(clean.substringBefore('?'))) return head.copy(image = null)
        val full = runCatching { URL(URL(url), clean).toString() }.getOrNull()
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        val upgraded = full?.let(FeedParser::upgradeImage)
        return head.copy(image = upgraded, width = if (upgraded != null && upgraded != full) FeedParser.UPGRADED_WIDTH else head.width)
    }

    private val LOGO = Regex("""(?i)(logo|favicon|default[-_]?(share|og|image)|placeholder)[^/]*\.(png|svg|jpe?g|webp)$""")

    /**
     * GETs (or POSTs [postBody] to) [url] and returns at most [maxBytes] of it as text, stopping
     * early a little after [stopAfter] appears (the end of <head>, say).
     */
    private fun http(
        url: String,
        postBody: String?,
        maxBytes: Int,
        stopAfter: String? = null,
        acceptHtml: Boolean = false,
        doneWhen: ((String) -> Boolean)? = null,
        ua: PictureSources.Ua = PictureSources.Ua.CHROME,
        userAgent: String? = null,
    ): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", userAgent ?: if (ua == PictureSources.Ua.APP) APP_UA else UA)
            c.setRequestProperty("Accept-Language", acceptLanguage)
            if (c.url.host?.endsWith("google.com") == true) {
                c.setRequestProperty("Cookie", GOOGLE_CONSENT)
                if (acceptHtml) c.setRequestProperty("Accept", ACCEPT_HTML)
            } else if (postBody == null && ua == PictureSources.Ua.CHROME && userAgent == null) {
                // What a browser sends for a page: without it some publishers' bot walls answer 403.
                c.setRequestProperty("Accept", ACCEPT_HTML)
                c.setRequestProperty("Upgrade-Insecure-Requests", "1")
                c.setRequestProperty("Sec-Fetch-Dest", "document")
                c.setRequestProperty("Sec-Fetch-Mode", "navigate")
                c.setRequestProperty("Sec-Fetch-Site", "none")
                c.setRequestProperty("Sec-Fetch-User", "?1")
            }
            if (postBody != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                c.outputStream.use { it.write(postBody.toByteArray()) }
            }
            val code = c.responseCode
            val finalHost = c.url.host.orEmpty()
            val google = finalHost.contains("google.com")
            val kind = PictureSources.classify(code, finalHost, c.url.path.orEmpty())
            if (kind != PictureSources.Kind.OK) {
                // Say exactly what came back: status, where the redirects ended, size, title.
                val refusal = refusal(c, code)
                when {
                    google && (kind == PictureSources.Kind.SORRY || kind == PictureSources.Kind.REFUSED) -> throw RefusedException(refusal)
                    else -> throw HttpStatusException(refusal, google)
                }
            }
            c.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                val out = java.io.ByteArrayOutputStream()
                val marker = stopAfter?.toByteArray()
                var tail = ByteArray(0)
                var markerAt = -1
                var nextCheck = DONE_CHECK_BYTES
                var doneAt = -1
                while (out.size() < maxBytes) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    val before = out.size()
                    out.write(buffer, 0, n)
                    if (doneWhen != null) {
                        // Everything wanted is on the page: read a little more (the rest of its story) and stop.
                        if (doneAt >= 0 && out.size() - doneAt > DONE_TAIL_BYTES) break
                        if (doneAt < 0 && out.size() >= nextCheck) {
                            nextCheck = out.size() + DONE_CHECK_BYTES
                            if (doneWhen(out.toString("UTF-8"))) doneAt = out.size()
                        }
                    }
                    if (marker == null) continue
                    if (markerAt < 0) {
                        // Search the new bytes plus the end of the old ones, so a split marker is found.
                        val window = tail + buffer.copyOf(n)
                        val at = indexOf(window, marker)
                        if (at >= 0) markerAt = before - tail.size + at
                        tail = window.copyOfRange((window.size - marker.size + 1).coerceAtLeast(0), window.size)
                    } else if (out.size() - markerAt > 4096) {
                        break
                    }
                }
                return out.toString("UTF-8")
            }
        } finally {
            c.disconnect()
        }
    }

    /** What a non-page answer was, reading at most 16 KB of its body for the title. */
    private fun refusal(c: HttpURLConnection, code: Int): PictureSources.Refusal {
        val body = runCatching {
            (c.errorStream ?: c.inputStream)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (out.size() < 16 * 1024) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8")
            }
        }.getOrNull()
        val length = c.contentLengthLong.takeIf { it >= 0 } ?: body?.length?.toLong() ?: -1L
        return PictureSources.Refusal(code, c.url.host.orEmpty(), c.url.path.orEmpty(), length, PictureSources.titleOf(body))
    }

    private const val DONE_CHECK_BYTES = 512 * 1024
    private const val DONE_TAIL_BYTES = 48 * 1024

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty()) return -1
        var i = 0
        val last = haystack.size - needle.size
        while (i <= last) {
            var j = 0
            while (j < needle.size && haystack[i + j] == needle[j]) j++
            if (j == needle.size) return i
            i++
        }
        return -1
    }

    // ---- Picture source settings (Settings › About & troubleshooting) ----

    @Volatile private var bingEnabled = false
    private var googlePagesState: MutableStateFlow<Boolean>? = null
    private var bingState: MutableStateFlow<Boolean>? = null

    private fun pictureSettings(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Reads the picture source settings once (both off unless turned on). */
    private fun loadSettings(context: Context) {
        val p = pictureSettings(context)
        lanes.pagesEnabled = p.getBoolean(KEY_GOOGLE_PAGES, false)
        bingEnabled = p.getBoolean(KEY_BING, false)
    }

    /** Whether Google News pages are read in bulk for their stories' pictures (off by default). */
    fun googlePagesSetting(context: Context): StateFlow<Boolean> = synchronized(this) {
        ensureLoaded(context)
        googlePagesState ?: MutableStateFlow(lanes.pagesEnabled).also { googlePagesState = it }
    }

    fun setGooglePages(context: Context, on: Boolean) {
        ensureLoaded(context)
        pictureSettings(context).edit().putBoolean(KEY_GOOGLE_PAGES, on).apply()
        lanes.pagesEnabled = on
        (googlePagesSetting(context) as MutableStateFlow).value = on
        // Turned off mid-round: the waiting stories go on to their own lookups now.
        if (!on) pageRound.abort()
    }

    /** Whether Bing News RSS is asked for pictures by headline (off by default). */
    fun bingSetting(context: Context): StateFlow<Boolean> = synchronized(this) {
        ensureLoaded(context)
        bingState ?: MutableStateFlow(bingEnabled).also { bingState = it }
    }

    fun setBing(context: Context, on: Boolean) {
        ensureLoaded(context)
        pictureSettings(context).edit().putBoolean(KEY_BING, on).apply()
        bingEnabled = on
        (bingSetting(context) as MutableStateFlow).value = on
    }

    // ---- Bing News RSS ----

    private val bingLock = Mutex()
    private val bingCalls = ArrayDeque<Long>()
    @Volatile private var lastBingAt = 0L
    @Volatile private var bingPausedUntil = 0L

    /**
     * A story's picture from Bing News RSS by its headline ([PictureSources.Bing]), or null (no
     * close match, paused, capped, or Bing unreachable). One search at a time, [BING_GAP_MS] apart.
     */
    private suspend fun bingPicture(item: FeedItem): String? = bingLock.withLock {
        val now = System.currentTimeMillis()
        if (now < bingPausedUntil) return@withLock null
        synchronized(bingCalls) {
            while (bingCalls.isNotEmpty() && now - bingCalls.first() > 3_600_000L) bingCalls.removeFirst()
            if (bingCalls.size >= BING_PER_HOUR) return@withLock null
            bingCalls.addLast(now)
        }
        val wait = lastBingAt + BING_GAP_MS - now
        if (wait > 0) delay(wait)
        try {
            val found = withContext(Dispatchers.IO) { bingSearch(item) }
            stats.bing(found != null)
            found?.image
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val at = System.currentTimeMillis()
            if (e is HttpStatusException && (e.refusal.code == 429 || e.refusal.code == 403) || e is BingNotRssException) bingPausedUntil = at + BING_PAUSE_MS
            stats.bingFailed(at, PictureHealth.reason(e))
            null
        } finally {
            lastBingAt = System.currentTimeMillis()
        }
    }

    private class BingNotRssException : IOException("answered without RSS (a web page or a check)")

    /** One Bing News RSS search for [item]'s headline; the matching item, or null. Throws when Bing can't be read. */
    private fun bingSearch(item: FeedItem): PictureSources.Bing.Item? {
        val xml = http(PictureSources.Bing.searchUrl(item.title, bingMarket), null, MAX_HTML, userAgent = PictureSources.Bing.USER_AGENT)
        if (!PictureSources.Bing.isRss(xml)) throw BingNotRssException()
        return PictureSources.Bing.best(PictureSources.Bing.parse(xml), item.title, item.publisher)
    }

    // ---- Card shapes across reopen and refresh ----

    private val _layoutEpoch = MutableStateFlow(0)

    /**
     * Bumps when cards may decide their shape again ([forgetLayouts], [reapplyPictures]); a story
     * card remembers its shape per story and per epoch (FeedScreen).
     */
    val layoutEpoch: StateFlow<Int> = _layoutEpoch.asStateFlow()

    /**
     * The feed was opened or pulled to refresh: every card laid out as text whose picture has since
     * arrived takes it now, even one that stayed on screen (at the top, say) the whole time, so
     * a card doesn't stay text for the rest of the session. Nothing else changes shape.
     */
    fun reapplyPictures() {
        var changed = false
        for ((id, layout) in layouts.entries.toList()) {
            if (layout != PictureSize.Layout.NONE) continue
            if (id in promoteWhenHidden || !cache[id].isNullOrEmpty()) {
                layouts.remove(id)
                changed = true
            }
        }
        promoteWhenHidden.clear()
        if (changed) {
            _arrivals.value = _arrivals.value + 1
            _layoutEpoch.value = _layoutEpoch.value + 1
        }
    }

    // ---- Test picture sources (Settings › About & troubleshooting) ----

    private const val TEST_STORIES = 8
    private const val TEST_GAP_MS = 2_500L
    @Volatile private var lastTest: List<String> = emptyList()
    private fun testFile(context: Context) = File(context.filesDir, "feed_picture_source_test_v1.txt")

    /** The last picture source test's table, as kept for the diagnostics. */
    fun lastTestLines(context: Context): List<String> {
        if (lastTest.isEmpty()) runCatching { testFile(context).takeIf { it.exists() }?.readLines() }.getOrNull()?.let { lastTest = it }
        return lastTest
    }

    /**
     * Tries each picture source once on up to [TEST_STORIES] current stories without a picture
     * (Google leads and publisher-direct stories, half each when there are enough), [TEST_GAP_MS]
     * between requests, and returns the table ([PictureSources.table]), also kept for the
     * diagnostics. [progress] hears (done, total). Stories are labelled by kind and host only.
     */
    suspend fun testSources(context: Context, candidates: List<FeedItem>, progress: (Int, Int) -> Unit = { _, _ -> }): List<String> {
        ensureLoaded(context)
        val pool = (shown.ifEmpty { candidates }).distinctBy { it.id }
        fun lacking(i: FeedItem) = i.imageUrl == null && bestUrl(context, i).isNullOrEmpty()
        val google = (pool.filter { it.fromGoogleNews && lacking(it) } + pool.filter { it.fromGoogleNews && !lacking(it) }).distinctBy { it.id }
        val direct = (pool.filter { !it.fromGoogleNews && lacking(it) } + pool.filter { !it.fromGoogleNews && it.imageUrl == null } + pool.filter { !it.fromGoogleNews })
            .distinctBy { it.id }
        val half = TEST_STORIES / 2
        val g = google.take(maxOf(half, TEST_STORIES - direct.size.coerceAtMost(half)))
        val picked = g + direct.take(TEST_STORIES - g.size)
        val trials = ArrayList<PictureSources.Trial>()
        var step = 0
        val total = picked.size
        progress(0, total)

        suspend fun <T> timed(block: suspend () -> T): Pair<Result<T>, Long> {
            val t0 = SystemClock.elapsedRealtime()
            val r = runCatching { block() }
            r.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            return r to (SystemClock.elapsedRealtime() - t0)
        }
        fun why(e: Throwable?): String = when (e) {
            is HttpStatusException -> e.refusal.let { r -> "HTTP ${r.code}" + if (r.kind == PictureSources.Kind.SORRY || r.kind == PictureSources.Kind.CONSENT) " ${r.kind.label}" else "" }
            null -> "?"
            else -> PictureHealth.reason(e).take(60)
        }

        // (b) One Google News page for the first Google story's feed (or top stories), shared by every Google story.
        var pageStories: List<GoogleNewsPages.Story>? = null
        var pageDetail = "no Google story"
        var pageMs = 0L
        if (g.isNotEmpty()) {
            val rss = lastGoogleFeeds.firstOrNull { it.first == g.first().sourceId }?.second ?: lastGoogleFeeds.firstOrNull()?.second
            val page = rss?.let { GoogleNewsPages.pageUrl(it) } ?: "https://news.google.com/topstories?$googleNewsParams"
            val (r, ms) = timed { withContext(Dispatchers.IO) { fetchGooglePage(page, null) } }
            pageMs = ms
            r.onSuccess { html ->
                val stories = withContext(Dispatchers.Default) { GoogleNewsPages.parse(html) }
                pageStories = stories
                keepPage(stories)
                pageDetail = "HTTP 200 ${hostOf(page)}${runCatching { URL(page).path }.getOrDefault("")}, ${html.length / 1024} KB, " +
                    "${stories.size} stories, ${stories.count { it.picture != null }} pictures, title \"${PictureSources.titleOf(html).orEmpty()}\""
            }.onFailure { e ->
                pageDetail = if (e is HttpStatusException) "${e.refusal.kind.label}: ${e.refusal.describe()}" else PictureHealth.reason(e)
                if (e is HttpStatusException && e.refusal.kind != PictureSources.Kind.ERROR) lanes.pageRefused(System.currentTimeMillis(), e.refusal.describe())
            }
            delay(TEST_GAP_MS)
        }

        fun labelOf(n: Int, item: FeedItem) = (if (item.fromGoogleNews) "G" else "P") + (n + 1) + " " +
            (item.publisherSite?.let(::hostOf)?.takeIf { it != "?" } ?: item.publisher.take(24))

        // (g) The lane's own method: every Google story's signature (3 at a time), then ONE batchexecute call.
        val batchIds = picked.withIndex().filter { it.value.fromGoogleNews }
            .mapNotNull { (n, item) -> GoogleNewsLinks.articleId(item.link)?.takeIf { GoogleNewsLinks.oldStyleUrl(it) == null }?.let { Triple(n, item, it) } }
        if (batchIds.isNotEmpty()) {
            val (r, ms) = timed {
                val sigs = signatures(batchIds.map { it.third })
                val signed = sigs.mapNotNull { (id, s) -> s.getOrNull()?.let { id to it } }
                val sigErrors = sigs.mapNotNull { (id, s) -> s.exceptionOrNull()?.let { id to why(it) } }.toMap()
                val decoded = if (signed.isEmpty()) emptyMap() else withContext(Dispatchers.IO) { decodeBatch(signed) }
                decoded to sigErrors
            }
            lastGnewsAt = System.currentTimeMillis()
            val decoded = r.getOrNull()?.first.orEmpty()
            val sigErrors = r.getOrNull()?.second.orEmpty()
            decoded.forEach { (id, url) -> links.put(id, url) }
            if (decoded.isNotEmpty()) linksDirty = true
            if (r.exceptionOrNull() is RefusedException) noteRefused()
            for ((n, item, id) in batchIds) {
                val url = decoded[id]
                trials += PictureSources.Trial(
                    PictureSources.Method.BATCH_DECODE, labelOf(n, item), url != null, ms / batchIds.size,
                    when {
                        url != null -> "publisher ${hostOf(url)}"
                        sigErrors[id] != null -> "signature: ${sigErrors[id]}"
                        r.isFailure -> why(r.exceptionOrNull())
                        else -> "no URL for this story"
                    },
                )
            }
            delay(TEST_GAP_MS)
        }

        for ((n, item) in picked.withIndex()) {
            val label = labelOf(n, item)
            var article: String? = if (item.fromGoogleNews) null else item.link
            if (item.fromGoogleNews) {
                val id = GoogleNewsLinks.articleId(item.link)
                // (a) Google per-story decode.
                if (id == null) {
                    trials += PictureSources.Trial(PictureSources.Method.GOOGLE_DECODE, label, false, 0, "no article id")
                } else {
                    val local = GoogleNewsLinks.oldStyleUrl(id)
                    if (local != null) {
                        article = local
                        trials += PictureSources.Trial(PictureSources.Method.GOOGLE_DECODE, label, true, 0, "decoded locally")
                    } else {
                        noteLaneCall()
                        val (r, ms) = timed { withContext(Dispatchers.IO) { lookupGoogleNews(id) } }
                        lastGnewsAt = System.currentTimeMillis()
                        r.onSuccess { url ->
                            article = url
                            links.put(id, url)
                            linksDirty = true
                            lanes.storyOk()
                        }.onFailure { if (it is RefusedException) noteRefused() }
                        trials += PictureSources.Trial(PictureSources.Method.GOOGLE_DECODE, label, r.isSuccess, ms, if (r.isSuccess) "publisher ${hostOf(article!!)}" else why(r.exceptionOrNull()))
                        delay(TEST_GAP_MS)
                    }
                    if (article == null) article = knownArticle(item)
                }
                // (b) Whether the Google News page had this story's picture.
                val onPage = pageStories?.firstOrNull { it.articleId == id && it.picture != null }
                    ?: GoogleNewsLinks.headlineKey(item.title, item.publisher)?.let { key -> pageStories?.firstOrNull { it.headlineKey == key && it.picture != null } }
                trials += PictureSources.Trial(
                    PictureSources.Method.GOOGLE_PAGE, label, onPage != null, pageMs,
                    when {
                        pageStories == null -> pageDetail.take(60)
                        onPage != null -> "picture"
                        else -> "not on the page"
                    },
                )
            } else {
                trials += PictureSources.Trial(PictureSources.Method.BATCH_DECODE, label, false, 0, "publisher-direct", skipped = true)
                trials += PictureSources.Trial(PictureSources.Method.GOOGLE_DECODE, label, false, 0, "publisher-direct", skipped = true)
                trials += PictureSources.Trial(PictureSources.Method.GOOGLE_PAGE, label, false, 0, "publisher-direct", skipped = true)
            }
            // (c) and (d) The publisher's page, with Chrome's headers and with the old app UA.
            val url = article
            for ((method, ua) in listOf(PictureSources.Method.PAGE_CHROME to PictureSources.Ua.CHROME, PictureSources.Method.PAGE_APP to PictureSources.Ua.APP)) {
                if (url == null || GoogleNewsLinks.isGoogleNews(url)) {
                    trials += PictureSources.Trial(method, label, false, 0, "no publisher URL")
                    continue
                }
                val (r, ms) = timed { withContext(Dispatchers.IO) { pageHeadWith(url, ua) } }
                val image = r.getOrNull()?.image
                trials += PictureSources.Trial(method, label, image != null, ms, when {
                    image != null -> "picture"
                    r.isSuccess -> "page read, no og:image"
                    else -> why(r.exceptionOrNull())
                })
                delay(TEST_GAP_MS)
            }
            // (e) The publisher's own RSS feed.
            val feeds = url?.let { PublisherFeeds.feedsFor(hostOf(it)) }.orEmpty()
            if (url == null || feeds.isEmpty()) {
                trials += PictureSources.Trial(PictureSources.Method.PUBLISHER_RSS, label, false, 0, if (url == null) "no publisher URL" else "no known feed for ${hostOf(url)}")
            } else {
                val (r, ms) = timed {
                    var hit: String? = null
                    for (feed in feeds) {
                        val entries = withContext(Dispatchers.IO) { FeedParser.parse(http(feed, null, MAX_HTML * 2)).items }
                        hit = PublisherFeeds.match(entries, url, item.title, item.publisher)
                        if (hit != null) break
                    }
                    hit
                }
                trials += PictureSources.Trial(PictureSources.Method.PUBLISHER_RSS, label, r.getOrNull() != null, ms, when {
                    r.getOrNull() != null -> "picture"
                    r.isSuccess -> "no matching story"
                    else -> why(r.exceptionOrNull())
                })
                delay(TEST_GAP_MS)
            }
            // (f) Bing News RSS by headline.
            run {
                val (r, ms) = timed { withContext(Dispatchers.IO) { bingSearch(item) } }
                val hit = r.getOrNull()
                trials += PictureSources.Trial(PictureSources.Method.BING, label, hit?.image != null, ms, when {
                    hit?.image != null -> "picture" + (hit.article?.let { " (${hostOf(it)})" } ?: "")
                    r.isSuccess -> "no close headline"
                    else -> why(r.exceptionOrNull())
                })
                lastBingAt = System.currentTimeMillis()
                delay(TEST_GAP_MS)
            }
            step++
            progress(step, total)
        }
        val at = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val lines = PictureSources.table(trials, at, picked.size) +
            listOf("  (b) page: $pageDetail".take(300))
        lastTest = lines
        runCatching { testFile(context).writeText(lines.joinToString("\n")) }
        persistSoon(context)
        return lines
    }

    /** The picture source test as it runs: [running], stories [done] of [total], and the table once finished. */
    data class SourceTest(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val lines: List<String> = emptyList())

    private val _sourceTest = MutableStateFlow(SourceTest())
    val sourceTest: StateFlow<SourceTest> = _sourceTest.asStateFlow()
    private var sourceTestJob: Job? = null

    /** Starts [testSources] in the background (it outlives the settings page); nothing when one is running. */
    fun startSourceTest(context: Context, candidates: List<FeedItem>) {
        val app = context.applicationContext
        synchronized(_sourceTest) {
            if (sourceTestJob?.isActive == true) return
            _sourceTest.value = SourceTest(running = true)
            sourceTestJob = ioScope.launch {
                val lines = try {
                    testSources(app, candidates) { done, total -> _sourceTest.value = SourceTest(true, done, total) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    listOf("picture source test failed: ${PictureHealth.reason(e)}")
                }
                _sourceTest.value = SourceTest(running = false, done = lines.size, total = lines.size, lines = lines)
            }
        }
    }

    /** The diagnostics lines after PictureHealth's: the page path, Bing, the publisher UA memory and the last source test. */
    private fun extraHealthLines(now: Long): List<String> {
        val pages = when {
            !lanes.pagesEnabled -> "off (setting)"
            lanes.pagesOffReason != null -> "off for this session after a refusal: ${lanes.pagesOffReason}"
            else -> "on"
        }
        val bing = if (bingEnabled) "on" + if (bingPausedUntil > now) ", paused" else "" else "off (setting)"
        return listOf(
            "pictures sources: Google News pages $pages; Bing News $bing (ok ${stats.bingOk}, no match ${stats.bingNone}, failed ${stats.bingFailed}); " +
                "per-story lane: batches of up to $BATCH_MAX, ${BATCH_GAP_MS / 1000} s apart, ${stats.googleBatches} decode calls",
        ) + lastTest
    }

    // ---- Disk cache ----

    // v2: v1 cached "no picture" for every Google News story, because the signature sits past
    // the first 256 KB of Google's page and the lookup always failed.
    private fun file(context: Context) = File(context.cacheDir, "fold_feed_images_v2.json")

    private fun sizesFile(context: Context) = File(context.cacheDir, "fold_feed_image_sizes_v1.json")

    // The file keeps its v1 name; its content is v2 (failures with backoff), and v1 failures are dropped on load.
    private fun linksFile(context: Context) = File(context.cacheDir, "fold_feed_gnews_links_v1.json")

    /** Google News pages' thumbnails: article id to [picture, headline key]. */
    private fun thumbsFile(context: Context) = File(context.cacheDir, "fold_feed_gnews_thumbs_v1.json")

    /** The counters behind the diagnostics header's "pictures" lines; in filesDir so a cache clear keeps the evidence. */
    private fun statsFile(context: Context) = File(context.filesDir, "feed_picture_stats_v1.json")

    @Volatile private var linksDirty = false

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching {
                val f = file(context)
                if (f.exists()) {
                    val o = JSONObject(f.readText())
                    o.keys().forEach { cache[it] = o.optString(it) }
                }
            }
            runCatching {
                val f = sizesFile(context)
                if (f.exists()) {
                    val o = JSONObject(f.readText())
                    o.keys().forEach { sizes[it] = o.optString(it) }
                }
            }
            runCatching {
                val f = linksFile(context)
                if (f.exists()) links.fromJson(f.readText())
            }
            runCatching {
                val f = thumbsFile(context)
                if (f.exists()) {
                    val o = JSONObject(f.readText())
                    o.keys().forEach { id ->
                        val a = o.optJSONArray(id) ?: return@forEach
                        val url = a.optString(0).takeIf { it.startsWith("https://") } ?: return@forEach
                        val key = a.optString(1).takeIf { it.isNotEmpty() }
                        synchronized(thumbsById) { thumbsById[id] = url to key }
                        key?.let { thumbsByHeadline[it] = url }
                    }
                }
            }
            runCatching {
                val f = statsFile(context)
                if (f.exists()) stats.fromJson(f.readText(), BuildConfig.VERSION_CODE)
            }
            runCatching { loadSettings(context) }
            runCatching { testFile(context).takeIf { it.exists() }?.readLines() }.getOrNull()?.let { lastTest = it }
            if (stats.build != BuildConfig.VERSION_CODE || stats.since == 0L) {
                stats.build = BuildConfig.VERSION_CODE
                stats.since = System.currentTimeMillis()
            }
            loaded = true
        }
    }

    /** Writes the caches off the main thread, at most one write at a time (later changes ride on the next). */
    private fun persistSoon(context: Context) {
        if (++dirty % 5 != 0 && !linksDirty && !thumbsDirty) return
        if (!persisting.compareAndSet(false, true)) return
        val app = context.applicationContext
        ioScope.launch {
            try {
                persist(app)
            } finally {
                persisting.set(false)
            }
        }
    }

    fun persist(context: Context) {
        runCatching {
            val entries = cache.entries.toList().takeLast(MAX_CACHE)
            val o = JSONObject()
            entries.forEach { o.put(it.key, it.value) }
            file(context).writeText(o.toString())
        }
        runCatching {
            val o = JSONObject()
            sizes.entries.toList().takeLast(MAX_CACHE).forEach { o.put(it.key, it.value) }
            sizesFile(context).writeText(o.toString())
        }
        runCatching {
            linksDirty = false
            linksFile(context).writeText(links.toJson())
        }
        runCatching {
            thumbsDirty = false
            val o = JSONObject()
            synchronized(thumbsById) { thumbsById.entries.toList() }.forEach { (id, v) ->
                o.put(id, org.json.JSONArray().put(v.first).put(v.second ?: ""))
            }
            thumbsFile(context).writeText(o.toString())
        }
        runCatching { statsFile(context).writeText(stats.toJson()) }
    }

    // ---- Diagnostics ----

    /** The cards' lead stories after a rank, and how many Google stories borrowed a picture by headline. */
    fun noteShown(leads: List<FeedItem>, borrowed: Int) {
        shown = leads
        stats.borrowed(borrowed)
    }

    /** A Google News feed (the stories, not a picture lookup) was refused with [code] (GlanceNet). */
    fun noteFeedRefused(code: Int) {
        stats.feedRefused(System.currentTimeMillis(), code)
    }

    /** The "pictures" lines of the diagnostics header (FeedDiagnostics). Never fails, never touches the network. */
    fun healthLines(context: Context): List<String> {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        val leads = shown
        var withPicture = 0
        var none = 0
        var waiting = 0
        var google = 0
        var googleWith = 0
        var fromPages = 0
        for (item in leads) {
            if (googleThumb(item) != null) fromPages++
            val url = bestUrl(context, item)?.ifEmpty { null }
            val has = url != null
            when {
                has -> withPicture++
                mayFind(context, item) -> waiting++
                else -> none++
            }
            if (item.fromGoogleNews) {
                google++
                if (has) googleWith++
            }
        }
        val calls = synchronized(gnewsCalls) { gnewsCalls.count { now - it <= 3_600_000L } }
        return PictureHealth.lines(
            stats,
            PictureHealth.Coverage(leads.size, withPicture, none, waiting, google, googleWith, fromPages),
            PictureHealth.Lane(
                pausedUntil = lanes.storyPausedUntil,
                callsLastHour = calls,
                perHour = lanePerHour(now),
                queued = synchronized(gnewsQueue) { gnewsQueue.size } + if (gnewsBusy) 1 else 0,
                linksKnown = links.size(),
                linksBackingOff = links.backingOff(),
                storiesBackingOff = storyRetry.size(),
                queuedForLater = later.count { now - it.value <= LATER_MAX_AGE_MS },
                opensAt = laneOpensAt(),
                pagesLastHour = synchronized(pageCalls) { pageCalls.count { now - it <= 3_600_000L } },
                pagesPerHour = PAGES_PER_HOUR,
                pagesPending = pageRound.pending.size,
            ),
            now,
        ) + extraHealthLines(now)
    }
}
