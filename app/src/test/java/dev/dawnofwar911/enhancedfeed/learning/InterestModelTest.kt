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

import dev.dawnofwar911.enhancedfeed.learning.InterestModel.Companion.DAY_MS
import kotlin.math.exp
import kotlin.math.ln
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InterestModelTest {
    private val t0 = 1_767_225_600_000L // 2026-01-01 00:00 UTC
    private val mclaren = StoryKeys.Entity(setOf("mclaren"), "McLaren")
    private val norris = StoryKeys.Entity(setOf("lando", "norris"), "Lando Norris")
    private val f1 = StoryKeys("Formula 1", "bbc-f1", "BBC Sport", listOf(mclaren, norris), "BBC Sport · Formula 1")
    private val science = StoryKeys("Science", "bbc-sci", "BBC News")

    // ---- Decay maths ----

    @Test fun decayHalvesEveryHalfLife() {
        assertEquals(0.8, InterestModel.decay(0.8, 0L, InterestModel.SHORT_HALF_LIFE_MS), 1e-12)
        assertEquals(0.4, InterestModel.decay(0.8, 3 * DAY_MS, InterestModel.SHORT_HALF_LIFE_MS), 1e-12)
        assertEquals(0.2, InterestModel.decay(0.8, 6 * DAY_MS, InterestModel.SHORT_HALF_LIFE_MS), 1e-12)
        assertEquals(-0.5, InterestModel.decay(-1.0, 60 * DAY_MS, InterestModel.LONG_HALF_LIFE_MS), 1e-12)
        assertEquals(0.0, InterestModel.decay(0.0, 9 * DAY_MS, InterestModel.LONG_HALF_LIFE_MS), 0.0)
    }

    @Test fun decayIsLazyAndTowardsNeutral() {
        val i = Interest(short = 0.6, long = -0.4, at = t0)
        assertEquals(0.3, i.shortAt(t0 + 3 * DAY_MS), 1e-12)
        assertEquals(-0.2, i.longAt(t0 + 60 * DAY_MS), 1e-12)
        // Reading doesn't change what is stored
        assertEquals(0.6, i.short, 0.0)
        // Bringing it up to date then decaying the rest is the same as decaying all at once
        val mid = i.bringTo(t0 + 2 * DAY_MS)
        assertEquals(i.score(t0 + 5 * DAY_MS), mid.score(t0 + 5 * DAY_MS), 1e-12)
        assertTrue(i.faded(t0 + 2_000 * DAY_MS))
    }

    // ---- Short / long blend ----

    @Test fun newInterestSurfacesWithinADay() {
        var m = InterestModel()
        // One heart and a couple of opens about McLaren this morning
        m = m.apply(Signal.HEART, f1, t0).apply(Signal.OPEN, f1, t0 + 3_600_000).apply(Signal.OPEN, f1, t0 + 7_200_000)
        val later = t0 + 12 * 3_600_000L
        val key = InterestKeys.entity("mclaren")
        assertTrue("McLaren boosted the same day", m.multiplier(key, later) > 1.3)
        // Most of it is the short layer
        val i = m[key]!!
        assertTrue(i.shortAt(later) > 2 * i.longAt(later))
        assertTrue(m.storyMultiplier(f1, later) > m.storyMultiplier(science, later))
    }

    @Test fun oldInterestFadesUnlessReinforced() {
        val key = InterestKeys.entity("mclaren")
        var m = InterestModel()
        repeat(10) { m = m.apply(Signal.HEART, f1, t0 + it * 60_000L) }
        val start = m.score(key, t0 + DAY_MS)
        val month = m.score(key, t0 + 30 * DAY_MS)
        val halfYear = m.score(key, t0 + 180 * DAY_MS)
        assertTrue(start > month && month > halfYear)
        assertTrue("almost neutral after half a year", halfYear < 0.15)
        // Reinforced weekly, it stays up
        var kept = m
        for (week in 1..25) kept = kept.apply(Signal.OPEN, f1, t0 + week * 7 * DAY_MS)
        assertTrue(kept.score(key, t0 + 180 * DAY_MS) > 2 * halfYear)
    }

    @Test fun blendIsClampedLikeV1() {
        var m = InterestModel()
        repeat(200) { m = m.apply(Signal.HEART, f1, t0) }
        val key = f1.topicKey
        assertEquals(ln(4.0), m.score(key, t0), 1e-9)
        assertEquals(4.0, m.multiplier(key, t0), 1e-9)
        repeat(400) { m = m.apply(Signal.LESS, f1, t0) }
        assertEquals(0.25, m.multiplier(key, t0), 1e-9)
    }

    @Test fun heartThenUnheartCancels() {
        val m = InterestModel().apply(Signal.HEART, f1, t0).apply(Signal.UNHEART, f1, t0)
        for (key in f1.allKeys()) assertEquals(key, 0.0, m.score(key, t0), 1e-12)
    }

    @Test fun phraseSharesItsAmountBetweenTokens() {
        val m = InterestModel().apply(Signal.HEART, f1, t0)
        val one = m.score(InterestKeys.entity("mclaren"), t0)
        val lando = m.score(InterestKeys.entity("lando"), t0)
        assertEquals(one / 2, lando, 1e-12)
        assertEquals(one, m.phraseScore(norris, t0), 1e-12)
        assertEquals("Lando Norris", m[InterestKeys.entity("norris")]!!.label)
    }

    @Test fun skipsAndBouncesOnlyTouchTheShortLayer() {
        val m = InterestModel().apply(Signal.SKIPPED, f1, t0).apply(Signal.BOUNCE, f1, t0)
        val i = m[f1.topicKey]!!
        assertTrue(i.short < 0)
        assertEquals(0.0, i.long, 0.0)
    }

    @Test fun dwellIsNormalisedByLength() {
        val short = InterestModel().dwell(f1, 60_000, words = 115, now = t0) // twice the 30 s it needs
        val long = InterestModel().dwell(f1, 60_000, words = 1_150, now = t0) // a fifth of 5 minutes: a glance
        val unknown = InterestModel().dwell(f1, 60_000, words = null, now = t0) // the default minute
        val bounce = InterestModel().dwell(f1, 3_000, words = null, now = t0)
        val key = f1.topicKey
        assertEquals(Signal.DWELL.topic * 2.0, short[key]!!.short, 1e-9)
        assertNull(long[key])
        assertEquals(Signal.DWELL.topic, unknown[key]!!.short, 1e-9)
        assertEquals(Signal.DWELL.topic * (1 + InterestModel.LONG_RATE), unknown.score(key, t0), 1e-9)
        assertTrue(bounce.score(key, t0) < 0)
        assertEquals(0.0, Dwell.scale(5_000, 60_000), 0.0)
        assertEquals(2.0, Dwell.scale(10 * 60_000, 60_000), 0.0)
        assertEquals(Dwell.MAX_EXPECTED_MS, Dwell.expectedMs(100_000))
        // A sub-second dwell (a story tab closed at once) counts as nothing.
        assertFalse(Dwell.counts(0))
        assertFalse(Dwell.counts(900))
        assertTrue(Dwell.counts(1_000))
    }

    // ---- Story score ----

    @Test fun entityTermTakesTwoBestAndTheWorst() {
        val a = StoryKeys.Entity(setOf("a"), "A")
        val b = StoryKeys.Entity(setOf("b"), "B")
        val c = StoryKeys.Entity(setOf("c"), "C")
        val d = StoryKeys.Entity(setOf("d"), "D")
        val m = InterestModel(
            mapOf(
                InterestKeys.entity("a") to Interest(long = 0.3, at = t0),
                InterestKeys.entity("b") to Interest(long = 0.2, at = t0),
                InterestKeys.entity("c") to Interest(long = 0.1, at = t0),
                InterestKeys.entity("d") to Interest(long = -0.25, at = t0),
            ),
        )
        val story = StoryKeys("X", "x", "X", listOf(a, b, c, d))
        assertEquals(0.3 + 0.2 - 0.25, m.entityTerm(story, t0), 1e-12)
        assertEquals(exp(0.25), m.storyMultiplier(story, t0), 1e-9)
    }

    @Test fun mutedAnythingHidesTheStory() {
        val now = t0
        assertEquals(0.0, InterestModel().mute(f1.publisherKey, true, now).storyMultiplier(f1, now), 0.0)
        assertEquals(0.0, InterestModel().mute(InterestKeys.entity("norris"), true, now).storyMultiplier(f1, now), 0.0)
        assertEquals(1.0, InterestModel().storyMultiplier(f1, now), 0.0)
    }

    // ---- Explicit controls ----

    @Test fun pinFloorsAndNeverFades() {
        val key = InterestKeys.entity("mclaren")
        val m = InterestModel().pin(key, true, t0, "McLaren")
        assertEquals(ln(2.0), m.score(key, t0 + 365 * DAY_MS), 1e-12)
        val muted = m.mute(key, true, t0)
        assertFalse(muted[key]!!.pinned)
        assertEquals(0.0, muted.multiplier(key, t0), 0.0)
        // Unmuting something with nothing learned forgets it
        assertNull(muted.mute(key, false, t0)[key])
        assertNull(m.reset(key)[key])
    }

    @Test fun freshStartKeepsOnlyTheLastWeek() {
        val old = InterestKeys.entity("old")
        val recent = InterestKeys.entity("mclaren")
        val pinned = InterestKeys.topic("Godot")
        val now = t0 + 30 * DAY_MS
        val m = InterestModel(
            mapOf(
                old to Interest(short = 0.5, long = 1.0, at = t0),
                recent to Interest(short = 0.6, long = 1.0, at = now - 2 * DAY_MS),
                pinned to Interest(long = 0.9, at = t0, pinned = true),
            ),
            seen = mapOf("story" to 3),
        ).freshStart(now)
        assertNull(m[old])
        val r = m[recent]!!
        assertEquals(0.6 * Math.pow(0.5, 2.0 / 3.0), r.short, 1e-9)
        assertEquals(r.short * InterestModel.LONG_RATE, r.long, 1e-9)
        assertTrue(m[pinned]!!.pinned)
        assertEquals(0.0, m[pinned]!!.long, 0.0)
        assertTrue(m.seen.isEmpty())
        assertEquals(now, m.freshStartAt)
    }

    @Test fun sizeIsBounded() {
        val map = LinkedHashMap<String, Interest>()
        for (n in 0 until InterestModel.MAX_INTERESTS) map[InterestKeys.entity("e$n")] = Interest(long = 0.01 + n * 1e-4, at = t0)
        map[InterestKeys.entity("weakbutpinned")] = Interest(at = t0, pinned = true)
        val m = InterestModel(map).apply(Signal.OPEN, science, t0)
        assertTrue(m.interests.size <= InterestModel.MAX_INTERESTS)
        assertTrue(m[InterestKeys.entity("weakbutpinned")] != null)
        assertNull("weakest dropped first", m[InterestKeys.entity("e0")])
        assertTrue(m[InterestKeys.entity("e1999")] != null)
        // Faded ones go on load
        val faded = InterestModel(mapOf(InterestKeys.entity("x") to Interest(short = 0.2, at = t0)))
        assertTrue(faded.pruned(t0 + 400 * DAY_MS, weakToo = true).interests.isEmpty())
    }

    @Test fun seenCountsAreBounded() {
        var m = InterestModel()
        var count = 0
        repeat(InterestModel.MAX_SEEN + 10) { m = m.recordSeen("s$it").first }
        repeat(2) { val (next, c) = m.recordSeen("again"); m = next; count = c }
        assertEquals(2, count)
        assertEquals(InterestModel.MAX_SEEN, m.seen.size)
        assertFalse("s0" in m.seen)
    }

    @Test fun overviewGroupsAPhraseAndOrdersPinnedFirst() {
        val m = InterestModel()
            .apply(Signal.HEART, f1, t0)
            .pin(InterestKeys.topic("Godot"), true, t0, "Godot")
            .mute(InterestKeys.publisher("Daily Mail"), true, t0, "Daily Mail")
        val rows = m.overview(t0)
        assertEquals("Godot", rows.first().label)
        assertTrue(rows.first().pinned)
        assertTrue(rows.last().muted)
        val lando = rows.single { it.label == "Lando Norris" }
        assertEquals(2, lando.keys.size)
        assertEquals(InterestKeys.Kind.ENTITY, lando.kind)
        assertTrue(lando.strength > 0 && lando.strength <= 1)
    }

    @Test fun unexploredMeansNoOpinionEitherWay() {
        val m = InterestModel().apply(Signal.HEART, f1, t0).apply(Signal.LESS, science.copy(topic = "Politics"), t0)
        assertFalse(m.unexplored(f1, t0))
        assertTrue(m.unexplored(science, t0))
        assertFalse(m.unexplored(science.copy(topic = "Politics"), t0))
    }

    @Test
    fun saveIsTheStrongestPositiveSignal() {
        val save = Signal.SAVE
        for (other in Signal.entries.filter { it != Signal.SAVE }) {
            assertTrue("save topic > $other", save.topic > other.topic)
            assertTrue("save entity > $other", save.entity > other.entity)
            assertTrue("save outlet >= $other", save.publisher >= other.publisher)
        }
        assertFalse(save.shortOnly)
    }
}
