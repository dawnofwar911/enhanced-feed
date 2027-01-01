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
     * The picture of the entry that is [article] (same link) or, failing that, has [title]'s
     * headline (Google News's " - [publisher]" ending ignored); null when no entry matches or the
     * match has no picture.
     */
    fun match(entries: List<FeedParser.Entry>, article: String, title: String?, publisher: String? = null): String? {
        val link = normalize(article)
        if (link != null) entries.firstOrNull { normalize(it.link) == link && it.imageUrl != null }?.let { return it.imageUrl }
        val key = title?.let { GoogleNewsLinks.headlineKey(it, publisher) } ?: return null
        return entries.firstOrNull { it.imageUrl != null && GoogleNewsLinks.headlineKey(it.title) == key }?.imageUrl
    }
}
