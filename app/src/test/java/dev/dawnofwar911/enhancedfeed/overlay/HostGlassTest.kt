package dev.dawnofwar911.enhancedfeed.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HostGlassTest {

    /** Parses [values] as a windowAttached2 bundle holding exactly those keys. */
    private fun parse(values: Map<String, Any?>): HostGlass? =
        HostGlass.fromValues { key -> if (values.containsKey(key)) values[key] else HostGlass.ABSENT }

    @Test
    fun noGlassKeysIsNull() {
        assertNull(parse(emptyMap()))
        assertNull(parse(mapOf("layout_params" to "x", "client_options" to 3)))
    }

    @Test
    fun origamiBundleParsesEveryKey() {
        val glass = parse(
            mapOf(
                HostGlass.KEY_VERSION to 1,
                HostGlass.KEY_ENABLED to true,
                HostGlass.KEY_STYLE to "liquid",
                HostGlass.KEY_RADIUS to 32,
                HostGlass.KEY_OPACITY to 0.58f,
                HostGlass.KEY_TINT to 0,
                HostGlass.KEY_WALLPAPER_CAPTURE to false,
                HostGlass.KEY_DARK to true,
            ),
        )!!
        assertEquals(HostGlass(version = 1, enabled = true, liquid = true, radiusDp = 32, opacity = 0.58f, tint = null, wallpaperCapture = false, dark = true), glass)
    }

    @Test
    fun darkKey() {
        assertEquals(true, parse(mapOf(HostGlass.KEY_DARK to true))!!.dark)
        assertEquals(false, parse(mapOf(HostGlass.KEY_DARK to false))!!.dark)
        // Absent (Origami before 170): null, so the system setting decides.
        assertNull(parse(mapOf(HostGlass.KEY_ENABLED to true))!!.dark)
        // Wrong type: ignored, like every other key.
        assertNull(parse(mapOf(HostGlass.KEY_DARK to "true"))!!.dark)
        assertNull(parse(mapOf(HostGlass.KEY_DARK to 1))!!.dark)
    }

    @Test
    fun darkAloneIsAHostBundle() {
        val glass = parse(mapOf(HostGlass.KEY_DARK to false))
        assertNotNull(glass)
        assertEquals(HostGlass.VERSION, glass!!.version)
        assertNull(glass.enabled)
    }

    @Test
    fun styles() {
        assertEquals(true, parse(mapOf(HostGlass.KEY_STYLE to " Liquid "))!!.liquid)
        assertEquals(true, parse(mapOf(HostGlass.KEY_STYLE to "liquid_glass"))!!.liquid)
        assertEquals(false, parse(mapOf(HostGlass.KEY_STYLE to "standard"))!!.liquid)
        assertNull(parse(mapOf(HostGlass.KEY_STYLE to "frosted"))!!.liquid)
    }

    @Test
    fun valuesAreClampedAndWrongTypesIgnored() {
        val glass = parse(
            mapOf(
                HostGlass.KEY_RADIUS to 9_000,
                HostGlass.KEY_OPACITY to 1.7,
                HostGlass.KEY_ENABLED to "yes",
                HostGlass.KEY_VERSION to "2",
            ),
        )!!
        assertEquals(500, glass.radiusDp)
        assertEquals(1f, glass.opacity!!, 0f)
        assertNull(glass.enabled)
        assertEquals(HostGlass.VERSION, glass.version)
        assertNull(parse(mapOf(HostGlass.KEY_OPACITY to Float.NaN))!!.opacity)
        assertEquals(0, parse(mapOf(HostGlass.KEY_RADIUS to -4))!!.radiusDp)
    }

    @Test
    fun tintZeroIsOurDefault() {
        assertNull(parse(mapOf(HostGlass.KEY_TINT to 0))!!.tint)
        assertEquals(0xFF102030.toInt(), parse(mapOf(HostGlass.KEY_TINT to 0xFF102030.toInt()))!!.tint)
    }

    @Test
    fun aKeySentAsNullStillCountsAsAHostBundle() {
        val glass = parse(mapOf(HostGlass.KEY_TINT to null))
        assertNotNull(glass)
        assertNull(glass!!.tint)
    }

    @Test
    fun describeListsOnlyWhatWasSent() {
        assertEquals("v1", HostGlass(version = 1).describe())
        assertEquals(
            "v1 enabled=true style=liquid dark=false",
            HostGlass(version = 1, enabled = true, liquid = true, dark = false).describe(),
        )
    }

    @Test
    fun changedDarkMakesADifferentGlass() {
        // The overlay restyles live on re-attach when the parsed glass differs.
        val a = parse(mapOf(HostGlass.KEY_ENABLED to true, HostGlass.KEY_DARK to true))
        val b = parse(mapOf(HostGlass.KEY_ENABLED to true, HostGlass.KEY_DARK to false))
        assert(a != b)
    }

    @Test
    fun textureKeys() {
        val paper = parse(mapOf(HostGlass.KEY_STYLE to "liquid", HostGlass.KEY_TEXTURE to "paper", HostGlass.KEY_TEXTURE_INTENSITY to 0.2f))!!
        assertEquals("paper", paper.texture)
        assertEquals(0.2f, paper.textureIntensity!!, 0.0001f)
        assertEquals(dev.dawnofwar911.enhancedfeed.blur.GlassGrainSpec(dev.dawnofwar911.enhancedfeed.blur.GlassTexture.PAPER, 0.2f), paper.grain)
        // Texture off, unknown, no strength, or absent (an older launcher): no grain.
        assertNull(parse(mapOf(HostGlass.KEY_TEXTURE to "none", HostGlass.KEY_TEXTURE_INTENSITY to 0.2f))!!.grain)
        assertNull(parse(mapOf(HostGlass.KEY_TEXTURE to "washi", HostGlass.KEY_TEXTURE_INTENSITY to 0.2f))!!.grain)
        assertNull(parse(mapOf(HostGlass.KEY_TEXTURE to "paper"))!!.grain)
        assertNull(parse(mapOf(HostGlass.KEY_TEXTURE to "paper", HostGlass.KEY_TEXTURE_INTENSITY to 0f))!!.grain)
        assertNull(parse(mapOf(HostGlass.KEY_STYLE to "liquid"))!!.grain)
        // Intensity as any number, clamped; wrong types ignored.
        assertEquals(1f, parse(mapOf(HostGlass.KEY_TEXTURE to "film", HostGlass.KEY_TEXTURE_INTENSITY to 3.0))!!.textureIntensity!!, 0.0001f)
        assertNull(parse(mapOf(HostGlass.KEY_TEXTURE to 1))!!.texture)
        assertNull(parse(mapOf(HostGlass.KEY_TEXTURE_INTENSITY to "0.2"))!!.textureIntensity)
        // Texture keys alone are a host bundle.
        assertNotNull(parse(mapOf(HostGlass.KEY_TEXTURE to "none")))
    }
}
