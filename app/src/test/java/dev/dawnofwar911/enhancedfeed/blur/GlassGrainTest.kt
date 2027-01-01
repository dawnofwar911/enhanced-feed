/*
 * Copyright (c) 2026 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedfeed.blur

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassGrainTest {

    @Test
    fun `paper grain is stable, translucent and two warm tones, like Origami's`() {
        // Same checks as Origami's OrigamiLookTest.paperGrainIsStableAndTranslucent.
        val a = GlassGrain.paper(128, 7)
        val b = GlassGrain.paper(128, 7)
        assertEquals(128 * 128, a.size)
        assertArrayEquals(a, b)
        val avgAlpha = a.map { (it ushr 24) and 0xFF }.average()
        assertTrue("avg alpha $avgAlpha", avgAlpha in 10.0..128.0)
        assertEquals(setOf(0xF6EFE2, 0x6B5638), a.map { it and 0x00FFFFFF }.toSet())
    }

    @Test
    fun `film grain is black and white only`() {
        val a = GlassGrain.film(GlassGrain.SIZE, GlassGrain.SEED)
        assertEquals(GlassGrain.SIZE * GlassGrain.SIZE, a.size)
        assertEquals(setOf(0x000000, 0xFFFFFF), a.map { it and 0x00FFFFFF }.toSet())
    }

    @Test
    fun `the feed's tile uses Origami's size and seed`() {
        assertEquals(128, GlassGrain.SIZE)
        assertEquals(20260101, GlassGrain.SEED)
        assertArrayEquals(GlassGrain.paper(128, 20260101), GlassGrain.pixels(GlassTexture.PAPER))
        assertArrayEquals(GlassGrain.film(128, 20260101), GlassGrain.pixels(GlassTexture.FILM))
    }

    @Test
    fun `wire values`() {
        assertEquals(GlassTexture.PAPER, GlassTexture.fromWire("paper"))
        assertEquals(GlassTexture.PAPER, GlassTexture.fromWire(" Paper "))
        assertEquals(GlassTexture.FILM, GlassTexture.fromWire("film"))
        assertNull(GlassTexture.fromWire("none"))
        assertNull(GlassTexture.fromWire("washi"))
        assertNull(GlassTexture.fromWire(null))
    }
}
