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

/**
 * What the learning knows about one story: the topic of the feed it came from, the source, the
 * outlet, and up to [MAX_ENTITIES] entity phrases ("Ada Lovelace" = tokens {ada, lovelace}) read by
 * the clusterer. Built by FeedLearning / FeedRanker from a FeedItem.
 */
data class StoryKeys(
    val topic: String,
    val sourceId: String,
    val publisher: String,
    val entities: List<Entity> = emptyList(),
    /** The source's name ("BBC News · Science"), for labels; the topic when unknown. */
    val sourceLabel: String? = null,
    /** The outlet's website host ("example.com"), when known: only checked for a mute ([siteKey]). */
    val site: String? = null,
    /**
     * The sections of a multi-outlet website the story sits under ("bbc.co.uk/sport", feed.Outlets),
     * from its feed's website and its article's address: only checked for a mute ([sectionKeys]).
     */
    val sections: List<String> = emptyList(),
) {
    /** One entity phrase: its normalised tokens and how the headline wrote it. */
    data class Entity(val tokens: Set<String>, val label: String)

    val topicKey: String get() = InterestKeys.topic(topic)
    val sourceKey: String get() = InterestKeys.source(sourceId)
    val publisherKey: String get() = InterestKeys.publisher(publisher)

    /** The website's key, muted by "Don't show stories from X"; never learned, so not in [allKeys]. */
    val siteKey: String? get() = site?.takeIf { it.isNotBlank() }?.let { InterestKeys.site(it) }

    /** The keys of [sections], muted by "Don't show stories from X" on a multi-outlet website; never learned. */
    val sectionKeys: List<String> get() = sections.map { InterestKeys.site(it) }

    /** Every key this story touches. */
    fun allKeys(): List<String> =
        listOf(topicKey, sourceKey, publisherKey) + entities.flatMap { e -> e.tokens.map { InterestKeys.entity(it) } }

    /** Display names for [allKeys]. */
    fun labels(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out[topicKey] = topic.trim()
        out[sourceKey] = (sourceLabel ?: topic).trim()
        out[publisherKey] = publisher.trim()
        entities.forEach { e -> e.tokens.forEach { out.putIfAbsent(InterestKeys.entity(it), e.label) } }
        return out
    }

    companion object {
        const val MAX_ENTITIES = 4
    }
}

/**
 * How much each signal moves a story's interests, in log units (ln 1.06 ≈ 0.06). An entity phrase
 * shares its amount between its tokens, so "Ada Lovelace" counts as much as "NASA".
 * Explicit feedback moves a lot, implicit a little; skips and bounces only touch the short layer.
 */
enum class Signal(
    val topic: Double,
    val entity: Double,
    val publisher: Double,
    val source: Double,
    val shortOnly: Boolean = false,
) {
    /** Opened the story. */
    OPEN(0.06, 0.05, 0.04, 0.02),

    /** Read it: scaled by [Dwell.scale] (time spent against the time the article needs). */
    DWELL(0.05, 0.05, 0.03, 0.0),

    /**
     * Came back within [Dwell.BOUNCE_MS]. The outlet gets a small nudge down too, so outlets you
     * keep bouncing off (often clickbait) sink a little ([dev.dawnofwar911.enhancedfeed.feed.Clickbait]).
     */
    BOUNCE(-0.03, -0.02, -0.02, 0.0, shortOnly = true),

    /** The heart ("More like this"). */
    HEART(0.30, 0.25, 0.10, 0.0),

    /** The heart turned off again: exactly takes back [HEART]. */
    UNHEART(-0.30, -0.25, -0.10, 0.0),

    /**
     * Saved the story to read later: the strongest positive signal (above the heart), since saving
     * is a deliberate "I want this". Removing it from Saved later takes nothing back: that is
     * usually "I've read it", not a change of mind.
     */
    SAVE(0.40, 0.30, 0.12, 0.04),

    /** Shared the story. */
    SHARE(0.20, 0.20, 0.06, 0.0),

    /** "Less like this". */
    LESS(-0.36, -0.25, 0.0, 0.0),

    /** "Hide story": mostly "I've seen it", so only a nudge. */
    HIDE(-0.05, -0.08, 0.0, 0.0),

    /** "Not interested in <source>": the outlet or source is muted / switched off as well. */
    NOT_INTERESTED(-0.15, 0.0, 0.0, 0.0),

    /** Seen on screen and scrolled past unopened, repeatedly ([ImpressionTracker]). */
    SKIPPED(-0.02, -0.015, 0.0, 0.0, shortOnly = true),
    ;

    /** Key to amount for [story], each amount times [scale]. */
    fun deltas(story: StoryKeys, scale: Double): Map<String, Double> {
        val out = LinkedHashMap<String, Double>()
        fun add(key: String, amount: Double) {
            if (amount != 0.0) out[key] = (out[key] ?: 0.0) + amount * scale
        }
        add(story.topicKey, topic)
        add(story.sourceKey, source)
        add(story.publisherKey, publisher)
        story.entities.forEach { e ->
            if (e.tokens.isEmpty()) return@forEach
            val share = entity / e.tokens.size
            e.tokens.forEach { add(InterestKeys.entity(it), share) }
        }
        return out
    }
}

/** Dwell normalised by article length. */
object Dwell {
    const val BOUNCE_MS = 6_000L

    /**
     * Below this a "dwell" isn't a visit at all (the story never showed: another app took the
     * link, or its tab came straight back), so it is ignored rather than counted as a bounce.
     */
    const val MIN_COUNTED_MS = 1_000L

    /** Whether a dwell of [ms] is a real visit, see [MIN_COUNTED_MS]. */
    fun counts(ms: Long): Boolean = ms >= MIN_COUNTED_MS

    /** Reading speed for [expectedMs]. */
    const val WORDS_PER_MINUTE = 230

    /** What a story needs when its length is unknown. */
    const val DEFAULT_EXPECTED_MS = 60_000L
    const val MIN_EXPECTED_MS = 20_000L
    const val MAX_EXPECTED_MS = 6 * 60_000L

    /** Below this share of the expected time a visit is a glance: no signal. */
    const val GLANCE_RATIO = 0.25

    /** A full read counts 1, lingering counts up to this. */
    const val MAX_SCALE = 2.0

    /** The time the article needs to be read, from its word count when known. */
    fun expectedMs(words: Int?): Long {
        if (words == null || words <= 0) return DEFAULT_EXPECTED_MS
        return (words * 60_000L / WORDS_PER_MINUTE).coerceIn(MIN_EXPECTED_MS, MAX_EXPECTED_MS)
    }

    /** 0 for a glance, otherwise time / expected, at most [MAX_SCALE]. */
    fun scale(ms: Long, expectedMs: Long): Double {
        if (ms < BOUNCE_MS || expectedMs <= 0) return 0.0
        val ratio = ms.toDouble() / expectedMs
        return if (ratio < GLANCE_RATIO) 0.0 else ratio.coerceAtMost(MAX_SCALE)
    }
}
