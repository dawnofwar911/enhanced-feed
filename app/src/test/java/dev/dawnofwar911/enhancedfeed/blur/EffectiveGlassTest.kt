package dev.dawnofwar911.enhancedfeed.blur

import dev.dawnofwar911.enhancedfeed.blur.EffectiveGlass.Blur
import dev.dawnofwar911.enhancedfeed.overlay.HostGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectiveGlassTest {

    private fun resolve(
        ownEnabled: Boolean = true,
        ownLiquid: Boolean = false,
        ownRadiusDp: Int = 40,
        ownOpacityPercent: Int = 45,
        dark: Boolean = true,
        host: HostGlass? = null,
        compositorBlur: Boolean = false,
        canCopyWallpaper: Boolean = false,
    ) = EffectiveGlass.resolve(ownEnabled, ownLiquid, ownRadiusDp, ownOpacityPercent, dark, host, compositorBlur, canCopyWallpaper)

    /** The look of [g] without what blurs behind it. */
    private fun look(g: EffectiveGlass) = listOf(g.glass, g.liquid, g.radiusDp, g.opacity, g.opacityFromHost)

    @Test
    fun `cover with a static copy and inner with a live wallpaper and nothing to blur look the same`() {
        // A Samsung foldable: no compositor blur; static wallpaper outside (copy works), live inside
        // without Enhanced Feed's Shizuku capture (no copy).
        val cover = resolve(canCopyWallpaper = true)
        val inner = resolve(canCopyWallpaper = false)
        assertEquals(look(cover), look(inner))
        assertTrue(inner.glass)
        assertEquals(0.45f, inner.opacity, 0.0001f)
        assertEquals(Blur.WALLPAPER_COPY, cover.blur)
        assertEquals(Blur.PLAIN_TINT, inner.blur)
    }

    @Test
    fun `glass setting on never falls back to Material because a screen can't blur`() {
        assertTrue(resolve(compositorBlur = false, canCopyWallpaper = false).glass)
    }

    @Test
    fun `same look with host glass on both screens`() {
        val host = HostGlass(version = 1, enabled = true, liquid = true, radiusDp = 24, wallpaperCapture = true, dark = true)
        val cover = resolve(host = host, canCopyWallpaper = true)
        val inner = resolve(host = host, canCopyWallpaper = false)
        assertEquals(look(cover), look(inner))
        assertTrue(inner.liquid)
        assertEquals(24, inner.radiusDp)
        // No host opacity (Origami sends none): our Background opacity applies.
        assertFalse(inner.opacityFromHost)
        assertEquals(0.45f, inner.opacity, 0.0001f)
    }

    @Test
    fun `host opacity overrides ours, absent host keys fall back to ours`() {
        val g = resolve(host = HostGlass(version = 1, opacity = 0.4f))
        assertTrue(g.opacityFromHost)
        assertEquals(0.4f, g.opacity, 0.0001f)
        assertTrue(g.glass)
        assertEquals(40, g.radiusDp)
        assertFalse(g.liquid)
    }

    @Test
    fun `host enabled false or our switch off is Material on every screen`() {
        assertFalse(resolve(host = HostGlass(version = 1, enabled = false), compositorBlur = true, canCopyWallpaper = true).glass)
        val off = resolve(ownEnabled = false, compositorBlur = true, canCopyWallpaper = true)
        assertFalse(off.glass)
        assertEquals(Blur.OFF, off.blur)
    }

    @Test
    fun `blur source prefers the copy, then the compositor, then a plain tint`() {
        assertEquals(Blur.WALLPAPER_COPY, resolve(compositorBlur = true, canCopyWallpaper = true).blur)
        assertEquals(Blur.COMPOSITOR, resolve(compositorBlur = true, canCopyWallpaper = false).blur)
        assertEquals(Blur.PLAIN_TINT, resolve(compositorBlur = false, canCopyWallpaper = false).blur)
    }

    @Test
    fun `own opacity default per theme and clamped`() {
        assertEquals(EffectiveGlass.DEFAULT_OPACITY_DARK / 100f, EffectiveGlass.ownOpacity(-1, dark = true), 0.0001f)
        assertEquals(EffectiveGlass.DEFAULT_OPACITY_LIGHT / 100f, EffectiveGlass.ownOpacity(-1, dark = false), 0.0001f)
        assertEquals(0.30f, EffectiveGlass.ownOpacity(5, dark = true), 0.0001f)
        assertEquals(0.90f, EffectiveGlass.ownOpacity(100, dark = true), 0.0001f)
        assertEquals(0.62f, EffectiveGlass.ownOpacity(62, dark = false), 0.0001f)
    }

    @Test
    fun `host dark overrides system light for the default opacity`() {
        // Origami's theme is dark while the system is light; Background opacity left at default.
        val host = HostGlass(version = 1, enabled = true, dark = true)
        val dark = EffectiveGlass.feedDark(systemDark = false, host = host, ownEnabled = true)
        assertTrue(dark)
        val g = resolve(ownOpacityPercent = -1, dark = dark, host = host)
        assertFalse(g.opacityFromHost)
        assertEquals(EffectiveGlass.DEFAULT_OPACITY_DARK / 100f, g.opacity, 0.0001f)
    }

    @Test
    fun `host light overrides system dark, no host follows the system`() {
        val host = HostGlass(version = 1, dark = false)
        assertFalse(EffectiveGlass.feedDark(systemDark = true, host = host, ownEnabled = true))
        assertTrue(EffectiveGlass.feedDark(systemDark = true, host = null, ownEnabled = true))
        assertFalse(EffectiveGlass.feedDark(systemDark = false, host = null, ownEnabled = false))
        val g = resolve(ownOpacityPercent = -1, dark = EffectiveGlass.feedDark(true, host, true), host = host)
        assertEquals(EffectiveGlass.DEFAULT_OPACITY_LIGHT / 100f, g.opacity, 0.0001f)
    }

    @Test
    fun `host tint with glass decides darkness over host theme`() {
        val white = 0xFFFFFFFF.toInt()
        val host = HostGlass(version = 1, enabled = true, tint = white, dark = true)
        assertFalse(EffectiveGlass.feedDark(systemDark = true, host = host, ownEnabled = true))
        // Host glass off: the tint doesn't apply, the host theme does.
        assertTrue(EffectiveGlass.feedDark(systemDark = false, host = host.copy(enabled = false), ownEnabled = true))
    }

    @Test
    fun `launcher grain is drawn only while something blurs`() {
        val host = HostGlass(version = 2, enabled = true, liquid = true, texture = "paper", textureIntensity = 0.2f)
        val paper = GlassGrainSpec(GlassTexture.PAPER, 0.2f)
        assertEquals(paper, resolve(host = host, canCopyWallpaper = true).grain)
        assertEquals(paper, resolve(host = host, compositorBlur = true).grain)
        // Plain tint (nothing can blur here) or glass off: no grain, as Origami's GlassDrawable.
        assertEquals(null, resolve(host = host).grain)
        assertEquals(null, resolve(host = host.copy(enabled = false), canCopyWallpaper = true).grain)
        // No host texture: none (Enhanced Feed has no grain setting of its own).
        assertEquals(null, resolve(canCopyWallpaper = true).grain)
    }
}
