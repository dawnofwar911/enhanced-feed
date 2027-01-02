package dev.dawnofwar911.enhancedfeed.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelGestureTest {
    private data class Row(val name: String, val from: PanelGesture, val dx: Float, val dy: Float, val rtl: Boolean, val to: PanelGesture)

    private val slop = 10f

    /** One table for [PanelGesture.decide]: close/scroll off the row, per-axis claim on the row, decided stays decided. */
    @Test
    fun decidesOnceWhenTheFingerLeavesTheSlop() {
        val rows = listOf(
            Row("inside the slop stays undecided", PanelGesture.UNDECIDED, 6f, 6f, false, PanelGesture.UNDECIDED),
            Row("leftward swipe closes", PanelGesture.UNDECIDED, -12f, 2f, false, PanelGesture.CLOSE),
            Row("rightward swipe closes in right-to-left", PanelGesture.UNDECIDED, 12f, 2f, true, PanelGesture.CLOSE),
            Row("rightward swipe scrolls left-to-right", PanelGesture.UNDECIDED, 12f, 2f, false, PanelGesture.SCROLL),
            Row("diagonal leftward swipe scrolls", PanelGesture.UNDECIDED, -10f, 9f, false, PanelGesture.SCROLL),
            Row("vertical drag scrolls", PanelGesture.UNDECIDED, 1f, 14f, false, PanelGesture.SCROLL),
            Row("on the row inside the slop stays on the row", PanelGesture.STRIP, 9f, 9f, false, PanelGesture.STRIP),
            // Phone recording, 2 Jan 2027: a pill swipe with a little vertical drift flung the page about 20 px.
            Row("horizontal drag on the row is a pill swipe", PanelGesture.STRIP, -10f, 4f, false, PanelGesture.STRIP_SWIPE),
            Row("leftward drag on the row never closes", PanelGesture.STRIP, -30f, 1f, false, PanelGesture.STRIP_SWIPE),
            Row("both axes past the slop: the row claims first", PanelGesture.STRIP, 11f, 12f, false, PanelGesture.STRIP_SWIPE),
            Row("vertical drag started on the row scrolls the page", PanelGesture.STRIP, 3f, -10f, false, PanelGesture.SCROLL),
            Row("a pill swipe stays one", PanelGesture.STRIP_SWIPE, 0f, 80f, false, PanelGesture.STRIP_SWIPE),
            Row("a scroll stays one", PanelGesture.SCROLL, -80f, 0f, false, PanelGesture.SCROLL),
        )
        for (r in rows) assertEquals(r.name, r.to, PanelGesture.decide(r.from, r.dx, r.dy, slop, r.rtl))
    }

    /** Only a pill swipe (and a close, which the panel handles itself) keeps its velocity from the story list's fling. */
    @Test
    fun aPillSwipeNeverFlingsTheList() {
        val flings = PanelGesture.entries.filter { it.flingsList }
        assertEquals(listOf(PanelGesture.NONE, PanelGesture.UNDECIDED, PanelGesture.STRIP, PanelGesture.SCROLL), flings)
    }
}
