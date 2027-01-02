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

package dev.dawnofwar911.enhancedfeed.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * The fill of the top strip's pills (scores, races, weather, Saved). The feed's other glass
 * surfaces are see-through: a faint tint over the scrim, with the blurred wallpaper showing
 * through. A card only moves up and down with the page, but a pill slides sideways over the
 * wallpaper, so its shade changed as it passed the light and dark patches behind it. A pill is
 * drawn with one solid colour instead: the pill's own tint over the scrim over [TYPICAL_BACKDROP],
 * which is how the see-through pill looks over a usual blurred wallpaper, so it keeps the same tone
 * and never changes while it slides. The liquid glass layers and the launcher's grain are still
 * drawn over it, tied to the pill.
 */
internal object StripPillFill {
    /** What a blurred wallpaper usually averages out to; the palette's "typical" page uses it too. */
    val TYPICAL_BACKDROP = Color(0xFF808080)

    /**
     * The pill's solid fill: [fill] (the palette's pill tint) over [scrim] over [TYPICAL_BACKDROP]
     * with glass, or over [page] without it (a Material container, already solid).
     */
    fun steady(fill: Color, scrim: Color?, page: Color): Color =
        fill.compositeOver(scrim?.compositeOver(TYPICAL_BACKDROP) ?: page)
}
