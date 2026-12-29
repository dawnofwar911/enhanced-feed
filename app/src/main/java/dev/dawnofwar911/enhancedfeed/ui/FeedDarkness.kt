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

import kotlin.math.pow

/**
 * Whether the feed is drawn dark. One rule for everything that depends on it, so the Material
 * theme (popups, menus, snackbars), the feed palette and the overlay's status/navigation bar icons
 * always agree. Pure Kotlin, unit tested on the JVM.
 */
object FeedDarkness {

    /**
     * - With glass and a launcher tint, the tint's own lightness decides, so text on it stays
     *   readable (a dark tint gets light text).
     * - Otherwise the launcher's theme ([hostDark], dev.dawnofwar911.glass.dark) when it sent one,
     *   else the system's night mode ([systemDark]).
     */
    fun resolve(systemDark: Boolean, hostDark: Boolean?, glass: Boolean, tint: Int?): Boolean =
        if (glass && tint != null) luminance(tint) < 0.5f else hostDark ?: systemDark

    /** Relative luminance (0..1) of an sRGB ARGB colour, alpha ignored; as Compose's Color.luminance. */
    fun luminance(argb: Int): Float {
        fun channel(shift: Int): Double {
            val c = ((argb ushr shift) and 0xFF) / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return (0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)).toFloat().coerceIn(0f, 1f)
    }
}
