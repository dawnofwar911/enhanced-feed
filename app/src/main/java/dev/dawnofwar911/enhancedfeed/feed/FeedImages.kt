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
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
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
 *   [GNEWS_GAP_MS] apart, at most [GNEWS_PER_HOUR] per hour and [GNEWS_MAX_QUEUED] waiting, and it
 *   never holds the shared [gate], so a slow Google lookup can't keep RSS stories from their
 *   pictures (1.1.1 held the gate while it queued, and cards gave up waiting and showed as text).
 *   After Google refuses one (HTTP 429 or its "sorry" page) lookups pause, 15 min at first and
 *   doubling to 6 h while refusals continue. Google's cookie-consent page (EU and UK) would stand
 *   in for the article, so Google requests carry the consent cookies that skip it.
 *   The publisher URL is kept on disk per id ([GoogleNewsLinks.LinkCache]): the story then opens,
 *   shares and shows its favicon from the publisher's site. A failed lookup waits with backoff and
 *   is tried again; it is never cached for good.
 *
 * - RSS stories whose feed picture is small or of unknown width ([PictureSize.wantsUpgrade]): the
 *   article's own og:image when it is bigger ([upgrade]), read in the same `<head>` fetch with its
 *   width and `max-image-preview`, which decide whether the card gets the large or the thumbnail
 *   layout ([PictureSize]).
 *
 * Results are cached on disk per story (= per link), "no picture" too when the page was read and
 * had none. A lookup that failed (network, a refused or broken page, Google) is retried later with
 * backoff ([storyRetry]). Every outcome, skips included, is counted for the diagnostics header
 * ([PictureHealth], [healthLines]), so a report says what happened without logcat.
 */
object FeedImages {
    private const val TAG = "FeedImages"
    private const val UA = "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36"
    private const val MAX_HTML = 512 * 1024
    private const val MAX_GNEWS_PAGE = 2 * 1024 * 1024
    private const val GNEWS_PER_HOUR = 30
    private const val GNEWS_GAP_MS = 1_500L
    private const val GNEWS_MAX_QUEUED = 2
    private const val GNEWS_RETRY_MS = 15 * 60_000L
    private const val GNEWS_RETRY_MAX_MS = 12 * 60 * 60_000L
    private const val GNEWS_PAUSE_MIN_MS = 15 * 60_000L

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
    private val gnewsLane = Mutex()
    private val gnewsQueued = AtomicInteger(0)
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
    fun prefetch(context: Context, item: FeedItem, widthPx: Int, heightPx: Int) {
        requestedAt.putIfAbsent(item.id, SystemClock.elapsedRealtime())
        if (item.id in settledIds || inFlight.containsKey(item.id)) return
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
                val url = known ?: resolve(app, item)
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
            gnewsQueued.get() >= GNEWS_MAX_QUEUED + 1 && skipReason() == null -> PictureHealth.Skip.QUEUE_FULL
            else -> skipReason() ?: return
        }
        stats.skipped(why)
    }

    private fun markSettled(id: String) {
        if (settledIds.add(id)) _settled.value = _settled.value + 1
    }

    /** Whether a story's picture question is answered: decoded, none, or failed. */
    fun isSettled(context: Context, item: FeedItem): Boolean {
        if (item.id in settledIds) return true
        if (inFlight.containsKey(item.id)) return false
        if (item.imageUrl != null) return false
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
        return item.imageUrl ?: cache[item.id]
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
        val id = GoogleNewsLinks.articleId(item.link) ?: return !GoogleNewsLinks.isGoogleNews(item.link)
        return when (links.lookup(id, now)) {
            is GoogleNewsLinks.LinkCache.Answer.Hit -> true
            GoogleNewsLinks.LinkCache.Answer.Failed -> false
            GoogleNewsLinks.LinkCache.Answer.Miss -> GoogleNewsLinks.oldStyleUrl(id) != null || (!gnewsLimited() && gnewsQueued.get() < GNEWS_MAX_QUEUED + 1)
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

    suspend fun resolve(context: Context, item: FeedItem): String? {
        if (item.imageUrl != null) return if (mayUpgrade(context, item)) upgrade(context, item) else bestUrl(context, item)
        ensureLoaded(context)
        cache[item.id]?.let { return it.ifEmpty { null } }
        if (!storyRetry.due(item.id, System.currentTimeMillis())) return null
        // A Google News story first needs its publisher's URL, in its own lane (never holding the gate).
        val article = if (item.fromGoogleNews) {
            when (val g = resolveGoogle(item.link)) {
                is GoogleAnswer.Found -> g.url
                GoogleAnswer.Skipped -> return null
                GoogleAnswer.Failed -> {
                    storyRetry.fail(item.id, System.currentTimeMillis())
                    persistSoon(context)
                    return null
                }
            }
        } else {
            item.link
        }
        return gate.withPermit {
            cache[item.id]?.let { return@withPermit it.ifEmpty { null } }
            val head = try {
                withContext(Dispatchers.IO) { pageHead(article) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Not "no picture": the page couldn't be read now. Tried again later, with backoff.
                val wait = storyRetry.fail(item.id, System.currentTimeMillis())
                stats.pageError(System.currentTimeMillis(), "${hostOf(article)} ${PictureHealth.reason(e)}")
                Log.d(TAG, "picture page failed (${hostOf(article)}): ${PictureHealth.reason(e)}, retry in ${wait / 60_000} min")
                persistSoon(context)
                return@withPermit null
            }
            storyRetry.clear(item.id)
            val found = head.image
            cache[item.id] = found ?: NONE
            if (found != null) {
                stats.pageFound()
                noteSize(context, item.id, PictureSize.pick(null, null, head).large, null)
            } else {
                stats.pageNone()
            }
            persistSoon(context)
            found
        }
    }

    private fun hostOf(url: String): String = runCatching { URL(url).host }.getOrNull() ?: "?"

    private sealed interface GoogleAnswer {
        data class Found(val url: String) : GoogleAnswer
        /** Not asked now (paused, capped, queue full, waiting after a failure): no failure noted. */
        data object Skipped : GoogleAnswer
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
    private suspend fun resolveGoogle(link: String): GoogleAnswer {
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
                return GoogleAnswer.Skipped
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
            return GoogleAnswer.Skipped
        }
        if (gnewsQueued.incrementAndGet() > GNEWS_MAX_QUEUED + 1) {
            gnewsQueued.decrementAndGet()
            stats.skipped(PictureHealth.Skip.QUEUE_FULL)
            return GoogleAnswer.Skipped
        }
        try {
            // One lookup at a time, spaced out; suspends (no thread or gate held while it waits).
            return gnewsLane.withLock {
                (links.lookup(id, System.currentTimeMillis()) as? GoogleNewsLinks.LinkCache.Answer.Hit)?.let {
                    stats.googleCached()
                    return@withLock GoogleAnswer.Found(it.url)
                }
                skipReason()?.let {
                    stats.skipped(it)
                    return@withLock GoogleAnswer.Skipped
                }
                val wait = lastGnewsAt + GNEWS_GAP_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                synchronized(gnewsCalls) { gnewsCalls.addLast(System.currentTimeMillis()) }
                try {
                    val url = withContext(Dispatchers.IO) { lookupGoogleNews(id) }
                    val now = System.currentTimeMillis()
                    links.put(id, url)
                    gnewsRefusals = 0
                    stats.googleOk(now)
                    GoogleAnswer.Found(url)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RefusedException) {
                    val now = System.currentTimeMillis()
                    gnewsRefusals++
                    val pause = (GNEWS_PAUSE_MIN_MS shl (gnewsRefusals - 1).coerceIn(0, 5)).coerceAtMost(GNEWS_PAUSE_MS)
                    gnewsPausedUntil = now + pause
                    stats.googleRefused(now, "${e.message}, lookups paused ${pause / 60_000} min")
                    Log.i(TAG, "Google News lookups paused ${pause / 60_000} min: ${e.message}")
                    GoogleAnswer.Skipped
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
        } finally {
            gnewsQueued.decrementAndGet()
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
    private fun http(url: String, postBody: String?, maxBytes: Int, stopAfter: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept-Language", acceptLanguage)
            if (c.url.host?.endsWith("google.com") == true) c.setRequestProperty("Cookie", GOOGLE_CONSENT)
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
                while (out.size() < maxBytes) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    val before = out.size()
                    out.write(buffer, 0, n)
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
        if (++dirty % 5 != 0 && !linksDirty) return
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
        for (item in leads) {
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
            PictureHealth.Coverage(leads.size, withPicture, none, waiting, google, googleWith),
            PictureHealth.Lane(
                pausedUntil = gnewsPausedUntil,
                callsLastHour = calls,
                perHour = GNEWS_PER_HOUR,
                queued = gnewsQueued.get(),
                linksKnown = links.size(),
                linksBackingOff = links.backingOff(),
                storiesBackingOff = storyRetry.size(),
            ),
            now,
        )
    }
}
