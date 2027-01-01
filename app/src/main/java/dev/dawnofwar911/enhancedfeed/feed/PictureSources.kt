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

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Enhanced Feed: the rules behind where story pictures come from, kept apart from the network
 * code in [FeedImages] so they are unit tested (PictureSourcesTest).
 *
 * - [Lanes]: the per-story Google lookup lane and the Google News web page path back off on
 *   their own. Nightly 198 showed Google refusing the web page (`/topstories`, `/topics/…`) while
 *   the per-story article pages and the RSS feeds kept answering; one page refusal used to pause
 *   every Google lookup for 15 minutes. Now a page refusal turns the page path off for the session
 *   and leaves the per-story lane alone.
 * - [Refusal]: what a refused or odd Google answer was (status, where the redirects ended, size,
 *   the page title), for the diagnostics.
 * - [PublisherUa]: which User-Agent a publisher's site accepts, remembered per host.
 * - [Bing]: Bing News RSS headline search, a free picture source with no key.
 * - [Trial]: the results table of Settings › About › Test picture sources.
 */
object PictureSources {

    // ---- Refusals ----

    /** How a Google answer that wasn't the page we asked for went wrong. */
    enum class Kind(val label: String) {
        /** `/sorry/`: Google's rate limit page ("unusual traffic"). */
        SORRY("rate limited (sorry page)"),
        /** consent.google.com: the cookie consent page stood in for the page. */
        CONSENT("consent page"),
        /** HTTP 429 or 403 without the sorry page. */
        REFUSED("refused"),
        /** Any other non-2xx status. */
        ERROR("error"),
        OK("ok"),
    }

    /** What an HTTP answer was: [code], where the redirects ended ([host] and [path], no query), its size and `<title>`. */
    data class Refusal(val code: Int, val host: String, val path: String, val length: Long, val title: String?) {
        val kind: Kind get() = classify(code, host, path)

        /** "HTTP 429 www.google.com/sorry/index, 3308 bytes, title "https://news.google.com/topstories…"" */
        fun describe(): String {
            val size = if (length >= 0) ", $length bytes" else ""
            val named = if (!title.isNullOrBlank()) ", title \"$title\"" else ""
            return "HTTP $code $host${path.take(40)}$size$named"
        }
    }

    fun classify(code: Int, host: String, path: String): Kind {
        val h = host.lowercase()
        return when {
            h.contains("google.") && path.startsWith("/sorry") -> Kind.SORRY
            h.startsWith("consent.") -> Kind.CONSENT
            code == 429 || code == 403 -> Kind.REFUSED
            code !in 200..299 -> Kind.ERROR
            else -> Kind.OK
        }
    }

    private val TITLE = Regex("""<title[^>]*>([^<]*)""", RegexOption.IGNORE_CASE)

    /** The first [max] characters of a page's `<title>`, URLs cut to host and path (no query), or null. */
    fun titleOf(html: String?, max: Int = 80): String? {
        html ?: return null
        val raw = TITLE.find(html)?.groupValues?.get(1) ?: return null
        val text = GoogleNewsPages.unescape(raw).replace(Regex("\\s+"), " ").trim()
            .replace(Regex("""(https?://[^\s?]+)\?\S*""")) { it.groupValues[1] + "?…" }
        return text.take(max).ifEmpty { null }
    }

    // ---- The two Google lanes ----

    /**
     * Backoff state for the per-story Google lane and the Google News web page path, each on its
     * own. Thread safe. [pagesEnabled] is the setting (off by default since nightly 199).
     */
    class Lanes(
        private val storyPauseMinMs: Long = 15 * 60_000L,
        private val storyPauseMaxMs: Long = 6 * 60 * 60_000L,
    ) {
        @Volatile var pagesEnabled: Boolean = false

        /** The per-story lane: paused until, and refusals in a row. */
        @Volatile var storyPausedUntil: Long = 0L; private set
        @Volatile var storyRefusals: Int = 0; private set
        @Volatile var lastStoryRefusalAt: Long = 0L; private set

        /** The page path, turned off for this session after a refusal (why, and when). */
        @Volatile var pagesOffReason: String? = null; private set
        @Volatile var pagesOffAt: Long = 0L; private set

        /** A per-story lookup was refused: the per-story lane pauses, 15 min doubling to 6 h. Returns the pause. */
        @Synchronized
        fun storyRefused(now: Long): Long {
            storyRefusals++
            lastStoryRefusalAt = now
            val pause = (storyPauseMinMs shl (storyRefusals - 1).coerceIn(0, 5)).coerceAtMost(storyPauseMaxMs)
            storyPausedUntil = now + pause
            return pause
        }

        @Synchronized
        fun storyOk() {
            storyRefusals = 0
        }

        fun storyPaused(now: Long): Boolean = now < storyPausedUntil

        /**
         * A Google News page was refused (sorry page, 429, 403) or stayed on the consent page after
         * its retry: the page path is off for the rest of the session. The per-story lane is not
         * touched.
         */
        @Synchronized
        fun pageRefused(now: Long, why: String) {
            pagesOffReason = why
            pagesOffAt = now
        }

        /** Whether a Google News page may be read now (the setting is on and no page was refused this session). */
        fun pagesAllowed(): Boolean = pagesEnabled && pagesOffReason == null
    }

    /**
     * The Google News pages still to be read this round, by feed (source id). Stories of a feed in
     * [pending] wait for its page instead of their own lookup; [abort] releases all of them at
     * once (a refusal, the setting turned off), so none waits out its timeout.
     */
    class PageRound {
        @Volatile var pending: Set<String> = emptySet(); private set

        @Synchronized fun start(sources: Collection<String>) { pending = sources.toSet() }

        @Synchronized fun done(source: String) { pending = pending - source }

        /** Ends the round: every waiting feed is released. Returns the feeds that were still waiting. */
        @Synchronized
        fun abort(): Set<String> {
            val was = pending
            pending = emptySet()
            return was
        }

        fun waiting(source: String): Boolean = source in pending
    }

    // ---- Publisher pages: which User-Agent works, per host ----

    /** [CHROME]: a current mobile Chrome's headers (since nightly 195). [APP]: the app's User-Agent before that. */
    enum class Ua { CHROME, APP }

    /**
     * Remembers, per publisher host, which User-Agent its page answered. A host that refused the
     * Chrome headers with HTTP 403 is asked again once with the app's; whichever answers is tried
     * first from then on. Thread safe, session only.
     */
    class PublisherUa(private val maxHosts: Int = 400) {
        private val works = LinkedHashMap<String, Ua>()

        /** The User-Agents to try for [host], best first. */
        @Synchronized
        fun order(host: String?): List<Ua> = when (works[key(host)]) {
            Ua.APP -> listOf(Ua.APP, Ua.CHROME)
            else -> listOf(Ua.CHROME, Ua.APP)
        }

        /** Whether a failure with [code] is worth one more try with the other User-Agent. */
        fun retryOn(code: Int): Boolean = code == 403

        @Synchronized
        fun worked(host: String?, ua: Ua) {
            val k = key(host) ?: return
            works.remove(k)
            works[k] = ua
            while (works.size > maxHosts) works.remove(works.keys.first())
        }

        @Synchronized
        fun known(host: String?): Ua? = works[key(host)]

        private fun key(host: String?) = host?.lowercase()?.removePrefix("www.")
    }

    // ---- Bing News RSS ----

    object Bing {
        /**
         * Bing answers its RSS only to a plain client's User-Agent: a browser's (or anything naming
         * Android) gets the HTML results page instead. Checked from the sandbox on 2027-01-01.
         */
        const val USER_AGENT = "EnhancedFeed/1.1"

        data class Item(val title: String, val source: String?, val image: String?, val article: String?)

        /** The Bing News RSS search for a headline, in [market] ("en-GB"). */
        fun searchUrl(headline: String, market: String): String =
            "https://www.bing.com/news/search?q=" + URLEncoder.encode(headline, "UTF-8") + "&format=rss&mkt=" + URLEncoder.encode(market, "UTF-8")

        /** The Bing market for an edition's language and country: "en-GB", "de-DE", "pt-BR". */
        fun market(language: String, country: String): String = "${language.lowercase()}-${country.uppercase()}"

        /** Whether [text] is Bing's RSS (not its HTML page or a captcha). */
        fun isRss(text: String): Boolean = text.trimStart().let { it.startsWith("<?xml") || it.startsWith("<rss") }

        private val ITEM = Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)

        private fun tag(block: String, name: String): String? =
            Regex("""<$name>(.*?)</$name>""", RegexOption.DOT_MATCHES_ALL).find(block)?.groupValues?.get(1)
                ?.let { GoogleNewsPages.unescape(it.removePrefix("<![CDATA[").removeSuffix("]]>")).trim() }
                ?.ifEmpty { null }

        fun parse(xml: String): List<Item> = ITEM.findAll(xml).mapNotNull { m ->
            val b = m.groupValues[1]
            val title = tag(b, "title") ?: return@mapNotNull null
            Item(title, tag(b, "News:Source"), tag(b, "News:Image")?.let(::image), tag(b, "link")?.let(::article))
        }.toList()

        /** A Bing thumbnail as https, asked 800 px wide (Bing caps it at the picture's own size). */
        fun image(raw: String): String? {
            val u = raw.trim()
            val https = when {
                u.startsWith("https://") -> u
                u.startsWith("http://") -> "https://" + u.removePrefix("http://")
                u.startsWith("//") -> "https:$u"
                else -> return null
            }
            val host = runCatching { URI(https).host }.getOrNull()?.lowercase() ?: return null
            if (!host.endsWith("bing.com") && !host.endsWith("bing.net")) return https
            if (Regex("""[?&]w=\d+""").containsMatchIn(https)) return https
            return https + (if (https.contains('?')) "&" else "?") + "w=800"
        }

        /** The publisher's URL from a Bing `apiclick.aspx?…&url=…` link, or the link itself when it's already the article. */
        fun article(link: String): String? {
            val l = link.trim()
            val host = runCatching { URI(l).host }.getOrNull()?.lowercase() ?: return null
            if (!host.endsWith("bing.com")) return l
            val q = l.substringAfter('?', "")
            val raw = q.split('&').firstOrNull { it.startsWith("url=") }?.removePrefix("url=") ?: return null
            val url = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull() ?: return null
            return url.takeIf { (it.startsWith("https://") || it.startsWith("http://")) && runCatching { URI(it).host }.getOrNull() != null }
        }

        /**
         * The item that is this story: the same headline key, else the most similar headline that
         * shares at least [MIN_SIMILARITY] of its words (a matching outlet counts a little extra).
         * Only items with a picture. Null when nothing is close enough.
         */
        fun best(items: List<Item>, headline: String, publisher: String?): Item? {
            val withPicture = items.filter { it.image != null }
            if (withPicture.isEmpty()) return null
            val clean = stripOutlet(headline, publisher)
            val key = GoogleNewsLinks.headlineKey(clean)
            if (key != null) withPicture.firstOrNull { GoogleNewsLinks.headlineKey(stripOutlet(it.title, it.source)) == key }?.let { return it }
            fun score(it: Item): Double {
                val s = PublisherFeeds.similarity(clean, stripOutlet(it.title, it.source))
                val sameOutlet = !publisher.isNullOrBlank() && it.source?.equals(publisher, ignoreCase = true) == true
                return s + if (sameOutlet) 0.1 else 0.0
            }
            val top = withPicture.maxByOrNull(::score) ?: return null
            return top.takeIf { PublisherFeeds.similarity(clean, stripOutlet(it.title, it.source)) >= MIN_SIMILARITY }
        }

        const val MIN_SIMILARITY = 0.55

        private fun stripOutlet(title: String, publisher: String?): String {
            var t = title.trim()
            if (!publisher.isNullOrBlank()) {
                for (sep in listOf(" - ", " – ", " — ", " | ")) {
                    if (t.endsWith(sep + publisher, ignoreCase = true)) t = t.dropLast(sep.length + publisher.length).trim()
                }
            }
            return t
        }
    }

    // ---- Test picture sources ----

    /** The methods Settings › About › Test picture sources tries, in its table's order. */
    enum class Method(val code: String, val label: String) {
        GOOGLE_DECODE("a", "Google per-story decode (one batchexecute per story)"),
        GOOGLE_PAGE("b", "Google News web page (bulk)"),
        PAGE_CHROME("c", "publisher page og:image, Chrome headers"),
        PAGE_APP("d", "publisher page og:image, old app UA"),
        PUBLISHER_RSS("e", "publisher's own RSS match"),
        BING("f", "Bing News RSS headline search"),
        BATCH_DECODE("g", "Google batched decode (signatures, then ONE batchexecute)"),
    }

    /**
     * One try of one [method] for one story. [story] is a label ("G1 bbc.co.uk"), never the
     * headline or the URL; [detail] says what came back (status, host, "picture", an error).
     * [skipped] when the method doesn't apply to the story (a publisher-direct story has no Google decode).
     */
    data class Trial(val method: Method, val story: String, val ok: Boolean, val ms: Long, val detail: String, val skipped: Boolean = false)

    /** The results as text lines: a summary per method, then one line per try. */
    fun table(trials: List<Trial>, at: String, stories: Int): List<String> {
        val out = ArrayList<String>()
        out += "picture source test $at: $stories stories"
        for (m in Method.entries) {
            val mine = trials.filter { it.method == m && !it.skipped }
            if (mine.isEmpty()) {
                out += "  (${m.code}) ${m.label}: not tried"
                continue
            }
            val ok = mine.count { it.ok }
            val avg = mine.sumOf { it.ms } / mine.size
            val errors = mine.filter { !it.ok }.map { it.detail }.groupingBy { it }.eachCount()
                .entries.sortedByDescending { it.value }.take(3)
                .joinToString("; ") { if (it.value > 1) "${it.key} ×${it.value}" else it.key }
            out += "  (${m.code}) ${m.label}: $ok/${mine.size} ok, avg ${avg} ms" + if (errors.isNotEmpty()) " — $errors" else ""
        }
        out += "  per story:"
        for (story in trials.map { it.story }.distinct()) {
            val row = Method.entries.joinToString("  ") { m ->
                val t = trials.firstOrNull { it.story == story && it.method == m }
                when {
                    t == null || t.skipped -> "${m.code}:-"
                    t.ok -> "${m.code}:ok(${t.ms}ms)"
                    else -> "${m.code}:no(${t.detail.take(40)})"
                }
            }
            out += "    $story  $row"
        }
        return out
    }
}
