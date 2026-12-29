package dev.dawnofwar911.enhancedfeed.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorySheetTest {
    private val density = 2.625f

    @Test
    fun coverScreenIsANearFullBottomSheet() {
        // Fold cover screen, portrait: 1080 x 2520 px (411 dp wide), 110 px status bar.
        val spec = StorySheet.spec(1080, 2520, 110, density)
        // Everything but the status bar and the 48 dp gap where the feed shows.
        assertEquals(2520 - 110 - 126, spec.heightPx)
        assertFalse(StorySheet.isSideSheet(1080, density, spec))
        assertEquals(StorySheet.SIDE_SHEET_BREAKPOINT_DP, spec.breakpointDp)
        assertEquals(16, spec.cornerRadiusDp)
    }

    @Test
    fun unfoldedInnerScreenIsASideSheet() {
        // Inner screen: 2184 x 1968 px, 832 dp wide.
        val spec = StorySheet.spec(2184, 1968, 110, density)
        assertTrue(StorySheet.isSideSheet(2184, density, spec))
        // 60 % of the width (more than the 480 dp minimum), the feed beside it.
        assertEquals(1310, spec.widthPx)
        assertTrue(spec.widthPx < 2184)
    }

    @Test
    fun coverScreenLandscapeIsASideSheet() {
        val spec = StorySheet.spec(2520, 1080, 0, density)
        assertTrue(StorySheet.isSideSheet(2520, density, spec))
        assertEquals(1512, spec.widthPx)
    }

    @Test
    fun sideSheetNeverNarrowerThanItsMinimumNorWiderThanTheWindow() {
        // 700 dp wide at density 1: 60 % is 420, under the 480 dp minimum.
        assertEquals(480, StorySheet.spec(700, 1000, 0, 1f).widthPx)
        // Minimum wider than the window: clamped to the window.
        assertEquals(400, StorySheet.spec(400, 800, 0, 1f).widthPx)
    }

    @Test
    fun heightNeverUnderHalfTheWindow() {
        // A short window where the gap and inset would leave less than half: browsers raise it to half anyway.
        assertEquals(300, StorySheet.spec(400, 600, 260, 1f).heightPx)
    }

    @Test
    fun badInputsStillGiveAUsableSheet() {
        val spec = StorySheet.spec(0, 0, -5, 0f)
        assertTrue(spec.heightPx >= 1)
        assertTrue(spec.widthPx >= 1)
    }

    @Test
    fun breakpointIsTheLowestBrowsersAccept() {
        // The unfolded Fold is ~830 dp: under Chrome's default 840 dp breakpoint, so it is set explicitly.
        assertEquals(600, StorySheet.SIDE_SHEET_BREAKPOINT_DP)
    }
}
