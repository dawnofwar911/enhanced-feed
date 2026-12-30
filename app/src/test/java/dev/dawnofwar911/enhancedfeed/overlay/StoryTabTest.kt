package dev.dawnofwar911.enhancedfeed.overlay

import androidx.browser.customtabs.CustomTabsCallback
import androidx.browser.customtabs.CustomTabsIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryTabTest {
    @Test
    fun coversTheWholeWindowOnBothScreens() {
        // Fold cover screen (portrait) and unfolded inner screen: the whole height, so the
        // browser clamps it to full screen.
        assertEquals(2520, StoryTab.spec(2520).heightPx)
        assertEquals(2184, StoryTab.spec(2184).heightPx)
    }

    @Test
    fun fixedSquareFullScreenTab() {
        val spec = StoryTab.spec(2520)
        // Fixed: never shrinks into a sheet; square corners like an ordinary full-screen tab.
        assertEquals(CustomTabsIntent.ACTIVITY_HEIGHT_FIXED, spec.resizeBehavior)
        assertEquals(0, spec.cornerRadiusDp)
    }

    @Test
    fun badWindowStillAsksForAPartialTab() {
        // 0 would mean "not partial" to the browser (an opaque tab that hides the launcher).
        assertTrue(StoryTab.spec(0).heightPx > 0)
        assertTrue(StoryTab.spec(-10).heightPx > 0)
    }

    @Test
    fun layoutStatesAreNamed() {
        assertTrue(StoryTab.layoutName(CustomTabsCallback.ACTIVITY_LAYOUT_STATE_FULL_SCREEN).contains("launcher hidden"))
        assertEquals("partial, full height", StoryTab.layoutName(CustomTabsCallback.ACTIVITY_LAYOUT_STATE_BOTTOM_SHEET_MAXIMIZED))
        assertTrue(StoryTab.layoutName(42).contains("42"))
    }

    @Test
    fun storyIntentIsPinnedToTheBrowser() {
        // No session yet: pinned to the Custom Tabs browser, so YouTube/Reddit/BBC can't take the link.
        assertEquals("com.android.chrome", StoryTab.packageFor(null, "com.android.chrome"))
        // A bound session's browser wins (its binder belongs to it).
        assertEquals("com.chrome.beta", StoryTab.packageFor("com.chrome.beta", "com.android.chrome"))
        assertEquals("com.android.chrome", StoryTab.packageFor("", "com.android.chrome"))
        assertEquals(null, StoryTab.packageFor(null, null))
    }

    @Test
    fun immediateResultIsNotAClose() {
        assertTrue(StoryTab.isImmediateResult(0))
        assertTrue(StoryTab.isImmediateResult(999))
        assertTrue(!StoryTab.isImmediateResult(1_000))
        assertTrue(!StoryTab.isImmediateResult(45_000))
    }

    @Test
    fun subSecondDwellIsIgnored() {
        assertTrue(!dev.dawnofwar911.enhancedfeed.learning.Dwell.counts(0))
        assertTrue(!dev.dawnofwar911.enhancedfeed.learning.Dwell.counts(900))
        assertTrue(dev.dawnofwar911.enhancedfeed.learning.Dwell.counts(1_000))
    }
}
