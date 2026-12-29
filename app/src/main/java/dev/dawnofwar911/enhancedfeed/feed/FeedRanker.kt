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

import dev.dawnofwar911.enhancedfeed.learning.Exploration
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import dev.dawnofwar911.enhancedfeed.learning.StoryScorer
import dev.dawnofwar911.enhancedfeed.learning.WeightsScorer
import kotlin.math.exp
import kotlin.math.ln

/**
 * Fold Launcher: orders stories for the feed, all on the device.
 *
 * score = recency × what the learning says about the story ([StoryScorer]: feed learning v2's
 * interest model, docs/LEARNING.md, or v1's topic × source × publisher weights), where recency
 * halves every [HALF_LIFE_HOURS] hours. Stories about the same event are grouped ([StoryClusterer]) into one
 * card: its lead is the story with a picture, then the source you prefer, then the newest; the card
 * scores as its best story, a little more when several outlets cover it. Then:
 * - one card per event (a cluster kept apart only by the size cap is folded into the first card),
 * - no single entity ("Cuba") on more than [ENTITY_CAP] cards in the first [SATURATION_WINDOW],
 *   unless it is the feed topic you follow,
 * - no more than two cards in a row share a topic,
 * - with the interest model, about one card in eight explores outside your interests ([Exploration]).
 */
object FeedRanker {
    const val HALF_LIFE_HOURS = 14.0
    private const val MAX_AGE_MS = 4L * 24 * 60 * 60_000L
    private const val MAX_ITEMS = 150
    const val SATURATION_WINDOW = 15
    const val ENTITY_CAP = 2

    /** Clustering only depends on the stories, not on weights: kept for the last set of stories. */
    private class Memo(val key: List<String>, val result: StoryClusterer.Result, val phrasesById: Map<String, List<Set<String>>>)

    @Volatile private var memo: Memo? = null

    private class Card(
        val members: MutableList<Pair<FeedItem, Double>>,
        val score: Double,
        val entities: Set<String>,
        val index: Int,
        /** The lead's topic, lowercase, for exploration. */
        val topic: String = "",
        /** Recency × picture × coverage, without the learning: how good a story it is on its own. */
        val quality: Double = 0.0,
        /** Outside your interests, recent, with a picture: may fill an exploration slot. */
        val explorable: Boolean = false,
    ) {
        /** The topic it explores, once placed in an exploration slot. */
        var exploring: String? = null
    }

    /** v1's weights map (key to multiplier, 0 = muted): ranked exactly as v1, with no exploration. */
    fun rank(
        items: List<FeedItem>,
        weights: Map<String, Double>,
        hidden: Set<String>,
        now: Long = System.currentTimeMillis(),
    ): List<FeedCluster> = rank(items, WeightsScorer(weights), hidden, now)

    fun rank(
        items: List<FeedItem>,
        scorer: StoryScorer,
        hidden: Set<String>,
        now: Long = System.currentTimeMillis(),
    ): List<FeedCluster> {
        fun w(key: String) = scorer.keyMultiplier(key)

        val fresh = items.asSequence()
            .filter { now - it.publishedAt < MAX_AGE_MS }
            .distinctBy { it.id }
            .toList()
        if (fresh.isEmpty()) return emptyList()

        val result = clusters(fresh)
        val keys = fresh.mapIndexed { i, item -> storyKeys(item, result.phrases.getOrNull(i).orEmpty()) }
        val indexOf = HashMap<String, Int>(fresh.size * 2)
        fresh.forEachIndexed { i, item -> indexOf[item.id] = i }

        fun base(item: FeedItem): Double {
            val ageHours = ((now - item.publishedAt).coerceAtLeast(0L)) / 3_600_000.0
            val recency = exp(-ln(2.0) * ageHours / HALF_LIFE_HOURS)
            val pictureBonus = if (item.imageUrl != null || item.fromGoogleNews) 1.0 else 0.85
            return recency * pictureBonus
        }

        fun score(item: FeedItem): Double = scorer.score(base(item), keys[indexOf.getValue(item.id)])

        // Lead: a picture (a Google News story usually gets one looked up) > preferred source > newest.
        val leadOrder = compareByDescending<Pair<FeedItem, Double>> { (item, _) -> if (item.imageUrl != null) 2 else if (item.fromGoogleNews) 1 else 0 }
            .thenByDescending { (item, _) -> w(InterestKeys.source(item.sourceId)) * w(InterestKeys.publisher(item.publisher)) }
            .thenByDescending { (item, _) -> item.publishedAt }

        val cards = ArrayList<Card?>(result.clusters.size)
        result.clusters.forEachIndexed { c, indices ->
            val all = indices.map { fresh[it] }
            val hiddenCount = all.count { it.id in hidden }
            // Hiding a card hides all its stories; a newer story joining that event stays hidden
            // with it. One story hidden on its own just leaves the card.
            if (hiddenCount > 0 && hiddenCount * 2 >= all.size) {
                cards += null
                return@forEachIndexed
            }
            val members = all.filter { it.id !in hidden }.map { it to score(it) }.filter { it.second > 0.0 }
            if (members.isEmpty()) {
                cards += null
                return@forEachIndexed
            }
            val sorted = members.sortedWith(leadOrder).toMutableList()
            val lead = sorted.removeAt(0)
            sorted.sortByDescending { it.second }
            val outlets = members.map { it.first.publisher.lowercase() }.distinct().size
            val coverage = 1.0 + 0.04 * (outlets - 1).coerceIn(0, 5)
            val best = members.maxOf { it.second }
            val leadItem = lead.first
            val explorable = scorer.explores &&
                (leadItem.imageUrl != null || leadItem.fromGoogleNews) &&
                now - leadItem.publishedAt <= Exploration.MAX_AGE_MS &&
                scorer.unexplored(keys[indexOf.getValue(leadItem.id)])
            cards += Card(
                (listOf(lead) + sorted).toMutableList(),
                best * coverage,
                cardEntities(indices, leadItem, fresh, result),
                c,
                topic = leadItem.topic.trim().lowercase(),
                quality = members.maxOf { base(it.first) } * coverage,
                explorable = explorable,
            )
        }

        val siblings = HashMap<Int, MutableSet<Int>>()
        result.siblings.forEach { (a, b) ->
            siblings.getOrPut(a) { HashSet() } += b
            siblings.getOrPut(b) { HashSet() } += a
        }

        val pool = cards.filterNotNull().sortedByDescending { it.score }.toMutableList()
        val explore = scorer.explores && pool.size >= Exploration.MIN_CARDS
        return arrange(pool, siblings, cards, explore, scorer.rotation).take(MAX_ITEMS).map { card ->
            val lead = card.members.first().first
            val seen = HashSet<String>()
            seen += dupKey(lead)
            val others = card.members.drop(1).map { it.first }.filter { seen.add(dupKey(it)) }
            FeedCluster(lead, others, exploring = card.exploring?.let { lead.topic.trim() })
        }
    }

    /**
     * What the learning knows about [item]: its feed topic, source and outlet, and up to
     * [StoryKeys.MAX_ENTITIES] entity phrases (those in the headline first), minus the words of its
     * topic (a story from the Tottenham feed isn't "about Tottenham" for that reason alone).
     * [phrases] from the last clustering when null.
     */
    fun storyKeys(item: FeedItem, phrases: List<Set<String>>? = null, sourceLabel: String? = null): StoryKeys {
        val found = phrases ?: memo?.phrasesById?.get(item.id) ?: StoryClusterer.cluster(
            listOf(StoryClusterer.Input(title = item.title, snippet = item.summary, publishedAt = item.publishedAt, topic = item.topic)),
        ).phrases.firstOrNull().orEmpty()
        val topicWords = item.topic.split(' ', ',', '·').filter { it.isNotBlank() }.mapTo(HashSet()) { StoryClusterer.norm(it) }
        val title = StoryClusterer.stripOutlet(item.title)
        val entities = found.asSequence()
            .map { p -> p - topicWords }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { p ->
                val inTitle = StoryClusterer.phraseLabel(p, title)
                val label = inTitle ?: item.summary?.let { StoryClusterer.phraseLabel(p, it) }
                    ?: p.joinToString(" ") { t -> t.replaceFirstChar { it.titlecase() } }
                Triple(p, label, inTitle != null)
            }
            .sortedByDescending { it.third }
            .take(StoryKeys.MAX_ENTITIES)
            .map { (p, label, _) -> StoryKeys.Entity(p, label) }
            .toList()
        return StoryKeys(item.topic, item.sourceId, item.publisher, entities, sourceLabel)
    }

    /** The same headline from the same outlet through two feeds counts once. */
    private fun dupKey(item: FeedItem) = item.publisher.lowercase() + "|" + StoryClusterer.tokens(item.title).sorted().joinToString(" ")

    private fun clusters(items: List<FeedItem>): StoryClusterer.Result {
        val key = items.map { it.id }
        memo?.let { if (it.key == key) return it.result }
        val result = StoryClusterer.cluster(
            items.map { StoryClusterer.Input(title = it.title, snippet = it.summary, publishedAt = it.publishedAt, topic = it.topic) },
        )
        val phrasesById = HashMap<String, List<Set<String>>>(items.size * 2)
        items.forEachIndexed { i, item -> phrasesById[item.id] = result.phrases.getOrNull(i).orEmpty() }
        memo = Memo(key, result, phrasesById)
        return result
    }

    /**
     * What a card is about, for saturation: the lead's entities that most of the card shares,
     * minus the words of the topics its stories came from (a topic you follow is never capped).
     */
    private fun cardEntities(indices: List<Int>, lead: FeedItem, items: List<FeedItem>, result: StoryClusterer.Result): Set<String> {
        val leadIndex = indices.firstOrNull { items[it].id == lead.id } ?: indices.first()
        val leadEntities = result.entities[leadIndex]
        val topicWords = indices.flatMap { i -> items[i].topic.split(' ', ',', '·').filter { it.isNotBlank() }.map(StoryClusterer::norm) }.toSet()
        val need = (indices.size + 1) / 2
        return leadEntities.filterTo(HashSet()) { e ->
            e !in topicWords && (indices.size == 1 || indices.count { e in result.entities[it] } >= need)
        }
    }

    /**
     * Greedy, best first: skip a card whose entity already has [ENTITY_CAP] cards in the first
     * [SATURATION_WINDOW], and a card whose topic the previous two cards share, when another card fits.
     * A card placed takes in the clusters it was kept apart from only by the size cap. With
     * [explore], every [Exploration.EVERY]th place goes to the best explorable card of the next topic
     * in today's rotation that fits those same rules, when there is one.
     */
    private fun arrange(
        pool: MutableList<Card>,
        siblings: Map<Int, Set<Int>>,
        byIndex: List<Card?>,
        explore: Boolean = false,
        rotation: Int = 0,
    ): List<Card> {
        val out = ArrayList<Card>(pool.size)
        val entityCount = HashMap<String, Int>()
        val folded = HashSet<Int>()
        val explored = HashSet<String>()
        while (pool.isNotEmpty()) {
            val lastTwo = out.takeLast(2).map { it.members.first().first.topic.lowercase() }
            val blockedTopic = if (lastTwo.size == 2 && lastTwo[0] == lastTwo[1]) lastTwo[0] else null
            val saturating = out.size < SATURATION_WINDOW
            fun topicOk(c: Card) = blockedTopic == null || c.members.first().first.topic.lowercase() != blockedTopic
            fun entityOk(c: Card) = !saturating || c.entities.none { (entityCount[it] ?: 0) >= ENTITY_CAP }
            var index = -1
            if (explore && Exploration.isSlot(out.size)) {
                val candidates = pool.filter { it.explorable && topicOk(it) && entityOk(it) }.sortedByDescending { it.quality }
                Exploration.pick(candidates, { it.topic }, explored, rotation)?.let { pick ->
                    index = pool.indexOf(pick)
                    pick.exploring = pick.topic
                    explored += pick.topic
                }
            }
            if (index < 0) index = pool.indexOfFirst { topicOk(it) && entityOk(it) }
            if (index < 0) index = pool.indexOfFirst { entityOk(it) }
            if (index < 0) index = pool.indexOfFirst { topicOk(it) }
            if (index < 0) index = 0
            val card = pool.removeAt(index)
            out += card
            if (saturating) card.entities.forEach { entityCount[it] = (entityCount[it] ?: 0) + 1 }
            // One card per event.
            siblings[card.index]?.forEach { s ->
                if (s in folded) return@forEach
                val sibling = byIndex.getOrNull(s) ?: return@forEach
                if (pool.remove(sibling)) {
                    folded += s
                    card.members += sibling.members.sortedByDescending { it.second }
                }
            }
        }
        return out
    }
}
