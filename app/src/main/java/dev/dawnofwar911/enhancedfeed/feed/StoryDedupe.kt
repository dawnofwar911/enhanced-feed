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

import dev.dawnofwar911.enhancedfeed.learning.RelatedTopics
import java.net.URI

/**
 * Enhanced Feed: one story shows once. Pure Kotlin, unit tested (StoryDedupeTest).
 *
 * The same article can reach the feed twice: from a publisher feed and from a Google News topic
 * (whose copy then borrows the publisher's picture and link, [GoogleNewsLinks.borrow]), from two
 * feeds of one outlet, from the Top stories headlines and a section, or from a related-topic search.
 * The clusterer usually puts them on one card, but not always (its size cap, a headline rewritten
 * with a different suffix). After ranking, a story already on an earlier card is dropped from the
 * later card, and a card left with no stories goes. Stories match by ([Reason]):
 * - their article URL ([articleKey], the resolved publisher URL for Google News),
 * - their Google News article id (the same Google story in the headlines and a section feed),
 * - their normalised headline ([GoogleNewsLinks.headlineKey]),
 * - a near-identical headline: [SIMILAR] or more of their significant words shared
 *   ([StoryClusterer.tokens], both at least [SIMILAR_MIN_TOKENS] words).
 *
 * Cards are checked in three passes, so your own sources always keep their story: ordinary cards
 * first, then cards made only of candidates (Top stories or related/interest searches), then the
 * Top stories card, which never takes a story from a feed card and stays only while it has
 * [dedupe]'s topStoriesMin headlines. Stories shown in the Top stories card earlier in this session
 * ([dedupe]'s shownInCard) never come back as a feed card ([Reason.SHOWN_EARLIER]); a card about
 * that event keeps whatever else joined it.
 */
object StoryDedupe {

    /** Near-identical headlines: at least this share of their words in common (Jaccard). */
    const val SIMILAR = 0.8

    /** Headlines shorter than this (significant words) are never compared for similarity. */
    const val SIMILAR_MIN_TOKENS = 4

    /** Why a story was dropped, for the diagnostics. */
    enum class Reason(val label: String) {
        SAME_ARTICLE("same article link"),
        SAME_GOOGLE_STORY("same Google News story"),
        SAME_HEADLINE("same headline"),
        SIMILAR_HEADLINE("near-identical headline"),
        IN_FEED("Top stories card headline already a feed card"),
        SHOWN_EARLIER("shown in the Top stories card earlier"),
    }

    /** [cards] without repeats, and how many stories went for each [Reason]. */
    data class Result(val cards: List<FeedCluster>, val dropped: Map<Reason, Int>)

    /** A URL reduced for comparing: host without "www."/"m.", path without a trailing slash, no query or fragment. */
    fun articleKey(url: String?): String? {
        if (url.isNullOrBlank() || GoogleNewsLinks.isGoogleNews(url)) return null
        val u = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val host = u.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")?.removePrefix("amp.") ?: return null
        val path = (u.rawPath ?: "").trimEnd('/').removeSuffix("/amp").removeSuffix(".amp")
        if (path.isEmpty()) return null
        return host + path
    }

    /**
     * The keys a story is known by: its article URL ("u:"), its Google News article id ("g:") and
     * its headline ("h:", Google's " - Outlet" removed).
     */
    fun keys(item: FeedItem, article: (FeedItem) -> String? = { null }): List<String> = buildList {
        articleKey(article(item) ?: item.link)?.let { add("u:$it") }
        GoogleNewsLinks.articleId(item.link)?.let { add("g:$it") }
        GoogleNewsLinks.headlineKey(item.title, item.publisher)?.let { add("h:$it") }
    }

    private val NUMBER = Regex("\\d+")

    /**
     * A headline's words for [similar]: its significant words ([StoryClusterer.tokens]) plus every
     * number in it ("#1", "Day 2"), so two headlines that differ only by a number or score stay apart.
     */
    fun headlineTokens(title: String): Set<String> =
        StoryClusterer.tokens(title) + NUMBER.findAll(StoryClusterer.stripOutlet(title)).map { "#" + it.value }

    /** Whether two headlines' significant words ([StoryClusterer.tokens]) are near-identical. */
    fun similar(a: Set<String>, b: Set<String>): Boolean {
        if (a.size < SIMILAR_MIN_TOKENS || b.size < SIMILAR_MIN_TOKENS) return false
        val shared = a.count { it in b }
        return shared >= SIMILAR * (a.size + b.size - shared)
    }

    /** Made only of candidates (Top stories, related or interest searches): checked after your own cards. */
    fun isCandidate(card: FeedCluster): Boolean =
        !card.topStories && card.items.all { TopStories.isPool(it.sourceId) || RelatedTopics.isHunt(it.sourceId) }

    /** Backwards-compatible form of [dedupe]: just the cards. */
    fun cards(cards: List<FeedCluster>, topStoriesMin: Int, article: (FeedItem) -> String? = { null }): List<FeedCluster> =
        dedupe(cards, topStoriesMin, article = article).cards

    /**
     * [cards] in order with repeats removed: a story an earlier pass or an earlier card had is
     * dropped, and within a card a second copy of one article (same URL, or same headline from the
     * same outlet); a card's lead is replaced by its next story when the lead goes, and a card with
     * none left is removed. The Top stories card takes a spare headline ([FeedCluster.spares]) for
     * each one it loses, keeps as many as it had, and goes below [topStoriesMin]. [article] is the publisher URL behind a story when known (Google
     * News), else null. [shownInCard]: keys ([keys]) of stories shown in the Top stories card
     * earlier this session, which no feed card may repeat.
     */
    fun dedupe(
        cards: List<FeedCluster>,
        topStoriesMin: Int,
        article: (FeedItem) -> String? = { null },
        shownInCard: Set<String> = emptySet(),
    ): Result {
        val seen = HashSet<String>()
        val seenTokens = ArrayList<Set<String>>()
        // Inverted index: word → the headlines in seenTokens that have it.
        val byToken = HashMap<String, MutableList<Int>>()
        val dropped = java.util.EnumMap<Reason, Int>(Reason::class.java)
        fun count(r: Reason) { dropped[r] = (dropped[r] ?: 0) + 1 }

        fun similarSeen(tokens: Set<String>): Boolean {
            if (tokens.size < SIMILAR_MIN_TOKENS) return false
            val shared = HashMap<Int, Int>()
            tokens.forEach { t -> byToken[t]?.forEach { i -> shared[i] = (shared[i] ?: 0) + 1 } }
            return shared.any { (i, n) ->
                val other = seenTokens[i]
                other.size >= SIMILAR_MIN_TOKENS && n >= SIMILAR * (tokens.size + other.size - n)
            }
        }

        fun reasonOf(k: List<String>): Reason? = when {
            k.any { it.startsWith("u:") && it in seen } -> Reason.SAME_ARTICLE
            k.any { it.startsWith("g:") && it in seen } -> Reason.SAME_GOOGLE_STORY
            k.any { it.startsWith("h:") && it in seen } -> Reason.SAME_HEADLINE
            else -> null
        }

        fun pass(card: FeedCluster): FeedCluster? {
            val local = HashSet<String>()
            val cardKeys = ArrayList<String>()
            val cardTokens = ArrayList<Set<String>>()
            val candidates = if (card.topStories) card.items + card.spares else card.items
            val own = card.items.mapTo(HashSet()) { it.id }
            var kept = candidates.filter { item ->
                val k = keys(item, article)
                val tokens = headlineTokens(item.title)
                val mine = k.map { if (it.startsWith("h:")) it + "|" + item.publisher.lowercase().filter(Char::isLetterOrDigit) else it }
                val reason = when {
                    !card.topStories && k.any { it in shownInCard } -> Reason.SHOWN_EARLIER
                    else -> reasonOf(k) ?: if (similarSeen(tokens)) Reason.SIMILAR_HEADLINE else null
                }
                val repeat = reason != null || mine.any { it in local }
                if (reason != null && item.id in own) {
                    count(if (card.topStories) Reason.IN_FEED else reason)
                }
                if (!repeat) {
                    local += mine
                    cardKeys += k
                    cardTokens += tokens
                }
                !repeat
            }
            if (card.topStories) kept = kept.take(card.items.size)
            seen += cardKeys
            cardTokens.forEach { t ->
                val i = seenTokens.size
                seenTokens += t
                t.forEach { w -> byToken.getOrPut(w) { ArrayList() } += i }
            }
            if (kept.isEmpty()) return null
            if (card.topStories && kept.size < topStoriesMin) return null
            if (card.topStories) {
                return if (kept == card.items && card.spares.isEmpty()) card else card.copy(lead = kept.first(), others = kept.drop(1), spares = emptyList())
            }
            return if (kept.size == card.items.size) card else card.copy(lead = kept.first(), others = kept.drop(1))
        }

        val out = arrayOfNulls<FeedCluster>(cards.size)
        val order = cards.indices.filter { !cards[it].topStories && !isCandidate(cards[it]) } +
            cards.indices.filter { isCandidate(cards[it]) } +
            cards.indices.filter { cards[it].topStories }
        for (i in order) out[i] = pass(cards[i])
        return Result(out.filterNotNull(), dropped)
    }
}
