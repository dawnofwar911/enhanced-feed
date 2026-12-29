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

import kotlin.math.ln
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InterestCodecTest {
    private val now = 1_767_225_600_000L

    @Test fun roundTrip() {
        val m = InterestModel(
            linkedMapOf(
                "t:formula 1" to Interest(short = 0.25, long = -0.125, at = now, label = "Formula 1", touches = 4),
                "e:mclaren" to Interest(long = 0.5, at = now - 1, label = "Mc\tLaren", pinned = true),
                "p:daily mail" to Interest(at = now, muted = true, label = "Daily Mail"),
            ),
            seen = linkedMapOf("story-1" to 2),
            freshStartAt = now,
        )
        val back = InterestCodec.decode(InterestCodec.encode(m))!!
        assertEquals(m.interests["t:formula 1"], back.interests["t:formula 1"])
        assertEquals("Mc Laren", back["e:mclaren"]!!.label) // tabs can't break the format
        assertTrue(back["e:mclaren"]!!.pinned)
        assertTrue(back["p:daily mail"]!!.muted)
        assertEquals(m.seen, back.seen)
        assertEquals(now, back.freshStartAt)
    }

    @Test fun damagedLinesAreSkipped() {
        assertNull(InterestCodec.decode("{\"t:x\":1.2}"))
        val m = InterestCodec.decode("v2\ni t:a\tNaN\t0\t1\t-\t0\t\ni t:b\t0.1\t0.2\t5\t-\t1\tB\ngarbage\n")!!
        assertEquals(setOf("t:b"), m.interests.keys)
    }

    // ---- Migration from v1 ----

    @Test fun v1WeightsBecomeTheLongLayerAndMutesStay() {
        val m = InterestMigration.fromV1(
            mapOf("t:formula 1" to 2.0, "p:daily mail" to 0.0, "s:bbc" to 1.0, "t:politics" to 0.5, "t:bad" to Double.NaN),
            now,
        )
        assertEquals(ln(2.0), m["t:formula 1"]!!.long, 1e-12)
        assertEquals(0.0, m["t:formula 1"]!!.short, 0.0)
        assertEquals(2.0, m.multiplier("t:formula 1", now), 1e-12)
        assertTrue(m.isMuted("p:daily mail"))
        assertNull(m["s:bbc"]) // neutral: nothing to keep
        assertEquals(0.5, m.multiplier("t:politics", now), 1e-12)
        assertNull(m["t:bad"])
        // And now it fades: half its strength after 60 days
        assertEquals(ln(2.0) / 2, m.score("t:formula 1", now + InterestModel.LONG_HALF_LIFE_MS), 1e-12)
        assertTrue(m.isMuted("p:daily mail"))
    }

    @Test fun importMergesLikeV1() {
        val origami = mapOf("t:formula 1" to 1.8, "t:mclaren f1" to 2.2, "p:daily mail" to 0.0, "t:neutral" to 1.0)
        // Enhanced Feed already learned Formula 1 itself
        val ours = InterestModel().apply(Signal.HEART, StoryKeys("Formula 1", "s", "P"), now)
        val merged = InterestMigration.merge(ours, origami, overwrite = false, now = now)
        assertEquals(2, merged.applied)
        assertEquals(1, merged.kept)
        assertEquals(ours["t:formula 1"], merged.model["t:formula 1"])
        assertEquals(ln(2.2), merged.model["t:mclaren f1"]!!.long, 1e-12)
        assertTrue(merged.model.isMuted("p:daily mail"))
        // Idempotent
        val again = InterestMigration.merge(merged.model, origami, overwrite = false, now = now + 1000)
        assertEquals(0, again.applied)
        assertEquals(merged.model, again.model)
        // Overwrite takes Origami's
        val over = InterestMigration.merge(ours, origami, overwrite = true, now = now)
        assertEquals(ln(1.8), over.model["t:formula 1"]!!.long, 1e-12)
    }
}
