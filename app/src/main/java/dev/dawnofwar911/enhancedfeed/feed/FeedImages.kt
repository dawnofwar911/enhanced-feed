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
 *   Then the publisher's og:image. The lookup has its own lane ([resolveGoogle]): one at a time,
 *   [GNEWS_GAP_MS] apart, at most [GNEWS_PER_HOUR] per hour, and it never holds the shared [gate],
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
 * - Google News stories, first of all: their feed's Google News web page ([GoogleNewsPages]), read
 *   once per feed per [PAGE_TTL_MS] ([googlePages]), lists every story with its thumbnail and the
 *   publisher's URL, so one request covers a whole feed. Nightly 195 showed the per-story lookup
 *   below (one at a time, 60 an hour) could never keep up with ~90 Google leads. Pages are read
 *   [PAGE_GAP_MS] apart, at most [PAGES_PER_HOUR] an hour, only for feeds whose cards still lack a
 *   picture, stop reading once every wanted story is on the page, and share the lane's pause when
 *   Google refuses. Thumbnails are kept per article id and per headline ([googleThumb]); the
 *   per-story lookup stays as the fallback for stories the pages missed, nearest the screen first.
 *
 * - RSS stories whose feed picture is small or of unknown width ([PictureSize.wantsUpgrade]): the
 *   article's own og:image when it is bigger ([upgrade]), read in the same `<head>` fetch with its
 *   width and `max-image-preview`, which decide whether the card gets the large or the thumbnail
 *   layout ([PictureSize]).
 *
 * - A publisher page that refuses the app (HTTP 403, say): the picture from that publisher's own
 *   RSS feed when it is a known one ([PublisherFeeds]); page requests send a current mobile
 *   Chrome's User-Agent, Accept and Accept-Language, as a browser would.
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
    private const val ACCEPT_HTML = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
    private const val MAX_HTML = 512 * 1024
    private const val MAX_GNEWS_PAGE = 2 * 1024 * 1024
    // 60 an hour (two requests each, 1.5 s apart) stays well clear of Google's 429s, which pause the
    // lane anyway; the queue spends them on the cards nearest the screen, and headline borrowing
    // (GoogleNewsLinks.borrow) covers many Google stories with no lookup at all.
    private const val GNEWS_PER_HOUR = 60
    private const val GNEWS_GAP_MS = 1_500L
    private const val GNEWS_MAX_PENDING = 24
    private const val LATER_MAX_AGE_MS = 2 * 60 * 60_000L
    private const val GNEWS_RETRY_MS = 15 * 60_000L
    private const val GNEWS_RETRY_MAX_MS = 12 * 60 * 60_000L
    private const val GNEWS_PAUSE_MIN_MS = 15 * 60_000L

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
    private const val GNEWS_PAUSE_MS = 6 * 60 * 60_000L
    private const val RETRY_MS = 10 * 60_000L
    private const val RETRY_MAX_MS = 6 * 60 * 60_000L
    private const val MAX_CACHE = 600
    private const val NONE = ""

    /** Sent with every lookup: the current edition's language ([Edition.acceptLanguage]), set by FeedRepository. */
    @Volatile var acceptLanguage: String = Edition.LEGACY.acceptLanguage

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
    /** Feeds (source ids) whose Google News page is still to be read this round. */
    @Volatile private var pendingPageSources: Set<String> = emptySet()
    @Volatile private var thumbsDirty = false

    private val _arrivals = MutableStateFlow(0)

    /** Bumps whenever a picture turns up for a story after it was first asked for, so a card showing as text can take it. */
    val arrivals: StateFlow<Int> = _arrivals.asStateFlow()

    /** Known publishers' RSS feeds ([PublisherFeeds]), fetched when their pages refuse: feed URL to (when, entries). */
    private val publisherFeeds = ConcurrentHashMap<String, Pair<Long, List<FeedParser.Entry>>>()
    private val publisherFeedLock = Mutex()
    @Volatile private var lastGnewsAt = 0L
    @Volatile private var gnewsRefusals = 0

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
    @Volatile private var gnewsPausedUntil = 0L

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
        if (now < gnewsPausedUntil) return gnewsPausedUntil
        synchronized(gnewsCalls) {
            while (gnewsCalls.isNotEmpty() && now - gnewsCalls.first() > 3_600_000L) gnewsCalls.removeFirst()
            if (gnewsCalls.size >= GNEWS_PER_HOUR) return gnewsCalls.first() + 3_600_000L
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
    fun forgetLayouts() = layouts.clear()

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
        if (googleThumb(item) != null || item.sourceId in pendingPageSources) return true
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
            if (item.sourceId in pendingPageSources && GoogleNewsLinks.articleId(item.link)?.let { links.lookup(it, System.currentTimeMillis()) } !is GoogleNewsLinks.LinkCache.Answer.Hit) {
                // Its page is about to be read: wait for it (the card keeps its placeholder) rather
                // than spend a single lookup; only a story the page doesn't have goes on to the lane.
                if (skipNoted.add("page:" + item.id)) stats.skipped(PictureHealth.Skip.WAITING_FOR_PAGE)
                withTimeoutOrNull(PAGE_WAIT_MS) {
                    while (item.sourceId in pendingPageSources && googleThumb(item) == null) delay(300)
                }
                googleThumb(item)?.let { return useThumb(context, item, it) }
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
    private fun useThumb(context: Context, item: FeedItem, url: String): String {
        later.remove(item.id)
        storyRetry.clear(item.id)
        if (cache.put(item.id, url) != url) {
            noteSize(context, item.id, true, null)
            promote(item.id)
            persistSoon(context)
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
        ensureLoaded(context)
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
        pendingPageSources = todo.mapTo(HashSet()) { it.first }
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
                    val html = withContext(Dispatchers.IO) {
                        http(page, null, MAX_GNEWS_LIST_PAGE, acceptHtml = true, doneWhen = { GoogleNewsPages.hasAll(it, want) })
                    }
                    val stories = withContext(Dispatchers.Default) { GoogleNewsPages.parse(html) }
                    gnewsRefusals = 0
                    val (thumbs, learned) = keepPage(stories)
                    stats.googlePage(System.currentTimeMillis(), thumbs, learned)
                    Log.d(TAG, "Google News page: ${stories.size} stories, $thumbs pictures, $learned links")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RefusedException) {
                    val pause = noteRefused()
                    stats.googlePageRefused(System.currentTimeMillis(), "${e.message}, Google lookups paused ${pause / 60_000} min")
                    break
                } catch (e: Exception) {
                    stats.googlePageFailed(System.currentTimeMillis(), PictureHealth.reason(e))
                    Log.d(TAG, "Google News page failed: ${PictureHealth.reason(e)}")
                } finally {
                    lastPageAt = System.currentTimeMillis()
                    lastGnewsAt = lastPageAt
                    pendingPageSources = pendingPageSources - sourceId
                    // Cards showing as text take their pictures; the feed decodes them and re-asks the rest.
                    _arrivals.value = _arrivals.value + 1
                    _settled.value = _settled.value + 1
                }
            }
        } finally {
            pendingPageSources = emptySet()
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

    /** Why a Google News page can't be read now (Google refusing, or the hourly cap), or null. */
    private fun pageSkipReason(): PictureHealth.Skip? {
        val now = System.currentTimeMillis()
        if (now < gnewsPausedUntil) return PictureHealth.Skip.PAUSED
        synchronized(pageCalls) {
            while (pageCalls.isNotEmpty() && now - pageCalls.first() > 3_600_000L) pageCalls.removeFirst()
            if (pageCalls.size >= PAGES_PER_HOUR) return PictureHealth.Skip.HOURLY_CAP
        }
        return null
    }

    /** Google refused a request: every Google request pauses, 15 min at first, doubling to 6 h while it keeps refusing. Returns the pause. */
    private fun noteRefused(): Long {
        gnewsRefusals++
        val pause = (GNEWS_PAUSE_MIN_MS shl (gnewsRefusals - 1).coerceIn(0, 5)).coerceAtMost(GNEWS_PAUSE_MS)
        gnewsPausedUntil = System.currentTimeMillis() + pause
        Log.i(TAG, "Google News requests paused ${pause / 60_000} min")
        return pause
    }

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

    /** The lane's worker: looks up the nearest waiting story, one at a time, until none wait or the lane closes. */
    private suspend fun drainGnews() {
        while (true) {
            val reason = skipReason()
            val id = synchronized(gnewsQueue) {
                if (reason != null) {
                    // Paused or capped: everyone waiting is queued for later and asked again when it opens.
                    for (key in gnewsQueue.clear()) {
                        stats.skipped(reason)
                        gnewsWaiters.remove(key)?.complete(GoogleAnswer.Skipped(later = true))
                    }
                    gnewsWorker = null
                    return
                }
                val next = gnewsQueue.next()
                for (key in next.dropped) {
                    stats.skipped(PictureHealth.Skip.SCROLLED_PAST)
                    gnewsWaiters.remove(key)?.complete(GoogleAnswer.Skipped(later = true))
                }
                next.key ?: run {
                    gnewsWorker = null
                    return
                }
            }
            gnewsBusy = true
            val answer = try {
                lookupInLane(id)
            } finally {
                gnewsBusy = false
            }
            synchronized(gnewsQueue) { gnewsWaiters.remove(id) }?.complete(answer)
            // Lane room again: the feed re-asks for stories queued for later.
            if (later.isNotEmpty()) _settled.value = _settled.value + 1
        }
    }

    /** One Google lookup in the lane: spaced [GNEWS_GAP_MS] apart, counted against the hourly cap. */
    private suspend fun lookupInLane(id: String): GoogleAnswer {
        (links.lookup(id, System.currentTimeMillis()) as? GoogleNewsLinks.LinkCache.Answer.Hit)?.let {
            stats.googleCached()
            return GoogleAnswer.Found(it.url)
        }
        // A Google News page brought its picture while it waited: no lookup needed.
        if (synchronized(thumbsById) { thumbsById.containsKey(id) }) return GoogleAnswer.Skipped(later = false)
        val wait = lastGnewsAt + GNEWS_GAP_MS - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        synchronized(gnewsCalls) { gnewsCalls.addLast(System.currentTimeMillis()) }
        return try {
            val url = withContext(Dispatchers.IO) { lookupGoogleNews(id) }
            val now = System.currentTimeMillis()
            links.put(id, url)
            gnewsRefusals = 0
            stats.googleOk(now)
            GoogleAnswer.Found(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RefusedException) {
            val pause = noteRefused()
            stats.googleRefused(System.currentTimeMillis(), "${e.message}, lookups paused ${pause / 60_000} min")
            GoogleAnswer.Skipped(later = true)
        } catch (e: Exception) {
            val now = System.currentTimeMillis()
            val retry = links.fail(id, now)
            stats.googleFailed(now, PictureHealth.reason(e))
            Log.d(TAG, "Google News lookup failed: ${PictureHealth.reason(e)}, retry in ${retry / 60_000} min")
            GoogleAnswer.Failed
        } finally {
            lastGnewsAt = System.currentTimeMillis()
            linksDirty = true
        }
    }

    /** Why a Google lookup can't run now, or null when it can. */
    private fun skipReason(): PictureHealth.Skip? {
        val now = System.currentTimeMillis()
        if (now < gnewsPausedUntil) return PictureHealth.Skip.PAUSED
        synchronized(gnewsCalls) {
            while (gnewsCalls.isNotEmpty() && now - gnewsCalls.first() > 3_600_000L) gnewsCalls.removeFirst()
            if (gnewsCalls.size >= GNEWS_PER_HOUR) return PictureHealth.Skip.HOURLY_CAP
        }
        return null
    }

    /** The article page's signature, then batchexecute `Fbv4je` ([GoogleNewsLinks]). Throws with the reason when it fails. */
    private fun lookupGoogleNews(id: String): String {
        val page = http("https://news.google.com/rss/articles/$id", null, MAX_GNEWS_PAGE, stopAfter = "data-n-a-sg=")
        val (ts, sig) = GoogleNewsLinks.signature(page) ?: throw IOException("no signature on the article page (${page.length / 1024} KB read)")
        val response = http("https://news.google.com/_/DotsSplashUi/data/batchexecute", GoogleNewsLinks.batchBody(id, ts, sig), MAX_HTML)
        return GoogleNewsLinks.parseBatch(response) ?: throw IOException("batchexecute answered without a URL")
    }

    /** Google said no (429, 403 or its "sorry" page): back off. */
    private class RefusedException(message: String) : IOException(message)

    /**
     * The article's `<head>` ([PictureSize.parseHead]): its picture as a full URL (site logos and
     * Google's own images left out), the picture's width and `max-image-preview`.
     */
    private fun pageHead(url: String): PictureSize.Head {
        val html = http(url, null, MAX_HTML, stopAfter = "</head>")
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
    ): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept-Language", acceptLanguage)
            if (c.url.host?.endsWith("google.com") == true) {
                c.setRequestProperty("Cookie", GOOGLE_CONSENT)
                if (acceptHtml) c.setRequestProperty("Accept", ACCEPT_HTML)
            } else if (postBody == null) {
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
            val google = c.url.host?.contains("google.com") == true
            if (google && (code == 429 || code == 403)) throw RefusedException("HTTP $code")
            if (code !in 200..299) throw IOException("HTTP $code")
            // Google answers a refused call with a redirect to its "sorry" page.
            if (google && c.url.path.startsWith("/sorry")) throw RefusedException("sorry page")
            // Still sent to the consent page: no article here, try again later.
            if (c.url.host?.startsWith("consent.") == true) throw IOException("consent page")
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
                pausedUntil = gnewsPausedUntil,
                callsLastHour = calls,
                perHour = GNEWS_PER_HOUR,
                queued = synchronized(gnewsQueue) { gnewsQueue.size } + if (gnewsBusy) 1 else 0,
                linksKnown = links.size(),
                linksBackingOff = links.backingOff(),
                storiesBackingOff = storyRetry.size(),
                queuedForLater = later.count { now - it.value <= LATER_MAX_AGE_MS },
                opensAt = laneOpensAt(),
                pagesLastHour = synchronized(pageCalls) { pageCalls.count { now - it <= 3_600_000L } },
                pagesPerHour = PAGES_PER_HOUR,
                pagesPending = pendingPageSources.size,
            ),
            now,
        )
    }
}
