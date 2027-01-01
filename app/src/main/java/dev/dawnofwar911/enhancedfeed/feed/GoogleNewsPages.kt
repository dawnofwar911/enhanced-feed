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
import java.util.Base64

/**
 * Enhanced Feed: Google News's own web pages, read once per feed for the pictures of all its
 * stories. A Google News RSS feed (Top stories, a section, a search) carries no pictures, but the
 * matching web page (the same path without `/rss`) lists every story with its thumbnail
 * (`/api/attachments/<token>=-w…-h…`, or an `lh3.googleusercontent.com` picture), its `./read/<id>`
 * link (the same id as the feed's `/rss/articles/<id>`), its headline and, packed in the link's
 * `jslog`, the publisher's own URL. One request per feed instead of one lookup per story.
 *
 * Pure Kotlin, unit tested against a cut-down page (GoogleNewsPagesTest); [FeedImages] fetches the
 * pages. The parser is deliberately tolerant: a story is a stretch of the page between two
 * `<article` tags (or, in pages without them, two story links `jsname="hXwDdf"`), and each part is
 * looked for on its own, so a changed class name or order doesn't lose the rest.
 */
object GoogleNewsPages {

    /** What the page says about one story. [headlineKey] is [GoogleNewsLinks.headlineKey] of its headline. */
    data class Story(
        val articleId: String,
        val headlineKey: String?,
        val picture: String?,
        val article: String?,
    )

    /** The picture width asked of Google: a phone-wide card, as a small WebP. */
    const val CARD_WIDTH = 720

    /** Pictures smaller than this (publisher logos, avatars) are not story pictures. */
    private const val MIN_SIDE = 60

    /**
     * The web page for a Google News RSS feed: `/rss/topics/X?…` to `/topics/X?…`,
     * `/rss/search?q=…` to `/search?q=…`, `/rss/headlines/section/topic/X` to the same without
     * `/rss`, and the top stories feed (`/rss?…`) to `/topstories?…`. Null for anything else.
     */
    fun pageUrl(rssUrl: String): String? {
        val u = runCatching { URI(rssUrl) }.getOrNull() ?: return null
        val host = u.host?.lowercase() ?: return null
        if (host != "news.google.com") return null
        val path = u.rawPath.orEmpty()
        if (path != "/rss" && !path.startsWith("/rss/")) return null
        var rest = path.removePrefix("/rss").trimEnd('/')
        if (rest.isEmpty()) rest = "/topstories"
        if (rest.startsWith("/articles/")) return null
        val query = u.rawQuery?.split('&')?.filterNot { it.startsWith("oc=") }?.joinToString("&")?.takeIf { it.isNotEmpty() }
        return "https://news.google.com$rest" + (query?.let { "?$it" } ?: "")
    }

    /**
     * [page] with the edition's `hl`, `gl` and `ceid` ([params], "hl=en-GB&gl=GB&ceid=GB:en") for
     * any of them it lacks: asked again with them when Google's consent page stood in for it.
     */
    fun withParams(page: String, params: String): String {
        val have = page.substringAfter('?', "").split('&').map { it.substringBefore('=') }.toSet()
        val add = params.split('&').filter { it.isNotEmpty() && it.substringBefore('=') !in have }
        if (add.isEmpty()) return page
        return page + (if (page.contains('?')) "&" else "?") + add.joinToString("&")
    }

    /** Whether [page] (read so far) has a story link for every id in [wanted], so reading can stop early. */
    fun hasAll(page: String, wanted: Collection<String>): Boolean =
        wanted.isNotEmpty() && wanted.all { page.contains("/read/$it") || page.contains("/articles/$it") }

    /** The stories on [page], in order, one per article id (the first with a picture wins). */
    fun parse(page: String): List<Story> {
        if (page.isEmpty()) return emptyList()
        val out = LinkedHashMap<String, Story>()
        for (block in blocks(page)) {
            val story = story(block) ?: continue
            val old = out[story.articleId]
            out[story.articleId] = when {
                old == null -> story
                else -> old.copy(
                    picture = old.picture ?: story.picture,
                    headlineKey = old.headlineKey ?: story.headlineKey,
                    article = old.article ?: story.article,
                )
            }
        }
        return out.values.toList()
    }

    private const val MAX_BLOCK = 24 * 1024

    private fun blocks(page: String): List<String> {
        val starts = ARTICLE.findAll(page).map { it.range.first }.toList()
            .takeIf { it.size >= 2 } ?: STORY_LINK.findAll(page).map { it.range.first }.toList()
        if (starts.isEmpty()) return emptyList()
        return starts.mapIndexed { i, at ->
            val end = minOf(if (i + 1 < starts.size) starts[i + 1] else page.length, at + MAX_BLOCK)
            page.substring(at, end)
        }
    }

    private val ARTICLE = Regex("""<article\b""", RegexOption.IGNORE_CASE)
    private val STORY_LINK = Regex("""jsname="hXwDdf"""")
    private val ID_LINK = Regex("""(?:href="|https://news\.google\.com)(?:\.)?/(?:read|articles)/([A-Za-z0-9_-]{8,}={0,2})""")
    private val ANCHOR = Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val IMG = Regex("""<(?:img|source)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("""\b(src|data-src|srcset|data-srcset)\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
    private val JSLOG = Regex("""jslog="[^"]*?\b5:([A-Za-z0-9+/_=-]{8,});""")
    private val TAG = Regex("""<[^>]*>""")

    private fun story(block: String): Story? {
        val id = ID_LINK.find(block)?.groupValues?.get(1) ?: return null
        val picture = picture(block)
        val headline = headline(block, id)
        val article = JSLOG.find(block)?.groupValues?.get(1)?.let(::packedArticle)
        return Story(id, headline?.let { GoogleNewsLinks.headlineKey(it) }, picture, article)
    }

    /** The story's picture: the first big-enough Google-hosted `<img>`/`<source>` in its block, full and card-sized. */
    private fun picture(block: String): String? {
        for (tag in IMG.findAll(block)) {
            val attrs = ATTR.findAll(tag.value).associate { it.groupValues[1].lowercase() to unescape(it.groupValues[2]) }
            val candidates = listOfNotNull(attrs["src"], attrs["data-src"]) +
                listOfNotNull(attrs["srcset"], attrs["data-srcset"]).flatMap { set -> set.split(',').map { it.trim().substringBefore(' ') } }
            for (raw in candidates) {
                val url = absolute(raw) ?: continue
                if (!isStoryPicture(url)) continue
                return sized(url)
            }
        }
        return null
    }

    private fun absolute(raw: String): String? {
        val s = raw.trim()
        return when {
            s.isEmpty() -> null
            s.startsWith("https://") -> s
            s.startsWith("http://") -> "https://" + s.removePrefix("http://")
            s.startsWith("//") -> "https:$s"
            s.startsWith("./") -> "https://news.google.com" + s.substring(1)
            s.startsWith("/") -> "https://news.google.com$s"
            else -> null
        }
    }

    /** A Google News thumbnail (not a favicon, a logo or an avatar). */
    fun isStoryPicture(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
        val attachment = host == "news.google.com" && url.contains("/api/attachments/")
        val hosted = host.endsWith("googleusercontent.com")
        if (!attachment && !hosted) return false
        if (url.contains("favicon", ignoreCase = true)) return false
        val (w, h) = size(url)
        if (w != null && w < MIN_SIDE) return false
        if (h != null && h < MIN_SIDE) return false
        return true
    }

    private val SIZE_W = Regex("""(?:^|-)w(\d{1,4})(?=-|$)""")
    private val SIZE_H = Regex("""(?:^|-)h(\d{1,4})(?=-|$)""")
    private val SIZE_S = Regex("""(?:^|-)s(\d{1,4})(?=-|$)""")

    /** The size Google was asked for in the URL's `=…` suffix, when it says. */
    private fun size(url: String): Pair<Int?, Int?> {
        val suffix = suffix(url) ?: return null to null
        val s = SIZE_S.find(suffix)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
        val w = SIZE_W.find(suffix)?.groupValues?.get(1)?.toIntOrNull() ?: s
        val h = SIZE_H.find(suffix)?.groupValues?.get(1)?.toIntOrNull() ?: s
        return w to h
    }

    private fun suffix(url: String): String? {
        val path = url.substringBefore('?')
        val at = path.lastIndexOf('=')
        if (at < 0 || at < path.lastIndexOf('/')) return null
        return path.substring(at + 1).trimStart('-')
    }

    /**
     * [url] asked at [width] px wide, keeping its shape: Google serves its thumbnails at any size
     * its `=-wW-hH…` suffix names. An attachment without a suffix gets a 16:9 one.
     */
    fun sized(url: String, width: Int = CARD_WIDTH): String {
        val base = url.substringBefore('?')
        val query = url.substringAfter('?', "")
        val at = base.lastIndexOf('=')
        val hasSuffix = at >= 0 && at > base.lastIndexOf('/')
        val out = if (!hasSuffix) {
            if (base.contains("/api/attachments/")) "$base=-w$width-h${width * 9 / 16}-p-df-rw" else base
        } else {
            val (w, h) = size(url)
            if (w == null || h == null || w <= 0 || w >= width) {
                base
            } else {
                val newH = (h.toLong() * width / w).toInt()
                val head = base.substring(0, at + 1)
                val tail = base.substring(at + 1)
                val sTail = tail.replace(Regex("""(^|-)s\d{1,4}(?=-|$)"""), "$1s0")
                head + sTail
                    .replace(Regex("""(^|-)w\d{1,4}(?=-|$)"""), "$1w$width")
                    .replace(Regex("""(^|-)h\d{1,4}(?=-|$)"""), "$1h$newH")
                    .let { if (SIZE_W.containsMatchIn(it)) it else "$it-w$width-h$newH" }
            }
        }
        return if (query.isEmpty()) out else "$out?$query"
    }

    /** The story's headline: the text of a link to its id that has any. */
    private fun headline(block: String, id: String): String? {
        for (a in ANCHOR.findAll(block)) {
            if (!a.groupValues[1].contains(id)) continue
            val text = unescape(TAG.replace(a.groupValues[2], " ")).replace(Regex("\\s+"), " ").trim()
            if (text.isNotEmpty()) return text
        }
        return null
    }

    private val LAST_URL = Regex(""""(https?:[^"]+)"""")
    private val UNICODE = Regex("""\\u([0-9a-fA-F]{4})""")

    /** The publisher's URL Google packs into a story link's `jslog` (base64 of a small JSON list, the URL last), or null. */
    fun packedArticle(packed: String): String? {
        val bytes = runCatching { Base64.getDecoder().decode(packed) }.getOrNull()
            ?: runCatching { Base64.getUrlDecoder().decode(packed.trimEnd('=')) }.getOrNull()
            ?: return null
        val text = String(bytes, Charsets.UTF_8)
        val raw = LAST_URL.findAll(text).lastOrNull()?.groupValues?.get(1) ?: return null
        val url = UNICODE.replace(raw.replace("\\/", "/")) { it.groupValues[1].toInt(16).toChar().toString() }
        if (url.any(Char::isWhitespace) || GoogleNewsLinks.isGoogleNews(url)) return null
        return url.takeIf { runCatching { URI(it).host }.getOrNull() != null }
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
}
