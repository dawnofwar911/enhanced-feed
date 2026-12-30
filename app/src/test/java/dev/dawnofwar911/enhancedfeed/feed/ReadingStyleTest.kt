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
import org.junit.Assert.assertFalse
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
    }

    @Test
    fun defaultStyleLeavesSizesAlone() {
        val s = ReadingStyle()
        assertEquals(20f, s.fontSize(20f), 0.001f)
        assertEquals(26f, s.lineHeight(20f, 26f), 0.001f)
        assertFalse(s.highContrast)
    }

    @Test
    fun sizeAndSpacingMultiply() {
        val s = ReadingStyle(size = TextSize.LARGE, spacing = LineSpacing.LOOSE)
        assertEquals(20f * 1.15f, s.fontSize(20f), 0.001f)
        assertEquals(26f * 1.15f * 1.4f, s.lineHeight(20f, 26f), 0.001f)
        assertTrue(ReadingStyle(spacing = LineSpacing.RELAXED).lineHeight(14f, 20f) > 20f)
    }

    @Test
    fun lineHeightNeverBelowFontSize() {
        assertEquals(30f, ReadingStyle().lineHeight(30f, 20f), 0.001f)
    }

    @Test
    fun readingSettingsAreBackedUp() {
        val keys = Backup.SETTINGS.filter { it.file == Backup.FILE_FEED }.associate { it.key to it.type }
        assertEquals(Backup.Type.STRING, keys["reading_font"])
        assertEquals(Backup.Type.STRING, keys["line_spacing"])
        assertEquals(Backup.Type.BOOL, keys["high_contrast"])
    }
}
