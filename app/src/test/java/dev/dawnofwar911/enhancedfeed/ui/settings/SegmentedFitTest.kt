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
package dev.dawnofwar911.enhancedfeed.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Segmented buttons fall back to the list-choice row rather than cut a label (SegmentedPreference). */
class SegmentedFitTest {

    @Test
    fun shortLabelsFitThreeButtons() {
        // 347 px row (411 dp cover screen at density 1), 2 px gaps, 48 px padding + check.
        assertTrue(SegmentedFit.fits(listOf(30, 45, 22), rowWidthPx = 347, gapPx = 2, reservedPx = 48))
    }

    @Test
    fun oneLongLabelFallsBack() {
        // "Always show" at a large font: wider than its third of the row.
        assertFalse(SegmentedFit.fits(listOf(30, 80, 22), rowWidthPx = 347, gapPx = 2, reservedPx = 48))
    }

    @Test
    fun exactFitStillFitsAndTwoButtonsGetHalfEach() {
        // (347 - 2) / 2 = 172: a 124 px label plus 48 reserved fits exactly, one more pixel doesn't.
        assertTrue(SegmentedFit.fits(listOf(124, 10), rowWidthPx = 347, gapPx = 2, reservedPx = 48))
        assertFalse(SegmentedFit.fits(listOf(125, 10), rowWidthPx = 347, gapPx = 2, reservedPx = 48))
        assertTrue(SegmentedFit.fits(emptyList(), rowWidthPx = 0, gapPx = 2, reservedPx = 48))
    }
}
