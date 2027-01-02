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
package dev.dawnofwar911.enhancedfeed.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingStyleTest {

    @Test
    fun keysRoundTripAndUnknownIsDefault() {
        for (f in ReadingFont.entries) assertEquals(f, ReadingFont.fromKey(f.key))
        for (l in LineSpacing.entries) assertEquals(l, LineSpacing.fromKey(l.key))
        assertEquals(ReadingFont.DEFAULT, ReadingFont.fromKey(null))
        assertEquals(ReadingFont.DEFAULT, ReadingFont.fromKey("comic"))
        assertEquals(LineSpacing.DEFAULT, LineSpacing.fromKey("double"))
        assertEquals(TextSize.DEFAULT, TextSize.fromKey(null))
        assertEquals(TextSize.DEFAULT, TextSize.fromKey("huge"))
        assertEquals(TextSize.LARGE, TextSize.fromKey("large"))
        assertTrue(TextSize.SMALL.scale < TextSize.DEFAULT.scale && TextSize.DEFAULT.scale < TextSize.LARGE.scale)
    }

    /** One table for font size and line height: (style, font px, line px) to (font px, line px). */
    @Test
    fun sizeAndSpacingMultiplyAndLineHeightNeverFallsBelowTheFont() {
        data class Row(val name: String, val style: ReadingStyle, val font: Float, val line: Float, val wantFont: Float, val wantLine: Float)
        val rows = listOf(
            // The default style leaves sizes alone.
            Row("default", ReadingStyle(), 20f, 26f, 20f, 26f),
            Row("large, loose", ReadingStyle(size = TextSize.LARGE, spacing = LineSpacing.LOOSE), 20f, 26f, 20f * 1.15f, 26f * 1.15f * 1.4f),
            // A line height below the font size is raised to it.
            Row("line below font", ReadingStyle(), 30f, 20f, 30f, 30f),
        )
        for (r in rows) {
            assertEquals(r.name, r.wantFont, r.style.fontSize(r.font), 0.001f)
            assertEquals(r.name, r.wantLine, r.style.lineHeight(r.font, r.line), 0.001f)
        }
        assertTrue(ReadingStyle(spacing = LineSpacing.RELAXED).lineHeight(14f, 20f) > 20f)
    }
}
