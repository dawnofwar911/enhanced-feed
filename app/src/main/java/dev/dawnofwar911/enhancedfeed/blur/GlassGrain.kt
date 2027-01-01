/*
 * Copyright 2026, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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

import kotlin.random.Random

/**
 * The grain a launcher draws over its glass (host glass `texture`): Origami's film grain or its
 * paper grain, so the feed's glass carries exactly the launcher's texture. Copied from Origami's
 * GlassBlur.kt (GlassNoise and OrigamiPaperGrain): same tile size, same seed, same algorithm, so
 * the pixels are identical. Change it only together with Origami.
 */
enum class GlassTexture(val wire: String) {
    FILM("film"),
    PAPER("paper"),
    ;

    companion object {
        /** The texture for a host glass value: null for "none", absent or unknown. */
        fun fromWire(value: String?): GlassTexture? = when (value?.trim()?.lowercase()) {
            FILM.wire -> FILM
            PAPER.wire -> PAPER
            else -> null
        }
    }
}

/** What grain the feed draws over its glass, and how strongly (alpha 0..1). */
data class GlassGrainSpec(val texture: GlassTexture, val intensity: Float)

object GlassGrain {
    /** Tile size in pixels, drawn 1:1 and repeated (Origami's GlassNoise). */
    const val SIZE = 128

    /** Origami's GlassNoise seed. */
    const val SEED = 20260101

    /** ARGB pixels of the tile for [texture]. Pure, so it is unit tested. */
    fun pixels(texture: GlassTexture, size: Int = SIZE, seed: Int = SEED): IntArray = when (texture) {
        GlassTexture.FILM -> film(size, seed)
        GlassTexture.PAPER -> paper(size, seed)
    }

    /** Film grain: black and white grains that balance out, so the overlay does not shift brightness. */
    fun film(size: Int, seed: Int): IntArray {
        val random = Random(seed)
        return IntArray(size * size) {
            val alpha = random.nextInt(256)
            val channel = if (random.nextBoolean()) 255 else 0
            (alpha shl 24) or (channel shl 16) or (channel shl 8) or channel
        }
    }

    // Warm paper tones from Origami's crane icon: a light fibre and a dark one.
    private const val PAPER_LIGHT = 0xFFF6EFE2.toInt()
    private const val PAPER_DARK = 0xFF6B5638.toInt()

    /** Origami's paper grain: soft mottling with short fibres in light and dark warm paper tones. */
    fun paper(size: Int, seed: Int): IntArray {
        val random = Random(seed)
        val field = FloatArray(size * size)
        // Mottling: a few tileable waves with whole periods across the tile, so edges meet.
        repeat(5) {
            val fx = random.nextInt(1, 4)
            val fy = random.nextInt(1, 4)
            val phase = random.nextFloat() * 6.2831855f
            val amp = 0.25f + random.nextFloat() * 0.25f
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val t = 6.2831855f * (fx * x + fy * y) / size + phase
                    field[y * size + x] += amp * kotlin.math.sin(t)
                }
            }
        }
        // Fine tooth.
        for (i in field.indices) field[i] += (random.nextFloat() - 0.5f) * 0.9f
        // Fibres: short, mostly horizontal strokes, wrapped at the edges.
        repeat(size / 2) {
            val length = random.nextInt(6, 18)
            val sign = if (random.nextBoolean()) 1f else -1f
            var x = random.nextFloat() * size
            var y = random.nextFloat() * size
            val angle = (random.nextFloat() - 0.5f) * 0.9f
            val dx = kotlin.math.cos(angle)
            val dy = kotlin.math.sin(angle)
            repeat(length) {
                val px = Math.floorMod(x.toInt(), size)
                val py = Math.floorMod(y.toInt(), size)
                field[py * size + px] += sign * 1.2f
                x += dx
                y += dy
            }
        }
        return IntArray(size * size) { i ->
            val v = field[i].coerceIn(-1.6f, 1.6f) / 1.6f
            val alpha = (kotlin.math.abs(v) * 200f).toInt().coerceIn(0, 255)
            val rgb = (if (v >= 0f) PAPER_LIGHT else PAPER_DARK) and 0x00FFFFFF
            (alpha shl 24) or rgb
        }
    }

    private val bitmaps = HashMap<GlassTexture, android.graphics.Bitmap>()

    /** The tile for [texture], made once. Main thread (drawing). */
    fun bitmap(texture: GlassTexture): android.graphics.Bitmap = bitmaps.getOrPut(texture) {
        android.graphics.Bitmap.createBitmap(pixels(texture), SIZE, SIZE, android.graphics.Bitmap.Config.ARGB_8888)
    }
}
