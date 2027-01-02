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
import dev.dawnofwar911.enhancedfeed.learning.RelatedTopics
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import dev.dawnofwar911.enhancedfeed.learning.StoryScorer
import dev.dawnofwar911.enhancedfeed.learning.WeightsScorer
import kotlin.math.exp
import kotlin.math.ln

/**
 * Fold Launcher: orders stories for the feed, all on the device.
 *
 * score = recency × headline × what the learning says about the story ([StoryScorer]: feed learning
 * v2's interest model, docs/LEARNING.md, or v1's topic × source × publisher weights), where recency
 * halves every [HALF_LIFE_HOURS] hours and a sensational or clickbait headline counts a little less
 * ([Clickbait]). Stories about the same event are grouped ([StoryClusterer]) into one card: its lead
 * is the story with a picture, then a specialist (a publication of the card's own topic), then the
 * source you prefer, then the outlet that published first; the card scores as its best story, a
 * little more when several outlets cover it. Then:
 * - one card per event (a cluster kept apart only by the size cap is folded into the first card),
 * - no single entity ("Cuba") on more than [ENTITY_CAP] cards in the first [SATURATION_WINDOW],
 *   unless it is the feed topic you follow,
 * - no more than two cards in a row share a topic,
 * - with the interest model, about one card in five (cold) to one in six or seven (mature,
 *   [dev.dawnofwar911.enhancedfeed.learning.LearningMaturity]) explores, at varied positions
 *   ([Exploration.slots]): two in three adjacent to what you read (a related name, or a story the
 *   related-topic hunt fetched, [RelatedTopics]), one in three new for you, from the Top stories pool
 *   first ([TopStories]): cards made only of top stories show nowhere else, unless
 *   [topStoriesInFeed] (Top stories in your feed: they then rank like any other card, which is how
 *   a new install's first feed is the edition's headlines and sections; their score is multiplied
 *   by [genericWeight] unless they match what you read), and cards made only of hunted stories
 *   only ever explore,
 * - with [topStoriesInFeed], top stories are spread through the feed (never two in a row while
 *   another card fits) and at least one card in [TopStories.FEED_EVERY] is one, however well the
 *   feed knows you (the best of them by the learning, so the most relevant first),
 * - with [topStoriesCard], the biggest headlines left over ([cardHeadlines] of them, plus
 *   [TopStories.CARD_SPARE] spares that [StoryDedupe] trims) are grouped into one Top stories card
 *   at [cardPosition] ([TopStories.cardPlan]). One card per event everywhere: a story in the card
 *   never shows as a feed, exploring or related card too (its event's other parts stay out of the
 *   feed, and a headline whose event has one of your own stories goes to the feed instead).
 */
object FeedRanker {
    const val HALF_LIFE_HOURS = 14.0
    private const val MAX_AGE_MS = 4L * 24 * 60 * 60_000L
    private const val MAX_ITEMS = 150
    const val SATURATION_WINDOW = 15
    const val ENTITY_CAP = 2

    /** Clustering only depends on the stories, not on weights: kept for the last set of stories. */
    private class Memo(
        val key: List<String>,
        val result: StoryClusterer.Result,
        val phrasesById: Map<String, List<Set<String>>>,
        val items: List<FeedItem> = emptyList(),
    )

    @Volatile private var memo: Memo? = null

    /**
     * Cards the last ranking kept out because their event was already placed (a Top stories,
     * exploring or related part of an event on a feed card, or a part of a Top stories card's
     * event), for the diagnostics.
     */
    @Volatile var lastEventDedupes = 0
        private set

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
        /** Made only of Top stories ([TopStories]): an exploration candidate or a Top stories headline. */
        val poolOnly: Boolean = false,
        /** One of its stories is a Google News headline ([TopStories.HEADLINES_ID]). */
        val headline: Boolean = false,
        /** Where its first story came in the fetched list (Google orders its headlines by importance). */
        val firstIndex: Int = 0,
        /** Related to this interest of yours (recent, with a picture): may fill an adjacent exploration slot. */
        val adjacent: String? = null,
        /** Made only of stories the related-topic hunt fetched ([RelatedTopics]): only ever explores. */
        val huntOnly: Boolean = false,
    ) {
        /** The topic it explores, once placed in an exploration slot. */
        var exploring: String? = null

        /** The interest it is related to, once placed in an adjacent exploration slot. */
        var relatedTo: String? = null
    }

    /** v1's weights map (key to multiplier, 0 = muted): ranked exactly as v1, with no exploration. */
    fun rank(
        items: List<FeedItem>,
        weights: Map<String, Double>,
        hidden: Set<String>,
        now: Long = System.currentTimeMillis(),
    ): List<FeedCluster> = rank(items, WeightsScorer(weights), hidden, now)

    /**
     * [topStoriesCard]: Settings › Your feed › Topics › Top stories card ([TopStories]).
     * [topStoriesInFeed]: Top stories in your feed (their cards rank as ordinary cards).
     * [cardHeadlines], [cardPosition]: the Top stories card's size and place ([TopStories.cardPlan]).
     * [genericWeight]: what a card made only of top stories is multiplied by in the feed when it
     * matches nothing you read ([TopStories.genericWeight]; 1 = ranks like any card).
     * [cardAvoid]: stories the Top stories card must not take (shown as feed cards earlier this
     * session), so a story never moves from the feed into the card.
     */
    fun rank(
        items: List<FeedItem>,
        scorer: StoryScorer,
        hidden: Set<String>,
        now: Long = System.currentTimeMillis(),
        topStoriesCard: Boolean = false,
        topStoriesInFeed: Boolean = false,
        cardHeadlines: Int = TopStories.CARD_MAX,
        cardPosition: Int = TopStories.CARD_POSITION,
        genericWeight: Double = 1.0,
        cardAvoid: (FeedItem) -> Boolean = { false },
    ): List<FeedCluster> {
        var eventDedupes = 0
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

        val headlineFactor = HashMap<String, Double>(fresh.size * 2)
        fun base(item: FeedItem): Double {
            val ageHours = ((now - item.publishedAt).coerceAtLeast(0L)) / 3_600_000.0
            val recency = exp(-ln(2.0) * ageHours / HALF_LIFE_HOURS)
            val pictureBonus = if (item.imageUrl != null || item.fromGoogleNews) 1.0 else 0.85
            val headline = headlineFactor.getOrPut(item.id) { Clickbait.multiplier(item.title) }
            return recency * pictureBonus * headline
        }

        fun score(item: FeedItem): Double = scorer.score(base(item), keys[indexOf.getValue(item.id)])

        // Lead: a picture (a Google News story usually gets one looked up) > a specialist publication
        // on the card's topic > preferred source > the outlet that published first (likely the original).
        fun leadOrder(topic: String) = compareByDescending<Pair<FeedItem, Double>> { (item, _) -> if (item.imageUrl != null) 2 else if (item.fromGoogleNews) 1 else 0 }
            .thenByDescending { (item, _) -> specialist(item, topic) }
            .thenByDescending { (item, _) -> w(InterestKeys.source(item.sourceId)) * w(InterestKeys.publisher(item.publisher)) }
            .thenBy { (item, _) -> item.publishedAt }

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
            val sorted = members.sortedWith(leadOrder(clusterTopic(members))).toMutableList()
            val lead = sorted.removeAt(0)
            sorted.sortByDescending { it.second }
            val outlets = members.map { it.first.publisher.lowercase() }.distinct().size
            val coverage = 1.0 + 0.04 * (outlets - 1).coerceIn(0, 5)
            val best = members.maxOf { it.second }
            val leadItem = lead.first
            val leadKeys = keys[indexOf.getValue(leadItem.id)]
            val mayExplore = scorer.explores &&
                (leadItem.imageUrl != null || leadItem.fromGoogleNews) &&
                now - leadItem.publishedAt <= Exploration.MAX_AGE_MS
            val adjacent = if (mayExplore) scorer.adjacentTo(leadKeys) else null
            val explorable = mayExplore && adjacent == null && scorer.unexplored(leadKeys)
            val kept = members.map { it.first }
            val poolOnly = kept.all { TopStories.isPool(it.sourceId) }
            // Generic news fades as the learning grows: a top story in the feed that matches nothing
            // you read counts for less (one that does ranks like any of yours).
            val generic = if (topStoriesInFeed && poolOnly && genericWeight < 1.0 && !scorer.learnedMatch(leadKeys)) genericWeight else 1.0
            cards += Card(
                (listOf(lead) + sorted).toMutableList(),
                best * coverage * generic,
                cardEntities(indices, leadItem, fresh, result),
                c,
                topic = leadItem.topic.trim().lowercase(),
                quality = members.maxOf { base(it.first) } * coverage,
                explorable = explorable,
                poolOnly = poolOnly,
                headline = kept.any { it.sourceId == TopStories.HEADLINES_ID },
                firstIndex = kept.minOf { indexOf.getValue(it.id) },
                adjacent = adjacent,
                huntOnly = kept.all { RelatedTopics.isRelated(it.sourceId) },
            )
        }

        val siblings = HashMap<Int, MutableSet<Int>>()
        result.siblings.forEach { (a, b) ->
            siblings.getOrPut(a) { HashSet() } += b
            siblings.getOrPut(b) { HashSet() } += a
        }

        val all = cards.filterNotNull()
        val pool: MutableList<Card>
        val topPool: MutableList<Card>
        // With the Top stories card on, its headlines (Google's order) are kept for it.
        var reserved: List<Card> = emptyList()
        val headlines = cardHeadlines.coerceIn(TopStories.CARD_MIN, TopStories.CARD_MAX)
        val cardTake = headlines + TopStories.CARD_SPARE
        // Stories the related-topic hunt fetched only ever explore (adjacent slots).
        val adjPool = all.filter { it.huntOnly && !it.poolOnly }.sortedByDescending { it.quality }.toMutableList()
        val ordinary = all.filter { !(it.huntOnly && !it.poolOnly) }
        fun sibs(c: Card): List<Card> = siblings[c.index].orEmpty().mapNotNull { cards.getOrNull(it) }
        // A headline may go in the card when its whole event is top stories (else the event's card is
        // in the feed) and none of it was shown as a feed card earlier this session.
        fun cardable(c: Card): Boolean = c.headline &&
            sibs(c).all { it.poolOnly } &&
            (c.members + sibs(c).flatMap { it.members }).none { cardAvoid(it.first) }
        if (topStoriesInFeed) {
            // Top stories in your feed: every top story ranks like one of your own, except the
            // biggest headlines, which are kept for the Top stories card (one per event).
            if (topStoriesCard) {
                val taken = HashSet<Int>()
                reserved = ordinary.filter { it.poolOnly && cardable(it) }.sortedBy { it.firstIndex }
                    .filter { c -> c.index !in taken && taken.addAll(listOf(c.index) + siblings[c.index].orEmpty()) }
                    .take(cardTake).takeIf { it.size >= TopStories.CARD_MIN }.orEmpty()
            }
            // The card's events stay out of the feed: the reserved cards and the rest of their events.
            val out = reserved.flatMapTo(HashSet()) { listOf(it.index) + siblings[it.index].orEmpty() }
            eventDedupes += ordinary.count { it.index in out } - reserved.size
            pool = ordinary.filter { it.index !in out }.sortedByDescending { it.score }.toMutableList()
            topPool = ArrayList()
        } else {
            pool = ordinary.filter { !it.poolOnly }.sortedByDescending { it.score }.toMutableList()
            // Top stories on their own only explore (or make the Top stories card); never ordinary cards.
            topPool = ordinary.filter { it.poolOnly }.sortedByDescending { it.score }.toMutableList()
        }
        val explore = scorer.explores && pool.size >= Exploration.MIN_CARDS
        val slots = if (explore) Exploration.slots(scorer.exploreProgress, scorer.rotation).toHashSet() else emptySet()
        val feedEvery = if (topStoriesInFeed) TopStories.FEED_EVERY else 0
        val folds = IntArray(1)
        val arranged = arrange(pool, siblings, cards, slots, scorer.rotation, topPool, adjPool, feedEvery, folds)
        eventDedupes += folds[0]
        val ranked = arranged.take(MAX_ITEMS).map { card ->
            val lead = card.members.first().first
            val seen = HashSet<String>()
            seen += dupKey(lead)
            val others = card.members.drop(1).map { it.first }.filter { seen.add(dupKey(it)) }
            FeedCluster(lead, others, exploring = card.exploring?.let { lead.topic.trim() }, related = card.relatedTo)
        }
        lastEventDedupes = eventDedupes
        if (!topStoriesCard || ranked.isEmpty()) return ranked
        val left = if (topStoriesInFeed) reserved else topPool.filter { cardable(it) }
        val card = topStoriesCard(left, headlines, siblings) ?: return ranked
        return ranked.toMutableList().apply { add(cardPosition.coerceAtLeast(0).coerceAtMost(size), card) }
    }

    /**
     * The Top stories card: the headlines of the biggest top stories not shown elsewhere, in
     * Google's order, one per event, [TopStories.CARD_MIN] to [max] of them; null
     * when there are too few.
     */
    private fun topStoriesCard(left: List<Card>, max: Int, siblings: Map<Int, Set<Int>>): FeedCluster? {
        val taken = HashSet<Int>()
        val heads = left.filter { it.headline }
            .sortedBy { it.firstIndex }
            // One headline per event: a cluster kept apart from another only by the size cap counts once.
            .filter { c -> c.index !in taken && taken.addAll(listOf(c.index) + siblings[c.index].orEmpty()) }
            .take(max + TopStories.CARD_SPARE)
            .map { c -> c.members.map { it.first }.firstOrNull { it.sourceId == TopStories.HEADLINES_ID } ?: c.members.first().first }
        val shown = heads.take(max)
        if (shown.size < TopStories.CARD_MIN) return null
        return FeedCluster(shown.first(), shown.drop(1), topStories = true, spares = heads.drop(max))
    }

    /** The topic most of a card's stories came from (ties: the one with the best-scoring story). */
    private fun clusterTopic(members: List<Pair<FeedItem, Double>>): String =
        members.groupBy { it.first.topic.trim().lowercase() }
            .maxWithOrNull(compareBy<Map.Entry<String, List<Pair<FeedItem, Double>>>> { it.value.size }.thenBy { e -> e.value.maxOf { it.second } })
            ?.key.orEmpty()

    /**
     * A specialist for a card about [topic]: a publication you added or ship (RSS, not a Google
     * News search) whose own topic is the card's, so BBC News · Science leads a Science story
     * over a general news site carrying the same story.
     */
    private fun specialist(item: FeedItem, topic: String): Int =
        if (topic.isNotEmpty() && item.sourceId.startsWith("rss:") && item.topic.trim().lowercase() == topic) 1 else 0

    /**
     * What the learning knows about [item]: its feed topic, source and outlet, and up to
     * [StoryKeys.MAX_ENTITIES] entity phrases (those in the headline first), minus the words of its
     * topic (a story from the Climate feed isn't "about climate" for that reason alone; a story from
     * a related or interest search keeps them, since its topic is the name it was searched for).
     * [phrases] from the last clustering when null.
     */
    fun storyKeys(item: FeedItem, phrases: List<Set<String>>? = null, sourceLabel: String? = null): StoryKeys {
        val found = phrases ?: memo?.phrasesById?.get(item.id) ?: StoryClusterer.cluster(
            listOf(StoryClusterer.Input(title = item.title, snippet = item.summary, publishedAt = item.publishedAt, topic = item.topic)),
        ).phrases.firstOrNull().orEmpty()
        // A hunted story's topic is the name it was searched for: that name stays one of its entities,
        // so a search for a name you follow ranks (and teaches) as that name (RelatedTopics).
        val topicWords = if (RelatedTopics.isHunt(item.sourceId)) {
            emptySet()
        } else {
            item.topic.split(' ', ',', '·').filter { it.isNotBlank() }.mapTo(HashSet()) { StoryClusterer.norm(it) }
        }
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
        // The outlet's website, so a site muted from a story is hidden whichever feed brings it; on a
        // multi-outlet website the sections it sits under (Outlets), so a muted section is too.
        val sections = Outlets.storySections(listOf(item.publisherSite, Outlets.articleUrl(item), item.link.takeUnless { item.fromGoogleNews }))
        return StoryKeys(item.topic, item.sourceId, item.publisher, withSearchedName(item, entities), sourceLabel, ReadingAdds.host(item.publisherSite), sections)
    }

    /**
     * A hunted story ([RelatedTopics]) is about the name it was searched for even when its headline
     * alone doesn't show it as a name (a Google News headline has no summary to confirm it): that
     * name is put first among its entities.
     */
    private fun withSearchedName(item: FeedItem, entities: List<StoryKeys.Entity>): List<StoryKeys.Entity> {
        if (!RelatedTopics.isHunt(item.sourceId)) return entities
        val tokens = item.topic.split(' ', ',', '·').filter { it.isNotBlank() }.map { StoryClusterer.norm(it) }.filter { it.isNotBlank() }.toSet()
        if (tokens.isEmpty() || entities.any { it.tokens == tokens }) return entities
        return (listOf(StoryKeys.Entity(tokens, item.topic.trim())) + entities.filter { it.tokens != tokens }).take(StoryKeys.MAX_ENTITIES)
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
        memo = Memo(key, result, phrasesById, items)
        return result
    }

    /**
     * The other stories about the same event as [itemId] in the last clustering (its related
     * coverage, Google News stories included), at most [max]; empty when it isn't in it.
     */
    fun coverage(itemId: String, max: Int = 8): List<FeedItem> {
        val m = memo ?: return emptyList()
        val index = m.key.indexOf(itemId).takeIf { it >= 0 } ?: return emptyList()
        val cluster = m.result.clusters.firstOrNull { index in it } ?: return emptyList()
        return cluster.asSequence().filter { it != index }.mapNotNull { m.items.getOrNull(it) }.take(max).toList()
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
     * A card placed takes in the clusters it was kept apart from only by the size cap. Each place
     * in [slots] ([Exploration.slots]) goes to an exploring card that fits those same rules, when
     * there is one: two in three prefer a card adjacent to what you read (the interests they relate
     * to taking turns), one in three a card new for you (the next topic in today's rotation, the
     * Top stories pool first); each falls back to the other kind.
     */
    private fun arrange(
        pool: MutableList<Card>,
        siblings: Map<Int, Set<Int>>,
        byIndex: List<Card?>,
        slots: Set<Int> = emptySet(),
        rotation: Int = 0,
        topPool: MutableList<Card> = ArrayList(),
        adjPool: MutableList<Card> = ArrayList(),
        feedEvery: Int = 0,
        folds: IntArray = IntArray(1),
    ): List<Card> {
        val out = ArrayList<Card>(pool.size)
        val entityCount = HashMap<String, Int>()
        val folded = HashSet<Int>()
        val explored = HashSet<String>()
        val exploredAnchors = HashSet<String>()
        var ordinal = 0
        // Where the last top story went (Top stories in your feed: at least one in [feedEvery]).
        var lastTop = -1
        while (pool.isNotEmpty()) {
            val lastTwo = out.takeLast(2).map { it.members.first().first.topic.lowercase() }
            val blockedTopic = if (lastTwo.size == 2 && lastTwo[0] == lastTwo[1]) lastTwo[0] else null
            val saturating = out.size < SATURATION_WINDOW
            fun topicOk(c: Card) = blockedTopic == null || c.members.first().first.topic.lowercase() != blockedTopic
            fun entityOk(c: Card) = !saturating || c.entities.none { (entityCount[it] ?: 0) >= ENTITY_CAP }
            var picked: Card? = null
            if (out.size in slots) {
                fun fits(c: Card) = topicOk(c) && entityOk(c)
                // New for you: Top stories first (they are from outside your sources), then your own sources' stories.
                val fresh = topPool.filter { it.explorable && fits(it) }.sortedByDescending { it.quality } +
                    pool.filter { it.explorable && fits(it) }.sortedByDescending { it.quality }
                // Adjacent: what the hunt fetched, then related stories from anywhere else.
                val adjacent = adjPool.filter { it.adjacent != null && fits(it) } +
                    (topPool + pool).filter { it.adjacent != null && fits(it) }.sortedByDescending { it.quality }
                fun pickNew() = Exploration.pick(fresh, { it.topic }, explored, rotation)
                fun pickAdjacent() = Exploration.pick(adjacent, { it.adjacent.orEmpty() }, exploredAnchors, rotation)
                val pick = if (Exploration.wantsAdjacent(ordinal)) pickAdjacent() ?: pickNew() else pickNew() ?: pickAdjacent()
                if (pick != null) {
                    if (!pool.remove(pick) && !topPool.remove(pick)) adjPool.remove(pick)
                    pick.exploring = pick.topic
                    explored += pick.topic
                    pick.adjacent?.let {
                        pick.relatedTo = it
                        exploredAnchors += it.trim().lowercase()
                    }
                    ordinal++
                    picked = pick
                }
            }
            // Top stories in your feed keep a small presence however well the feed knows you: when the
            // last [feedEvery] cards had none, the best one that fits goes here.
            if (picked == null && feedEvery > 0 && out.size - lastTop >= feedEvery) {
                val i = pool.indexOfFirst { it.poolOnly && topicOk(it) && entityOk(it) }
                    .takeIf { it >= 0 } ?: pool.indexOfFirst { it.poolOnly }
                if (i >= 0) picked = pool.removeAt(i)
            }
            // Spread, not clumped: no two top stories in a row while another card fits.
            val afterTop = feedEvery > 0 && out.lastOrNull()?.poolOnly == true
            fun spreadOk(c: Card) = !afterTop || !c.poolOnly
            val card = picked ?: run {
                var index = pool.indexOfFirst { topicOk(it) && entityOk(it) && spreadOk(it) }
                if (index < 0) index = pool.indexOfFirst { topicOk(it) && entityOk(it) }
                if (index < 0) index = pool.indexOfFirst { entityOk(it) }
                if (index < 0) index = pool.indexOfFirst { topicOk(it) }
                if (index < 0) index = 0
                pool.removeAt(index)
            }
            out += card
            if (card.poolOnly) lastTop = out.size - 1
            if (saturating) card.entities.forEach { entityCount[it] = (entityCount[it] ?: 0) + 1 }
            // One card per event.
            siblings[card.index]?.forEach { s ->
                if (s in folded) return@forEach
                val sibling = byIndex.getOrNull(s) ?: return@forEach
                // Its Top stories and related-search parts too, so no event shows twice.
                val fromCandidates = !pool.contains(sibling) && (topPool.contains(sibling) || adjPool.contains(sibling))
                if (pool.remove(sibling) || topPool.remove(sibling) || adjPool.remove(sibling)) {
                    folded += s
                    if (fromCandidates) folds[0]++
                    card.members += sibling.members.sortedByDescending { it.second }
                }
            }
        }
        return out
    }
}
