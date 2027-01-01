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

/**
 * Enhanced Feed: finding an outlet's RSS or Atom feed from its homepage, for "From your reading"
 * ([ReadingAdds]). Feed autodiscovery first (`<link rel="alternate" type="application/rss+xml">`
 * or `atom+xml` in the page's HTML), a section feed that matches the topic you read the outlet for
 * ahead of the rest; then the usual paths ([COMMON_PATHS]). [ReadingAddsRunner] fetches the page
 * and tries [candidates] in order until one parses as a feed with stories. Pure Kotlin, unit
 * tested (FeedDiscoveryTest).
 */
object FeedDiscovery {
    /** The paths tried when the page names no feed. */
    val COMMON_PATHS = listOf("/feed", "/rss", "/rss.xml", "/feed.xml", "/atom.xml", "/index.xml", "/feeds/all.atom.xml", "/feed/")

    /** At most this many feeds are tried for one outlet. */
    const val MAX_TRIES = 6

    data class Link(val url: String, val title: String?)

    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))")
    private val FEED_TYPES = setOf("application/rss+xml", "application/atom+xml")

    /** The outlet's homepage: https, its host, path "/"; null when [site] isn't a web address. */
    fun homepage(site: String?): String? = runCatching {
        val raw = site?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val u = URI(if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw")
        val host = u.host?.lowercase() ?: return null
        "https://$host/"
    }.getOrNull()

    /** The feeds a page advertises, in page order, comment feeds left out. */
    fun alternates(html: String, base: String): List<Link> {
        val head = html.substringBefore("</head>", html).take(200_000)
        return LINK.findAll(head).mapNotNull { m ->
            val attrs = ATTR.findAll(m.value).associate { a ->
                a.groupValues[1].lowercase() to (a.groups[3]?.value ?: a.groups[4]?.value ?: a.groupValues[5])
            }
            val rel = attrs["rel"]?.lowercase()?.split(' ').orEmpty()
            val type = attrs["type"]?.lowercase()?.trim().orEmpty()
            val href = attrs["href"]?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if ("alternate" !in rel || type !in FEED_TYPES) return@mapNotNull null
            val url = resolve(base, unescape(href)) ?: return@mapNotNull null
            val title = attrs["title"]?.let(::unescape)
            if (isComments(url, title)) null else Link(url, title)
        }.distinctBy { it.url }.toList()
    }

    /**
     * The feeds to try, best first: advertised ones (one whose title or address has a word of
     * [topic] first), then [COMMON_PATHS] on the homepage; at most [MAX_TRIES].
     */
    fun candidates(html: String?, homepage: String, topic: String?): List<String> {
        val links = html?.let { alternates(it, homepage) }.orEmpty()
        val words = topic?.lowercase()?.split(Regex("[^\\p{L}\\p{N}]+"))?.filter { it.length > 3 }.orEmpty()
        val matching = if (words.isEmpty()) emptyList() else links.filter { l ->
            val text = (l.title.orEmpty() + " " + l.url).lowercase()
            words.any { it in text }
        }
        val paths = COMMON_PATHS.mapNotNull { resolve(homepage, it) }
        return (matching.map { it.url } + links.map { it.url } + paths).distinct().take(MAX_TRIES)
    }

    private fun isComments(url: String, title: String?): Boolean =
        url.contains("/comments/", ignoreCase = true) || title?.contains("comments", ignoreCase = true) == true

    private fun resolve(base: String, href: String): String? = runCatching {
        val u = URI(base).resolve(href.replace(" ", "%20"))
        if (u.scheme != "http" && u.scheme != "https") null else u.toString()
    }.getOrNull()

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
}
