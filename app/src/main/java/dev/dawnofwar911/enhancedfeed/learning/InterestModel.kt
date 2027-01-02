/*
 * Copyright (C) 2026 dawnofwar911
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

package dev.dawnofwar911.enhancedfeed.learning

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * Feed learning v2 (docs/LEARNING.md): what the feed has learned about you, on this phone only.
 * Pure Kotlin (no Android), unit tested.
 *
 * Every interest (a topic, an outlet, a source, or an entity the clusterer found: a person, team,
 * company or place) holds two scores in log space, 0 being neutral:
 * - [Interest.short], halving every [SHORT_HALF_LIFE_MS] (3 days): what you are into this week, so a
 *   new interest surfaces within a day;
 * - [Interest.long], halving every [LONG_HALF_LIFE_MS] (60 days): what you keep coming back to.
 * A signal adds its amount to the short layer and [LONG_RATE] of it to the long one. The two are
 * summed (clamped to ±[MAX_LOG]) and the feed multiplies a story's score by e^sum. Decay is applied
 * lazily, on read, from the timestamp each interest keeps, so an interest you stop reading fades back
 * to neutral on its own. A pinned (followed) interest never drops below [PIN_LOG]; a muted one hides
 * its stories. The model is immutable: every change returns a new one.
 */
data class InterestModel(
    val interests: Map<String, Interest> = emptyMap(),
    /** Story id to how many sessions it was scrolled past unopened, oldest first, at most [MAX_SEEN]. */
    val seen: Map<String, Int> = emptyMap(),
    /** When "Fresh start" was last used, or 0. */
    val freshStartAt: Long = 0L,
) {

    operator fun get(key: String): Interest? = interests[key]

    fun isMuted(key: String): Boolean = interests[key]?.muted == true

    /**
     * Muted outlet names, normalised ([InterestKeys.outletName]), so "The Guardian" muted also
     * hides "Guardian"; "BBC News" never hides "BBC Sport" or plain "BBC".
     */
    private val mutedOutletNames: Set<String> by lazy {
        interests.asSequence()
            .filter { (k, i) -> i.muted && InterestKeys.kind(k) == InterestKeys.Kind.PUBLISHER }
            .map { (k, _) -> InterestKeys.outletName(k.removePrefix(InterestKeys.PUBLISHER)) }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /** The combined log score of one key now (0 when unknown); muted keys answer 0 here, see [multiplier]. */
    fun score(key: String, now: Long): Double = interests[key]?.score(now) ?: 0.0

    /** e^score, or 0 for a muted key. */
    fun multiplier(key: String, now: Long): Double {
        val i = interests[key] ?: return 1.0
        return if (i.muted) 0.0 else exp(i.score(now))
    }

    // ---- Scoring a story ----

    /**
     * The score of one entity phrase: its tokens' scores added (a signal shares its amount between
     * them, so "Ada Lovelace" scores as one name; a story naming only "Lovelace" gets her half).
     */
    fun phraseScore(entity: StoryKeys.Entity, now: Long): Double =
        entity.tokens.sumOf { score(InterestKeys.entity(it), now) }.coerceIn(-MAX_LOG, MAX_LOG)

    private fun anyMuted(story: StoryKeys): Boolean =
        isMuted(story.topicKey) || isMuted(story.sourceKey) || isMuted(story.publisherKey) ||
            story.siteKey?.let { isMuted(it) } == true ||
            story.sectionKeys.any { isMuted(it) } ||
            (mutedOutletNames.isNotEmpty() && InterestKeys.outletName(story.publisher) in mutedOutletNames) ||
            story.entities.any { e -> e.tokens.any { isMuted(InterestKeys.entity(it)) } }

    /**
     * The story's entity term: the two strongest positive phrases added, plus the most negative one,
     * clamped to ±[ENTITY_MAX_LOG] (a headline naming five things you like doesn't win by 5×).
     */
    fun entityTerm(story: StoryKeys, now: Long): Double {
        val scores = story.entities.map { phraseScore(it, now) }
        val positive = scores.filter { it > 0 }.sortedDescending().take(2).sum()
        val negative = scores.filter { it < 0 }.minOrNull() ?: 0.0
        return (positive + negative).coerceIn(-ENTITY_MAX_LOG, ENTITY_MAX_LOG)
    }

    /** The story's log score, or null when something about it is muted. */
    fun storyLog(story: StoryKeys, now: Long): Double? {
        if (anyMuted(story)) return null
        val base = score(story.topicKey, now) + score(story.sourceKey, now) + score(story.publisherKey, now)
        return (base + entityTerm(story, now)).coerceIn(-STORY_MAX_LOG, STORY_MAX_LOG)
    }

    /** What the ranker multiplies a story's recency by: e^[storyLog], 0 when muted. */
    fun storyMultiplier(story: StoryKeys, now: Long): Double = storyLog(story, now)?.let { exp(it) } ?: 0.0

    /**
     * Outside what you have shown interest in either way (exploration, [Exploration]): its topic and
     * every entity within ±[NEUTRAL_LOG] of neutral, nothing pinned or muted.
     */
    fun unexplored(story: StoryKeys, now: Long): Boolean {
        if (anyMuted(story)) return false
        if (interests[story.topicKey]?.pinned == true) return false
        if (abs(score(story.topicKey, now)) >= NEUTRAL_LOG) return false
        return story.entities.none { e ->
            abs(phraseScore(e, now)) >= NEUTRAL_LOG || e.tokens.any { interests[InterestKeys.entity(it)]?.pinned == true }
        }
    }

    /**
     * A [StoryScorer] for the ranker, frozen at [now]. [maturityProgress] (0 cold … 1 mature,
     * [LearningMaturity.Reading.progress]) spreads exploration out ([Exploration.slots]); [graph]
     * and [hunts] (hunted source id to the interest it is for) find adjacent stories
     * ([RelatedTopics.Adjacency]).
     */
    fun scorer(
        now: Long,
        explore: Boolean = true,
        maturityProgress: Double = 0.0,
        graph: RelatedGraph = RelatedGraph(),
        hunts: Map<String, String> = emptyMap(),
    ): StoryScorer = ModelScorer(this, now, explore, maturityProgress, RelatedTopics.Adjacency(this, graph, hunts, now))

    /**
     * Whether the learning has a positive reason for [story] (what "Why this story?" would name:
     * [WhyThis.REASON_LOG] or more, or something followed). Generic news that matches counts fully.
     */
    fun learnedMatch(story: StoryKeys, now: Long): Boolean {
        val log = storyLog(story, now) ?: return false
        if (log >= WhyThis.REASON_LOG) return true
        if (interests[story.topicKey]?.pinned == true) return true
        return story.entities.any { e -> e.tokens.any { interests[InterestKeys.entity(it)]?.pinned == true } }
    }

    // ---- Learning ----

    /**
     * Adds log amounts to keys: [deltas] key to amount, [labels] the display name of each key.
     * [shortOnly] leaves the long layer alone (a skip is a mood, not a taste).
     */
    fun nudge(deltas: Map<String, Double>, labels: Map<String, String>, now: Long, shortOnly: Boolean = false): InterestModel {
        if (deltas.isEmpty()) return this
        val map = LinkedHashMap(interests)
        for ((key, amount) in deltas) {
            if (amount == 0.0 || amount.isNaN() || amount.isInfinite()) continue
            val old = map[key] ?: Interest(at = now)
            val label = labels[key]?.takeIf { it.isNotBlank() } ?: old.label
            map[key] = old.bringTo(now).let {
                it.copy(
                    short = (it.short + amount).coerceIn(-SHORT_MAX_LOG, SHORT_MAX_LOG),
                    long = if (shortOnly) it.long else (it.long + amount * LONG_RATE).coerceIn(-MAX_LOG, MAX_LOG),
                    label = label,
                    touches = it.touches + 1,
                )
            }
        }
        return copy(interests = map).pruned(now)
    }

    /** One signal about one story (see [Signal]); [scale] multiplies every amount (dwell). */
    fun apply(signal: Signal, story: StoryKeys, now: Long, scale: Double = 1.0): InterestModel =
        nudge(signal.deltas(story, scale), story.labels(), now, signal.shortOnly)

    /** [Signal.SKIPPED] for just [keys] of the story (what [ImpressionTracker.penalise] allowed). */
    fun skipped(story: StoryKeys, keys: Set<String>, now: Long): InterestModel =
        nudge(Signal.SKIPPED.deltas(story, 1.0).filterKeys { it in keys }, story.labels(), now, shortOnly = true)

    /**
     * Time spent reading an opened story: below [Dwell.BOUNCE_MS] a gentle negative, otherwise a
     * positive scaled by the time against what the article needs ([Dwell.expectedMs]).
     */
    fun dwell(story: StoryKeys, ms: Long, words: Int?, now: Long): InterestModel {
        if (ms < 0) return this
        if (ms < Dwell.BOUNCE_MS) return apply(Signal.BOUNCE, story, now)
        val scale = Dwell.scale(ms, Dwell.expectedMs(words))
        return if (scale <= 0.0) this else apply(Signal.DWELL, story, now, scale)
    }

    /** The story was scrolled past unopened once more; returns the model and its new count. */
    fun recordSeen(storyId: String): Pair<InterestModel, Int> {
        val count = (seen[storyId] ?: 0) + 1
        val map = LinkedHashMap(seen)
        map.remove(storyId)
        map[storyId] = count
        while (map.size > MAX_SEEN) map.remove(map.keys.first())
        return copy(seen = map) to count
    }

    // ---- Your interests (explicit controls) ----

    private fun edit(key: String, label: String?, now: Long, change: (Interest) -> Interest): InterestModel {
        val old = (interests[key] ?: Interest(at = now)).bringTo(now)
        val next = change(old).let { if (!label.isNullOrBlank()) it.copy(label = label) else it }
        return copy(interests = LinkedHashMap(interests).apply { put(key, next) })
    }

    /** Follow (pin) or unfollow; following unmutes. */
    fun pin(key: String, on: Boolean, now: Long, label: String? = null): InterestModel =
        edit(key, label, now) { it.copy(pinned = on, muted = if (on) false else it.muted, fromStory = if (on) false else it.fromStory) }

    /**
     * Mute or unmute; muting unpins. [fromStory]: muted from a story's menu ("Muted from a story" in
     * Your feed › Muted); a later mute from elsewhere keeps that mark. Unmuting clears it, and a key
     * with nothing else learned is forgotten.
     */
    fun mute(key: String, on: Boolean, now: Long, label: String? = null, fromStory: Boolean = false): InterestModel {
        val next = edit(key, label, now) {
            it.copy(
                muted = on,
                pinned = if (on) false else it.pinned,
                fromStory = on && (fromStory || (it.muted && it.fromStory)),
            )
        }
        val i = next.interests[key]
        return if (!on && i != null && !i.pinned && i.short == 0.0 && i.long == 0.0) next.reset(key) else next
    }

    /**
     * "Less" from Your interests: turns [keys] down as "Less like this" would (a name's tokens share
     * the entity amount), labelled [label].
     */
    fun less(keys: List<String>, label: String, now: Long): InterestModel {
        val names = keys.count { InterestKeys.kind(it) == InterestKeys.Kind.ENTITY }.coerceAtLeast(1)
        val deltas = keys.associateWith { if (InterestKeys.kind(it) == InterestKeys.Kind.ENTITY) Signal.LESS.entity / names else Signal.LESS.topic }
        return nudge(deltas, keys.associateWith { label }, now)
    }

    /**
     * "Reset all learning": everything learned goes, but your follows and mutes are choices, not
     * learning, so they stay (at neutral, with their labels and "muted from a story" marks).
     */
    fun keepChoices(now: Long): InterestModel {
        val map = LinkedHashMap<String, Interest>()
        for ((key, i) in interests) {
            if (!i.pinned && !i.muted) continue
            map[key] = Interest(at = now, label = i.label, pinned = i.pinned, muted = i.muted, fromStory = i.fromStory)
        }
        return InterestModel(map)
    }

    /** Forgets one interest, its pin and mute included. */
    fun reset(key: String): InterestModel = if (key !in interests) this else copy(interests = interests - key)

    /**
     * "Fresh start": keep only what the last [FRESH_START_MS] (7 days) taught. Interests last touched
     * before then are dropped (pins and mutes stay, at neutral); the rest keep what is left of their
     * short layer, which becomes their whole history (the long layer restarts from it). Skips are forgotten.
     */
    fun freshStart(now: Long): InterestModel {
        val map = LinkedHashMap<String, Interest>()
        for ((key, i) in interests) {
            val recent = now - i.at <= FRESH_START_MS
            if (!recent && !i.pinned && !i.muted) continue
            val s = if (recent) i.shortAt(now) else 0.0
            map[key] = i.copy(short = s, long = (s * LONG_RATE).coerceIn(-MAX_LOG, MAX_LOG), at = now)
        }
        return InterestModel(map, emptyMap(), now)
    }

    /**
     * Bounded size: when over [MAX_INTERESTS], drop the weakest (closest to neutral now, never
     * pinned or muted) down to [PRUNE_TO]. Also used on load with [weakToo] to drop faded ones.
     */
    fun pruned(now: Long, weakToo: Boolean = false): InterestModel {
        val tooMany = interests.size > MAX_INTERESTS
        if (!tooMany && !weakToo) return this
        val keep = LinkedHashMap(interests)
        if (weakToo) keep.entries.removeAll { (_, i) -> !i.pinned && !i.muted && i.faded(now) }
        if (keep.size > MAX_INTERESTS) {
            val drop = keep.entries.filter { !it.value.pinned && !it.value.muted }
                .sortedBy { abs(it.value.score(now)) }
                .take(keep.size - PRUNE_TO)
                .map { it.key }
            drop.forEach { keep.remove(it) }
        }
        return if (keep.size == interests.size) this else copy(interests = keep)
    }

    /** One row of the "Your interests" screen: keys that share a kind and a label count as one. */
    data class Row(
        val keys: List<String>,
        val kind: InterestKeys.Kind,
        val label: String,
        /** Combined log score (the strongest key), muted rows 0. */
        val score: Double,
        /** -1..1, for the strength bar. */
        val strength: Double,
        val pinned: Boolean,
        val muted: Boolean,
        /** Moved by something you did in the last 3 days. */
        val recent: Boolean,
    )

    /** The interests worth showing, strongest first (pinned first, muted last), at most [limit]. */
    fun overview(now: Long, limit: Int = 200): List<Row> {
        val groups = LinkedHashMap<Pair<InterestKeys.Kind, String>, MutableList<Pair<String, Interest>>>()
        for ((key, i) in interests) {
            val kind = InterestKeys.kind(key)
            val label = i.label.ifBlank { InterestKeys.defaultLabel(key) }
            groups.getOrPut(kind to label.lowercase()) { ArrayList() } += key to i
        }
        return groups.values.mapNotNull { members ->
            val (firstKey, first) = members.first()
            val pinned = members.any { it.second.pinned }
            val muted = members.any { it.second.muted }
            val score = if (muted) 0.0 else members.maxOf { it.second.score(now) }
            val weakest = members.minOf { it.second.score(now) }
            val shown = if (abs(weakest) > abs(score)) weakest else score
            if (!pinned && !muted && abs(shown) < SHOW_LOG) return@mapNotNull null
            Row(
                keys = members.map { it.first },
                kind = InterestKeys.kind(firstKey),
                label = first.label.ifBlank { InterestKeys.defaultLabel(firstKey) },
                score = shown,
                strength = (shown / MAX_LOG).coerceIn(-1.0, 1.0),
                pinned = pinned,
                muted = muted,
                recent = members.any { now - it.second.at <= SHORT_HALF_LIFE_MS },
            )
        }.sortedWith(
            compareBy<Row> { if (it.pinned) 0 else if (it.muted) 2 else 1 }.thenByDescending { it.score },
        ).take(limit)
    }

    companion object {
        const val DAY_MS = 24L * 60 * 60_000L
        const val SHORT_HALF_LIFE_MS = 3 * DAY_MS
        const val LONG_HALF_LIFE_MS = 60 * DAY_MS
        const val FRESH_START_MS = 7 * DAY_MS

        /** The share of a signal that goes to the long layer. */
        const val LONG_RATE = 0.3

        /** ln 4: the same ×4 / ×0.25 range v1's weights had (FeedStore MIN/MAX_WEIGHT). */
        val MAX_LOG = ln(4.0)
        val SHORT_MAX_LOG = ln(3.0)
        val ENTITY_MAX_LOG = ln(3.0)
        val STORY_MAX_LOG = ln(8.0)

        /** A followed interest counts at least ×2. */
        val PIN_LOG = ln(2.0)

        /** Within this of neutral is "no opinion" (exploration). */
        const val NEUTRAL_LOG = 0.15

        /** Below this (and not pinned or muted) an interest isn't listed. */
        const val SHOW_LOG = 0.03

        /** Below this in both layers an interest has faded away and is pruned on load. */
        const val FADED_LOG = 0.005

        const val MAX_INTERESTS = 2_000
        const val PRUNE_TO = 1_800
        const val MAX_SEEN = 400

        /** value × 0.5^(elapsed / halfLife): decay towards neutral (0). */
        fun decay(value: Double, elapsedMs: Long, halfLifeMs: Long): Double {
            if (value == 0.0 || elapsedMs <= 0L) return value
            return value * 0.5.pow(elapsedMs.toDouble() / halfLifeMs)
        }
    }
}

/** One learned interest; see [InterestModel]. [at] is when [short] and [long] were last brought up to date. */
data class Interest(
    val short: Double = 0.0,
    val long: Double = 0.0,
    val at: Long = 0L,
    val label: String = "",
    val pinned: Boolean = false,
    val muted: Boolean = false,
    /** How many signals moved it. */
    val touches: Int = 0,
    /** Muted from a story's menu (shown as "Muted from a story"). */
    val fromStory: Boolean = false,
) {
    fun shortAt(now: Long) = InterestModel.decay(short, now - at, InterestModel.SHORT_HALF_LIFE_MS)

    fun longAt(now: Long) = InterestModel.decay(long, now - at, InterestModel.LONG_HALF_LIFE_MS)

    /** short + long now, clamped; at least [InterestModel.PIN_LOG] when pinned. */
    fun score(now: Long): Double {
        val sum = (shortAt(now) + longAt(now)).coerceIn(-InterestModel.MAX_LOG, InterestModel.MAX_LOG)
        return if (pinned) max(sum, InterestModel.PIN_LOG) else sum
    }

    /** Both layers decayed to now, timestamp moved to now (before adding to them). */
    fun bringTo(now: Long): Interest = if (now <= at) this else copy(short = shortAt(now), long = longAt(now), at = now)

    fun faded(now: Long) = abs(shortAt(now)) < InterestModel.FADED_LOG && abs(longAt(now)) < InterestModel.FADED_LOG
}

/**
 * The interest keys: v1's "t:" / "s:" / "p:" (FeedStore) plus "e:" for entity tokens and "w:" for a
 * website (its host, only ever muted: "Don't show stories from X" hides the site everywhere).
 */
object InterestKeys {
    const val TOPIC = "t:"
    const val SOURCE = "s:"
    const val PUBLISHER = "p:"
    const val ENTITY = "e:"
    const val SITE = "w:"

    enum class Kind { TOPIC, ENTITY, PUBLISHER, SOURCE, SITE, OTHER }

    private val CONTROL = Regex("[\\t\\r\\n]+")

    private fun clean(s: String) = CONTROL.replace(s, " ").trim()

    fun topic(topic: String) = TOPIC + clean(topic).lowercase()
    fun source(sourceId: String) = SOURCE + clean(sourceId)
    fun publisher(publisher: String) = PUBLISHER + clean(publisher).lowercase()
    fun entity(token: String) = ENTITY + clean(token).lowercase()
    /** A website ("w:example.com"), or one section of a multi-outlet website ("w:bbc.co.uk/news", feed.Outlets). */
    fun site(host: String) = SITE + clean(host).lowercase().removePrefix("www.")

    private val OUTLET_SUFFIX = Regex("\\.(com|co\\.uk|org|net|uk|ie|com\\.au)$")
    private val NOT_WORD = Regex("[^\\p{L}\\p{Nd}]+")

    /**
     * An outlet name normalised for matching: case, punctuation, "&", a leading "The" and a trailing
     * ".com" don't count ("The Guardian" = "Guardian", "BBC.com" = "BBC"). Words do: "BBC News",
     * "BBC Sport" and "BBC" stay three names.
     */
    fun outletName(name: String): String {
        var s = name.trim().lowercase().replace("&", " and ")
        s = s.replace(OUTLET_SUFFIX, "")
        s = s.replace(NOT_WORD, " ").trim()
        s = s.removePrefix("the ").trim()
        return if (s == "the") "" else s
    }

    fun kind(key: String): Kind = when {
        key.startsWith(TOPIC) -> Kind.TOPIC
        key.startsWith(ENTITY) -> Kind.ENTITY
        key.startsWith(PUBLISHER) -> Kind.PUBLISHER
        key.startsWith(SOURCE) -> Kind.SOURCE
        key.startsWith(SITE) -> Kind.SITE
        else -> Kind.OTHER
    }

    /** A name for a key with no label (a v1 weight): the key's text, first letter capitalised. */
    fun defaultLabel(key: String): String {
        val text = key.substringAfter(':', key)
        return text.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}

/** What the ranker needs from the learning; [InterestModel.scorer] or [WeightsScorer]. */
interface StoryScorer {
    /** One key's multiplier (0 = muted), for choosing a card's lead story. */
    fun keyMultiplier(key: String): Double

    /** [base] (recency × picture) times what the learning says about [story]; 0 hides it. */
    fun score(base: Double, story: StoryKeys): Double

    /** Whether exploration slots are filled at all. */
    val explores: Boolean get() = false

    /** Exploration candidate: outside your current interests. */
    fun unexplored(story: StoryKeys): Boolean = false

    /** Rotates which topic exploration offers first (changes daily). */
    val rotation: Int get() = 0

    /** How well the feed knows you, 0 cold … 1 mature ([LearningMaturity]): spreads exploration out. */
    val exploreProgress: Double get() = 0.0

    /** The interest [story] is adjacent to ([RelatedTopics.Adjacency]), or null. */
    fun adjacentTo(story: StoryKeys): String? = null

    /** Whether the learning has a positive reason for [story] ([InterestModel.learnedMatch]). */
    fun learnedMatch(story: StoryKeys): Boolean = true
}

/**
 * v1's weights map, scored exactly as v1 did (recency × picture × topic × source × publisher, in that
 * order, so the ranker regression fixture keeps passing). No entities, no exploration.
 */
class WeightsScorer(private val weights: Map<String, Double>) : StoryScorer {
    private fun w(key: String) = weights[key] ?: 1.0

    override fun keyMultiplier(key: String) = w(key)

    override fun score(base: Double, story: StoryKeys): Double =
        base * w(story.topicKey) * w(story.sourceKey) * w(story.publisherKey)
}

private class ModelScorer(
    private val model: InterestModel,
    private val now: Long,
    explore: Boolean,
    override val exploreProgress: Double,
    private val adjacency: RelatedTopics.Adjacency,
) : StoryScorer {
    override fun keyMultiplier(key: String) = model.multiplier(key, now)

    override fun score(base: Double, story: StoryKeys): Double = base * model.storyMultiplier(story, now)

    override val explores: Boolean = explore

    override fun unexplored(story: StoryKeys) = model.unexplored(story, now)

    override fun adjacentTo(story: StoryKeys): String? = adjacency.anchorFor(story)

    override fun learnedMatch(story: StoryKeys): Boolean = model.learnedMatch(story, now)

    override val rotation: Int = Exploration.rotation(now)
}
