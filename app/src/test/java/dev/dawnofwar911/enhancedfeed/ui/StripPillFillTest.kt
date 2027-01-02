package dev.dawnofwar911.enhancedfeed.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Test

class StripPillFillTest {
    private data class Row(val name: String, val fill: Color, val scrim: Color?, val page: Color, val expected: Color)

    private val darkScrim = Color(0xFF0E0F12).copy(alpha = 0.8f)
    private val lightScrim = Color(0xFFD8DBE1).copy(alpha = 0.88f)
    private val darkTint = Color(0.48f, 0.48f, 0.48f, 0.27f)

    /**
     * One table for [StripPillFill.steady]: solid, and with glass the see-through pill as it looks
     * over a mid-grey wallpaper under the scrim, so no wallpaper changes it while it slides
     * (phone recording, 2 Jan 2027: the pills changed shade as they slid).
     */
    @Test
    fun solidFillIsThePillOverATypicalWallpaper() {
        val surface = Color(0xFF1A1C1E)
        val container = Color(0xFF3A3F47)
        val rows = listOf(
            Row("dark glass", darkTint, darkScrim, Color.Unspecified, darkTint.compositeOver(darkScrim.compositeOver(Color(0xFF808080)))),
            Row("light glass", Color.White.copy(alpha = 0.98f), lightScrim, Color.Unspecified, Color.White.copy(alpha = 0.98f).compositeOver(lightScrim.compositeOver(Color(0xFF808080)))),
            Row("no glass keeps the Material container", container, null, surface, container),
            Row("high contrast keeps its solid fill", Color.Black, darkScrim, Color.Unspecified, Color.Black),
        )
        for (r in rows) {
            val steady = StripPillFill.steady(r.fill, r.scrim, r.page)
            assertEquals(r.name + ": solid", 1f, steady.alpha, 1e-3f)
            assertEquals(r.name + ": red", r.expected.red, steady.red, 1e-3f)
            assertEquals(r.name + ": green", r.expected.green, steady.green, 1e-3f)
            assertEquals(r.name + ": blue", r.expected.blue, steady.blue, 1e-3f)
        }
    }
}
