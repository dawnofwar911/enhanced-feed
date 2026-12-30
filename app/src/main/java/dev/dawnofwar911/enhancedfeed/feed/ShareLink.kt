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

import java.net.URI

/**
 * Share to Feed (another app's share sheet › Enhanced Feed): finding the link in what was shared, a
 * title for it, and a site's RSS/Atom feed from its page. Pure Kotlin, unit tested on the JVM
 * (ShareLinkTest).
 */
object ShareLink {
    private val URL = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val TRAILING = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '\'', '"', '»', '…')
    private val LINK_TAG = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("""([a-zA-Z:-]+)\s*=\s*("([^"]*)"|'([^']*)'|([^\s>]+))""")
    private val FEED_TYPES = setOf("application/rss+xml", "application/atom+xml", "application/feed+json", "application/xml", "text/xml")

    /** The first http(s) link in shared text, without trailing punctuation; null when there is none. */
    fun extractUrl(text: String?): String? {
        val m = URL.find(text ?: return null) ?: return null
        var url = m.value
        // A closing bracket that opens inside the link (Wikipedia's "(film)") stays.
        while (url.isNotEmpty() && url.last() in TRAILING) {
            if (url.last() == ')' && url.count { it == '(' } >= url.count { it == ')' }) break
            url = url.dropLast(1)
        }
        return url.takeIf { runCatching { URI(it).host }.getOrNull()?.isNotBlank() == true }
    }

    /**
     * A title for a shared link: the share's subject, else the text around the link (apps often share
     * "Headline https://…"), else the site's host.
     */
    fun title(subject: String?, text: String?, url: String): String {
        subject?.trim()?.takeIf { it.isNotEmpty() && it != url && extractUrl(it) != it }?.let { return it.take(MAX_TITLE) }
        val rest = text?.replace(url, " ")?.replace(Regex("""\s+"""), " ")?.trim(' ', '-', '–', '—', '|', ':')?.trim()
        if (!rest.isNullOrEmpty() && extractUrl(rest) == null) return rest.take(MAX_TITLE)
        return host(url) ?: url
    }

    /** "www.example.com" → "example.com". */
    fun host(url: String): String? = runCatching { URI(url).host }.getOrNull()?.removePrefix("www.")?.takeIf { it.isNotBlank() }

    /** Whether a response body is an RSS or Atom document rather than a web page. */
    fun looksLikeFeed(body: String): Boolean {
        val head = body.trimStart('\uFEFF', ' ', '\n', '\r', '\t').take(2_000).lowercase()
        if (head.startsWith("<!doctype html") || head.startsWith("<html")) return false
        return "<rss" in head || "<feed" in head || "<rdf:rdf" in head
    }

    /**
     * The feeds a web page announces (`<link rel="alternate" type="application/rss+xml" href=…>`), as
     * absolute URLs in page order, RSS/Atom first.
     */
    fun discoverFeeds(html: String, pageUrl: String): List<String> {
        val base = runCatching { URI(pageUrl) }.getOrNull() ?: return emptyList()
        val found = ArrayList<Pair<Int, String>>()
        for (tag in LINK_TAG.findAll(html.take(MAX_HTML))) {
            val attrs = ATTR.findAll(tag.value).associate { m ->
                m.groupValues[1].lowercase() to (m.groups[3]?.value ?: m.groups[4]?.value ?: m.groups[5]?.value ?: "")
            }
            val rel = attrs["rel"]?.lowercase()?.split(Regex("""\s+""")).orEmpty()
            val type = attrs["type"]?.lowercase()?.trim() ?: continue
            if ("alternate" !in rel || type !in FEED_TYPES) continue
            val href = attrs["href"]?.trim()?.replace("&amp;", "&")?.takeIf { it.isNotEmpty() } ?: continue
            val abs = runCatching { base.resolve(href).toString() }.getOrNull() ?: continue
            if (!abs.startsWith("http://") && !abs.startsWith("https://")) continue
            val rank = when (type) {
                "application/rss+xml", "application/atom+xml" -> 0
                else -> 1
            }
            found += rank to abs
        }
        return found.sortedBy { it.first }.map { it.second }.distinct()
    }

    private const val MAX_TITLE = 300
    private const val MAX_HTML = 512 * 1024
}
