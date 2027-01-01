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
 * Enhanced Feed: one story shows once. Pure Kotlin, unit tested (StoryDedupeTest).
 *
 * The same article can reach the feed twice: from a publisher feed and from a Google News topic
 * (whose copy then borrows the publisher's picture and link, [GoogleNewsLinks.borrow]), or from
 * two feeds of one outlet. The clusterer usually puts them on one card, but not always (its size
 * cap, a headline rewritten with a different suffix). After ranking, a story whose article URL
 * ([articleKey], the resolved publisher URL for Google News) or normalised headline
 * ([GoogleNewsLinks.headlineKey]) is already on an earlier card is dropped from the later card,
 * and a card left with no stories goes.
 */
object StoryDedupe {

    /** A URL reduced for comparing: host without "www."/"m.", path without a trailing slash, no query or fragment. */
    fun articleKey(url: String?): String? {
        if (url.isNullOrBlank() || GoogleNewsLinks.isGoogleNews(url)) return null
        val u = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val host = u.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")?.removePrefix("amp.") ?: return null
        val path = (u.rawPath ?: "").trimEnd('/').removeSuffix("/amp").removeSuffix(".amp")
        if (path.isEmpty()) return null
        return host + path
    }

    /** The keys a story is known by: its article URL and its headline (Google's " - Outlet" removed). */
    fun keys(item: FeedItem, article: (FeedItem) -> String?): List<String> = buildList {
        articleKey(article(item) ?: item.link)?.let { add("u:$it") }
        GoogleNewsLinks.headlineKey(item.title, item.publisher)?.let { add("h:$it") }
    }

    /**
     * [cards] in order with repeats removed: a story whose article or headline an earlier card had
     * is dropped, and within a card a second copy of one article (same URL, or same headline from
     * the same outlet); a card's lead is replaced by its next story when the lead goes, and a card
     * with none left is removed. The Top stories card is checked last, so it never takes a story
     * from an ordinary card, and stays only while it has [topStoriesMin] headlines. [article] is
     * the publisher URL behind a story when known (Google News), else null.
     */
    fun cards(cards: List<FeedCluster>, topStoriesMin: Int, article: (FeedItem) -> String? = { null }): List<FeedCluster> {
        val seen = HashSet<String>()
        fun pass(card: FeedCluster): FeedCluster? {
            val local = HashSet<String>()
            val cardKeys = ArrayList<String>()
            val kept = card.items.filter { item ->
                val k = keys(item, article)
                val mine = k.map { if (it.startsWith("h:")) it + "|" + item.publisher.lowercase().filter(Char::isLetterOrDigit) else it }
                val repeat = k.any { it in seen } || mine.any { it in local }
                if (!repeat) {
                    local += mine
                    cardKeys += k
                }
                !repeat
            }
            seen += cardKeys
            if (kept.isEmpty()) return null
            if (card.topStories && kept.size < topStoriesMin) return null
            return if (kept.size == card.items.size) card else card.copy(lead = kept.first(), others = kept.drop(1))
        }
        val ordinary = cards.mapIndexedNotNull { i, c -> if (c.topStories) null else i to pass(c) }.toMap()
        val top = cards.mapIndexedNotNull { i, c -> if (c.topStories) i to pass(c) else null }.toMap()
        return cards.indices.mapNotNull { ordinary[it] ?: top[it] }
    }
}
