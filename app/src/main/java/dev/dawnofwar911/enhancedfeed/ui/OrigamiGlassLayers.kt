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

package dev.dawnofwar911.enhancedfeed.ui

import android.graphics.BlurMaskFilter
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import dev.dawnofwar911.enhancedfeed.blur.GlassGrain
import dev.dawnofwar911.enhancedfeed.blur.GlassGrainSpec
import kotlin.math.max
import kotlin.math.min

/**
 * The layers Origami's glass surfaces (GlassDrawable) draw over their tint, in the same order and
 * with the same numbers, so a card in the feed looks like a tile on Origami's home screen:
 *
 * 1. The grain ([grain], host glass `texture`): Origami's film or paper tile, repeated 1:1, at the
 *    texture intensity as alpha.
 * 2. Liquid glass ([liquid]): a light frosted fill (white 36/255), a gloss over the top 40%
 *    (white 34/255 to clear), a blurred luminous band inside the edge (white 64/255 at the top to
 *    30/255 at the bottom, width 1.2 x glow, blur 0.8 x glow, glow = min(6 dp, 12% of the short
 *    side)), a faint rim (white 34/255) and specular highlights on the top-left (170/255) and
 *    bottom-right (110/255) corners, radius 90% of the short side; the rim and speculars are
 *    2 x rim wide, rim = 0.6..1 dp (3% of the short side). Strokes are clipped to the shape.
 *
 * Draws behind the content, after whatever fill comes before it in the modifier chain.
 */
fun Modifier.origamiGlassLayers(shape: Shape, liquid: Boolean, grain: GlassGrainSpec?): Modifier {
    if (!liquid && (grain == null || grain.intensity <= 0f)) return this
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val grainBrush = grain?.takeIf { it.intensity > 0f }?.let {
            ShaderBrush(ImageShader(GlassGrain.bitmap(it.texture).asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
        }
        val grainAlpha = grain?.intensity?.coerceIn(0f, 1f) ?: 0f
        val w = size.width
        val h = size.height
        val shortSide = min(w, h)
        val glow = min(6f * density, shortSide * 0.12f)
        val rim = max(0.6f * density, min(1f * density, shortSide * 0.03f))
        val luma = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(36, 255, 255, 255) }
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h * 0.4f, android.graphics.Color.argb(34, 255, 255, 255), android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            shader = LinearGradient(0f, 0f, 0f, h, android.graphics.Color.argb(64, 255, 255, 255), android.graphics.Color.argb(30, 255, 255, 255), Shader.TileMode.CLAMP)
            strokeWidth = glow * 1.2f
            if (glow > 0f) maskFilter = BlurMaskFilter(glow * 0.8f, BlurMaskFilter.Blur.NORMAL)
        }
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = android.graphics.Color.argb(34, 255, 255, 255)
            strokeWidth = rim * 2f
        }
        val spec = shortSide * 0.9f
        val specPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rim * 2f
            if (spec > 0f) {
                shader = ComposeShader(
                    RadialGradient(0f, 0f, spec, android.graphics.Color.argb(170, 255, 255, 255), android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP),
                    RadialGradient(w, h, spec, android.graphics.Color.argb(110, 255, 255, 255), android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP),
                    PorterDuff.Mode.ADD,
                )
            }
        }
        val androidPath = path.asAndroidPath()
        onDrawBehind {
            if (grainBrush != null) drawPath(path, grainBrush, alpha = grainAlpha)
            if (liquid && shortSide > 0f) {
                drawIntoCanvas { c ->
                    val canvas = c.nativeCanvas
                    canvas.drawPath(androidPath, luma)
                    canvas.drawPath(androidPath, gloss)
                }
                clipPath(path) {
                    drawIntoCanvas { c ->
                        val canvas = c.nativeCanvas
                        canvas.drawPath(androidPath, glowPaint)
                        canvas.drawPath(androidPath, rimPaint)
                        canvas.drawPath(androidPath, specPaint)
                    }
                }
            }
        }
    }
}
