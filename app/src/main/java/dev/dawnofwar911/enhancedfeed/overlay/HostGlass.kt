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

package dev.dawnofwar911.enhancedfeed.overlay

import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Glass settings a launcher (the host) sends in the windowAttached2 options Bundle, so the feed
 * looks like the launcher's own glass (Origami's Glass & blur). Every key is optional; a key the
 * host sends overrides Enhanced Feed's own setting for that overlay session, an absent key leaves
 * ours. See docs/LAUNCHER_INTEGRATION.md. The host re-sends windowAttached2 on the same window
 * when its settings change, and the overlay applies the new values live.
 */
data class HostGlass(
    val version: Int,
    val enabled: Boolean? = null,
    /** True for "liquid", false for "standard", null when absent or unknown. */
    val liquid: Boolean? = null,
    val radiusDp: Int? = null,
    /** Panel tint / scrim opacity, 0..1. */
    val opacity: Float? = null,
    /** ARGB; null when absent or 0 (our default tint). */
    val tint: Int? = null,
    /** True: the host can't blur through the compositor either; use the blurred wallpaper copy. */
    val wallpaperCapture: Boolean? = null,
) {
    /** For diagnostics: only what the host sent. */
    fun describe(): String = buildList {
        add("v$version")
        enabled?.let { add("enabled=$it") }
        liquid?.let { add("style=${if (it) STYLE_LIQUID else STYLE_STANDARD}") }
        radiusDp?.let { add("radius=${it}dp") }
        opacity?.let { add("opacity=$it") }
        tint?.let { add("tint=#%08X".format(it)) }
        wallpaperCapture?.let { add("wallpaper_capture=$it") }
    }.joinToString(" ")

    companion object {
        const val KEY_VERSION = "dev.dawnofwar911.glass.version"
        const val KEY_ENABLED = "dev.dawnofwar911.glass.enabled"
        const val KEY_STYLE = "dev.dawnofwar911.glass.style"
        const val KEY_RADIUS = "dev.dawnofwar911.glass.radius"
        const val KEY_OPACITY = "dev.dawnofwar911.glass.opacity"
        const val KEY_TINT = "dev.dawnofwar911.glass.tint"
        const val KEY_WALLPAPER_CAPTURE = "dev.dawnofwar911.glass.wallpaper_capture"

        const val STYLE_STANDARD = "standard"
        const val STYLE_LIQUID = "liquid"

        /** The newest version this build understands. */
        const val VERSION = 1

        private val KEYS = listOf(KEY_VERSION, KEY_ENABLED, KEY_STYLE, KEY_RADIUS, KEY_OPACITY, KEY_TINT, KEY_WALLPAPER_CAPTURE)

        /**
         * The host's glass from [bundle], or null when it sends none of the keys. A value of the
         * wrong type is ignored (that key falls back to our setting) rather than failing the attach.
         */
        fun from(bundle: Bundle?): HostGlass? {
            if (bundle == null || KEYS.none { bundle.containsKey(it) }) return null
            @Suppress("DEPRECATION")
            fun raw(key: String): Any? = if (bundle.containsKey(key)) runCatching { bundle.get(key) }.getOrNull() else null
            val version = (raw(KEY_VERSION) as? Number)?.toInt() ?: VERSION
            val style = (raw(KEY_STYLE) as? String)?.trim()?.lowercase()
            return HostGlass(
                version = version,
                enabled = raw(KEY_ENABLED) as? Boolean,
                liquid = when (style) {
                    STYLE_LIQUID, "liquid_glass" -> true
                    STYLE_STANDARD -> false
                    else -> null
                },
                radiusDp = (raw(KEY_RADIUS) as? Number)?.toInt()?.coerceIn(0, 500),
                opacity = (raw(KEY_OPACITY) as? Number)?.toFloat()?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f),
                tint = (raw(KEY_TINT) as? Number)?.toInt()?.takeIf { it != 0 },
                wallpaperCapture = raw(KEY_WALLPAPER_CAPTURE) as? Boolean,
            )
        }

        private val _active = MutableStateFlow<HostGlass?>(null)

        /** The glass a launcher is sending now (null when none), for Feed settings' note. */
        val active: StateFlow<HostGlass?> = _active.asStateFlow()

        internal fun setActive(glass: HostGlass?) {
            _active.value = glass
        }
    }
}
