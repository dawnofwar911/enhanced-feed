package dev.dawnofwar911.enhancedfeed.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedDarknessTest {
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun followsTheSystemWithoutAHost() {
        assertTrue(FeedDarkness.resolve(systemDark = true, hostDark = null, glass = true, tint = null))
        assertFalse(FeedDarkness.resolve(systemDark = false, hostDark = null, glass = false, tint = null))
    }

    @Test
    fun hostThemeWinsOverTheSystem() {
        assertTrue(FeedDarkness.resolve(systemDark = false, hostDark = true, glass = true, tint = null))
        assertFalse(FeedDarkness.resolve(systemDark = true, hostDark = false, glass = false, tint = null))
    }

    @Test
    fun aGlassTintDecidesByItsLightness() {
        assertTrue(FeedDarkness.resolve(systemDark = false, hostDark = false, glass = true, tint = black))
        assertFalse(FeedDarkness.resolve(systemDark = true, hostDark = true, glass = true, tint = white))
    }

    @Test
    fun aTintWithoutGlassIsIgnored() {
        assertTrue(FeedDarkness.resolve(systemDark = false, hostDark = true, glass = false, tint = white))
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
