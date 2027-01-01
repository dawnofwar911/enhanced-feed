/*
 * Copyright (c) 2026 dawnofwar911 (Enhanced Feed)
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

package dev.dawnofwar911.enhancedfeed.blur

import dev.dawnofwar911.enhancedfeed.overlay.HostGlass
import dev.dawnofwar911.enhancedfeed.ui.FeedDarkness

/**
 * What the feed's glass is on the screen it is drawn on: the look (glass or Material, liquid,
 * the backdrop opacity) and, separately, what blurs behind it.
 *
 * The look comes only from settings: Enhanced Feed's own, overridden key by key by a launcher's
 * host glass. It never depends on which screen of a foldable the feed is on, so the "Background
 * opacity" setting applies identically folded and unfolded. What the screen decides is only the
 * [blur]: the compositor, the feed's blurred wallpaper copy, or, where neither works on this
 * screen (a live wallpaper on the inner screen without the Shizuku capture, on a device without
 * compositor blur), none, and then the scrim is a plain tint over the unblurred wallpaper, as in
 * battery saver.
 *
 * Before, glass also needed a way to blur on the current screen, so on such an inner screen the
 * feed fell back to opaque Material surfaces and ignored the opacity setting. Pure Kotlin, unit
 * tested on the JVM.
 */
data class EffectiveGlass(
    /** Glass look (scrim over the wallpaper) rather than opaque Material surfaces. */
    val glass: Boolean,
    val liquid: Boolean,
    /** The Glass & blur radius (dp), before the blur-behind minimum. */
    val radiusDp: Int,
    /** The backdrop opacity, 0..1: the host's when it sent one, else our "Background opacity". */
    val opacity: Float,
    /** True when the opacity is the host's (dev.dawnofwar911.glass.opacity), not our setting. */
    val opacityFromHost: Boolean,
    val blur: Blur,
    /**
     * The launcher's grain over the glass (host glass `texture`), or null. Like Origami's
     * GlassDrawable, the grain belongs to the blur: none while nothing blurs (glass off, or a plain
     * tint on this screen). Enhanced Feed has no grain setting of its own.
     */
    val grain: GlassGrainSpec? = null,
) {
    enum class Blur {
        /** Glass off: nothing blurs. */
        OFF,

        /** The window compositor can blur behind the feed. */
        COMPOSITOR,

        /** The feed's own blurred copy of the wallpaper (static, or live through Shizuku). */
        WALLPAPER_COPY,

        /** Glass on, but nothing can blur on this screen: a plain tint over the wallpaper. */
        PLAIN_TINT,
    }

    companion object {
        /**
         * @param ownEnabled Enhanced Feed's glass switch.
         * @param ownLiquid Enhanced Feed's liquid style.
         * @param ownRadiusDp Enhanced Feed's blur radius.
         * @param ownOpacityPercent Enhanced Feed's "Background opacity" (-1: default for the theme).
         * @param dark Whether the feed is drawn dark (the default opacity differs).
         * @param host The launcher's glass for this overlay session, or null.
         * @param compositorBlur Whether the compositor can blur on this screen now.
         * @param canCopyWallpaper Whether the feed can blur its own wallpaper copy on this screen.
         */
        fun resolve(
            ownEnabled: Boolean,
            ownLiquid: Boolean,
            ownRadiusDp: Int,
            ownOpacityPercent: Int,
            dark: Boolean,
            host: HostGlass?,
            compositorBlur: Boolean,
            canCopyWallpaper: Boolean,
        ): EffectiveGlass {
            val glass = host?.enabled ?: ownEnabled
            val hostOpacity = host?.opacity
            val blur = when {
                !glass -> Blur.OFF
                canCopyWallpaper -> Blur.WALLPAPER_COPY
                compositorBlur -> Blur.COMPOSITOR
                else -> Blur.PLAIN_TINT
            }
            return EffectiveGlass(
                glass = glass,
                liquid = host?.liquid ?: ownLiquid,
                radiusDp = host?.radiusDp ?: ownRadiusDp,
                opacity = hostOpacity ?: ownOpacity(ownOpacityPercent, dark),
                opacityFromHost = hostOpacity != null,
                blur = blur,
                grain = if (blur == Blur.WALLPAPER_COPY || blur == Blur.COMPOSITOR) host?.grain else null,
            )
        }

        /**
         * Whether the feed is drawn dark for [resolve]'s `dark`: the same [FeedDarkness] rule the
         * feed's theme, palette and the overlay's system bars use (the launcher's tint or theme
         * when it sends one, else the system's night mode), with glass decided as in [resolve].
         * So the default opacity follows Origami's theme when it overrides the system.
         */
        fun feedDark(systemDark: Boolean, host: HostGlass?, ownEnabled: Boolean): Boolean =
            FeedDarkness.resolve(systemDark, host?.dark, host?.enabled ?: ownEnabled, host?.tint)

        /** Our "Background opacity" setting (percent, or -1 for the theme's default) as 0..1. */
        fun ownOpacity(percent: Int, dark: Boolean): Float =
            (if (percent < 0) (if (dark) DEFAULT_OPACITY_DARK else DEFAULT_OPACITY_LIGHT) else percent.coerceIn(MIN_OPACITY, MAX_OPACITY)) / 100f

        // Kept here (pure) and used by FeedStore, so the feed and the tests share one rule.
        const val MIN_OPACITY = 30
        const val MAX_OPACITY = 90
        const val DEFAULT_OPACITY_DARK = 58
        const val DEFAULT_OPACITY_LIGHT = 65
    }
}
