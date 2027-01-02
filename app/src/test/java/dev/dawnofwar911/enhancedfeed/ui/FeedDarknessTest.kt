package dev.dawnofwar911.enhancedfeed.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedDarknessTest {
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    private data class Row(val name: String, val systemDark: Boolean, val hostDark: Boolean?, val glass: Boolean, val tint: Int?, val dark: Boolean)

    /** One table for [FeedDarkness.resolve]: a glass tint decides by its lightness, else the host theme, else the system. */
    @Test
    fun darkFromTintThenHostThenSystem() {
        val rows = listOf(
            Row("no host follows the system (dark)", systemDark = true, hostDark = null, glass = true, tint = null, dark = true),
            Row("no host follows the system (light)", systemDark = false, hostDark = null, glass = false, tint = null, dark = false),
            Row("host dark wins over system light", systemDark = false, hostDark = true, glass = true, tint = null, dark = true),
            Row("host light wins over system dark", systemDark = true, hostDark = false, glass = false, tint = null, dark = false),
            Row("black glass tint is dark", systemDark = false, hostDark = false, glass = true, tint = black, dark = true),
            Row("white glass tint is light", systemDark = true, hostDark = true, glass = true, tint = white, dark = false),
            Row("a tint without glass is ignored", systemDark = false, hostDark = true, glass = false, tint = white, dark = true),
        )
        for (r in rows) assertEquals(r.name, r.dark, FeedDarkness.resolve(r.systemDark, r.hostDark, r.glass, r.tint))
    }

    @Test
    fun luminance() {
        assertEquals(0f, FeedDarkness.luminance(black), 1e-6f)
        assertEquals(1f, FeedDarkness.luminance(white), 1e-6f)
        // Alpha is ignored.
        assertEquals(1f, FeedDarkness.luminance(0x00FFFFFF), 1e-6f)
        // sRGB mid grey (0x80) is about 0.216, well below half.
        assertEquals(0.2159f, FeedDarkness.luminance(0xFF808080.toInt()), 1e-3f)
        // Pure green is much lighter than pure blue.
        assertTrue(FeedDarkness.luminance(0xFF00FF00.toInt()) > FeedDarkness.luminance(0xFF0000FF.toInt()))
    }
}
