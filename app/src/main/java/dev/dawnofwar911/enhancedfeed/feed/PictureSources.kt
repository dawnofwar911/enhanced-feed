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
 * - [Lanes]: the per-story Google lookup lane backs off on its own (15 min doubling to 6 h).
 *   The Google News web page path was removed after nightly 200: from the phone it was refused
 *   (HTTP 429, google.com/sorry) every time, while the batched decode answered 4/4.
 * - [Refusal]: what a refused or odd Google answer was (status, where the redirects ended, size,
 *   the page title), for the diagnostics.
 * - [PublisherUa]: which User-Agent a publisher's site accepts, remembered per host. The app's
 *   old User-Agent goes first (nightly 200's test: same success as Chrome's headers, faster).
 * - [Bing]: Bing News RSS headline search, a free picture source with no key, used only as the
 *   last resort when a story's own page refuses the app or has no picture.
 * - [Trial]: the results table of Settings › About › Developer options › Test picture sources.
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
        val text = unescape(raw).replace(Regex("\\s+"), " ").trim()
            .replace(Regex("""(https?://[^\s?]+)\?\S*""")) { it.groupValues[1] + "?…" }
        return text.take(max).ifEmpty { null }
    }

    private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|amp|quot|lt|gt|apos|nbsp);""")

    /** HTML entities as text; anything unknown stays as it is. */
    fun unescape(text: String): String = ENTITY.replace(text) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"
            "quot" -> "\""
            "lt" -> "<"
            "gt" -> ">"
            "apos" -> "'"
            "nbsp" -> " "
            else -> (if (e.startsWith("#x")) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull())
                ?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: m.value
        }
    }

    // ---- The per-story Google lane ----

    /** Backoff state for the per-story Google lane. Thread safe. */
    class Lanes(
        private val storyPauseMinMs: Long = 15 * 60_000L,
        private val storyPauseMaxMs: Long = 6 * 60 * 60_000L,
    ) {
        /** The per-story lane: paused until, and refusals in a row. */
        @Volatile var storyPausedUntil: Long = 0L; private set
        @Volatile var storyRefusals: Int = 0; private set
        @Volatile var lastStoryRefusalAt: Long = 0L; private set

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
    }

    // ---- Publisher pages: which User-Agent works, per host ----

    /** [CHROME]: a current mobile Chrome's headers (nightly 195 to 200's default). [APP]: the app's User-Agent before that. */
    enum class Ua { CHROME, APP }

    /**
     * Remembers, per publisher host, which User-Agent its page answered. The app's old User-Agent
     * goes first (nightly 200's test from the phone: 7/8 pages, avg 240 ms, against 7/8 and 323 ms
     * for Chrome's headers); a host that refuses it with HTTP 403 is asked again once with Chrome's
     * headers, and whichever answers is tried first from then on. Thread safe, session only.
     */
    class PublisherUa(private val maxHosts: Int = 400) {
        private val works = LinkedHashMap<String, Ua>()

        /** The User-Agents to try for [host], best first. */
        @Synchronized
        fun order(host: String?): List<Ua> = when (works[key(host)]) {
            Ua.CHROME -> listOf(Ua.CHROME, Ua.APP)
            else -> listOf(Ua.APP, Ua.CHROME)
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
                ?.let { unescape(it.removePrefix("<![CDATA[").removeSuffix("]]>")).trim() }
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
         * What to search Bing for: the headline without the " - Publisher" ending Google News adds
         * ([stripOutlet]). Nightly 200 searched the whole Google headline and found none of the
         * four Google leads it tried.
         */
        fun query(headline: String, publisher: String?): String = stripOutlet(headline, publisher)

        /** The second search, when the first had no close headline: the same words limited to the publisher's site. */
        fun siteQuery(headline: String, publisher: String?, publisherHost: String?): String? {
            val host = publisherHost?.lowercase()?.removePrefix("www.")?.takeIf { it.contains('.') } ?: return null
            return query(headline, publisher) + " site:" + host
        }

        /**
         * The item that is this story, or null when none is close enough. Only items with a
         * picture count. An item is close when at least [MIN_OVERLAP] of the story's words (after
         * [words]: quotes and punctuation normalised, small words dropped) are in its headline, and
         * at least [MIN_COMMON] words are shared. Of the close ones, an item from the story's own
         * publisher ([sameOutlet]: its article's site, else its source's name) comes first, then
         * the largest overlap.
         */
        fun best(items: List<Item>, headline: String, publisher: String?, publisherHost: String? = null): Item? {
            val story = words(stripOutlet(headline, publisher))
            if (story.size < MIN_COMMON) return null
            return items.asSequence()
                .filter { it.image != null }
                .mapNotNull { item ->
                    val theirs = words(stripOutlet(item.title, item.source))
                    val common = story.count { it in theirs }
                    val overlap = common.toDouble() / story.size
                    if (common < MIN_COMMON || overlap < MIN_OVERLAP) null else Triple(item, sameOutlet(item, publisher, publisherHost), overlap)
                }
                .sortedWith(compareByDescending<Triple<Item, Boolean, Double>> { it.second }.thenByDescending { it.third })
                .firstOrNull()?.first
        }

        const val MIN_OVERLAP = 0.6
        const val MIN_COMMON = 3

        private val STOP = setOf(
            "a", "an", "the", "of", "to", "in", "on", "for", "and", "or", "as", "at", "by", "with", "from",
            "is", "are", "was", "were", "be", "been", "it", "its", "this", "that", "after", "over", "into",
            "than", "but", "not", "no",
        )

        /**
         * A headline's words for matching: curly quotes and dashes made plain, lower case, a
         * possessive "'s" dropped, split on anything that isn't a letter or digit, small words
         * ([STOP]) and single letters left out. "Archie Cruxton’s death" gives archie, cruxton, death.
         */
        fun words(title: String): Set<String> {
            val plain = title
                .replace('\u2019', '\'').replace('\u2018', '\'').replace('\u201C', '"').replace('\u201D', '"')
                .replace('\u2013', '-').replace('\u2014', '-')
                .lowercase()
                .replace(Regex("""'s\b"""), "")
            return plain.split(Regex("""[^\p{L}\p{N}]+"""))
                .filter { it.isNotEmpty() && it !in STOP && (it.length > 1 || it[0].isDigit()) }
                .toSet()
        }

        /**
         * Whether [item] comes from the story's publisher: the same site name in its article's host
         * ([siteName]: bbc.co.uk and bbc.com are both "bbc"), or the same source name (Bing's
         * "The Independent on MSN" counts as "The Independent").
         */
        fun sameOutlet(item: Item, publisher: String?, publisherHost: String?): Boolean {
            val mine = siteName(publisherHost)
            if (mine != null && siteName(item.article?.let { runCatching { URI(it).host }.getOrNull() }) == mine) return true
            if (publisher.isNullOrBlank() || item.source.isNullOrBlank()) return false
            val a = words(publisher)
            return a.isNotEmpty() && a == words(item.source.replace(Regex("""(?i)\s+on MSN$"""), ""))
        }

        private val SECOND_LEVEL = setOf("co", "com", "org", "net", "gov", "ac", "ltd", "plc")

        /** A host's site name: "bbc" for www.bbc.co.uk and bbc.com, "sky" for news.sky.com. Null for no host. */
        fun siteName(host: String?): String? {
            val labels = host?.lowercase()?.removePrefix("www.")?.split('.')?.filter { it.isNotEmpty() } ?: return null
            return when {
                labels.size >= 3 && labels[labels.size - 2] in SECOND_LEVEL && labels.last().length == 2 -> labels[labels.size - 3]
                labels.size >= 2 -> labels[labels.size - 2]
                else -> labels.firstOrNull()
            }
        }

        /**
         * A headline without its outlet: Google News's " - Publisher" ending, then a short
         * " | Outlet" ending a publisher adds itself ("… stabbing | ITV News - ITVX").
         */
        fun stripOutlet(title: String, publisher: String?): String {
            var t = title.trim()
            if (!publisher.isNullOrBlank()) {
                for (sep in listOf(" - ", " – ", " — ", " | ")) {
                    if (t.endsWith(sep + publisher, ignoreCase = true)) t = t.dropLast(sep.length + publisher.length).trim()
                }
            }
            val bar = t.lastIndexOf(" | ")
            if (bar > 0) {
                val tail = t.substring(bar + 3).trim()
                if (tail.isNotEmpty() && tail.split(' ').size <= 4) t = t.substring(0, bar).trim()
            }
            return t
        }
    }

    // ---- Test picture sources ----

    /** The methods Settings › About › Developer options › Test picture sources tries, in its table's order. */
    enum class Method(val code: String, val label: String) {
        GOOGLE_DECODE("a", "Google per-story decode (one batchexecute per story)"),
        PAGE_CHROME("c", "publisher page og:image, Chrome headers"),
        PAGE_APP("d", "publisher page og:image, old app UA"),
        PUBLISHER_RSS("e", "publisher's own RSS match"),
        BING("f", "Bing News RSS headline search (last resort)"),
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
