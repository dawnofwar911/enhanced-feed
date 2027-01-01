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
 * Enhanced Feed: a picture for a story whose publisher's page refuses the app (HTTP 403 from a
 * bot wall, say), taken from that publisher's own RSS feed instead, which carries a picture per
 * story. Matched by the article's link, else by headline ([GoogleNewsLinks.headlineKey]).
 *
 * Only publishers whose feeds are known to answer when their pages don't are listed ([FEEDS]);
 * anyone else just keeps the usual retry with backoff. [FeedImages] fetches the feeds (at most
 * once per [FEED_TTL_MS] each) and asks [match]. Pure Kotlin, unit tested (PublisherFeedsTest).
 */
object PublisherFeeds {

    /** How long a fetched publisher feed is reused. */
    const val FEED_TTL_MS = 20 * 60_000L

    /**
     * Publisher site (host without "www.") to its RSS feeds, most general first. Sky News's
     * article pages answer 403 to the app (nightly 193) while feeds.skynews.com answers, with a
     * 1920×1080 picture per story.
     */
    private val FEEDS: Map<String, List<String>> = mapOf(
        "news.sky.com" to listOf("home", "uk", "world", "politics", "business", "us", "technology", "entertainment", "strange")
            .map { "https://feeds.skynews.com/feeds/rss/$it.xml" },
    )

    /** The feeds to try for an article on [host], or empty when none is known. */
    fun feedsFor(host: String?): List<String> = host?.lowercase()?.removePrefix("www.")?.let { FEEDS[it] }.orEmpty()

    /** A link reduced to host and path (no scheme, "www.", query, fragment or trailing slash), for comparing. */
    fun normalize(url: String?): String? = runCatching {
        val u = URI(url?.trim() ?: return null)
        val host = u.host?.lowercase()?.removePrefix("www.") ?: return null
        host + (u.path ?: "").trimEnd('/')
    }.getOrNull()

    /**
     * The picture of the entry that is [article] or, failing that, the same story told another way:
     * 1. the same link ([normalize]);
     * 2. the same site and the same story number at the end of the path (Sky's "…-13629038"), so a
     *    renamed slug still matches;
     * 3. the same headline ([GoogleNewsLinks.headlineKey], Google News's " - [publisher]" ending
     *    ignored);
     * 4. a headline that shares nearly all its words ([similarTitles]): Google News and the
     *    publisher's feed often word the same story a little differently ("Donald Trump reignites…"
     *    against "Trump reignites…"), which is why nightly 195 matched none after a refusal.
     * Null when no entry matches or the match has no picture.
     */
    fun match(entries: List<FeedParser.Entry>, article: String, title: String?, publisher: String? = null): String? {
        val withPicture = entries.filter { it.imageUrl != null }
        if (withPicture.isEmpty()) return null
        val link = normalize(article)
        if (link != null) withPicture.firstOrNull { normalize(it.link) == link }?.let { return it.imageUrl }
        val number = storyNumber(article)
        if (number != null) {
            val host = link?.substringBefore('/')
            withPicture.firstOrNull { normalize(it.link)?.substringBefore('/') == host && storyNumber(it.link) == number }?.let { return it.imageUrl }
        }
        val key = title?.let { GoogleNewsLinks.headlineKey(it, publisher) } ?: return null
        withPicture.firstOrNull { GoogleNewsLinks.headlineKey(it.title) == key }?.let { return it.imageUrl }
        val clean = stripOutlet(title, publisher)
        return withPicture.maxByOrNull { similarity(clean, it.title) }
            ?.takeIf { similarTitles(clean, it.title) }?.imageUrl
    }

    private val NUMBER = Regex("""[-_/](\d{6,})$""")

    /** The story number at the end of an article's path ("…-13629038"), or null. */
    fun storyNumber(url: String?): String? {
        val path = runCatching { URI(url?.trim() ?: return null).path }.getOrNull()?.trimEnd('/') ?: return null
        return NUMBER.find(path)?.groupValues?.get(1)
    }

    private fun stripOutlet(title: String, publisher: String?): String {
        var t = title.trim()
        if (!publisher.isNullOrBlank()) {
            for (sep in listOf(" - ", " – ", " — ", " | ")) {
                if (t.endsWith(sep + publisher, ignoreCase = true)) t = t.dropLast(sep.length + publisher.length).trim()
            }
        }
        return t
    }

    private fun words(title: String): Set<String> =
        title.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()

    /** Shared words over all words of the two headlines (0 to 1). */
    fun similarity(a: String, b: String): Double {
        val x = words(a)
        val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return (x intersect y).size.toDouble() / (x union y).size
    }

    /** Whether two headlines are the same story reworded a little: at least five words each and 75% shared. */
    fun similarTitles(a: String, b: String): Boolean =
        words(a).size >= 5 && words(b).size >= 5 && similarity(a, b) >= 0.75
}
