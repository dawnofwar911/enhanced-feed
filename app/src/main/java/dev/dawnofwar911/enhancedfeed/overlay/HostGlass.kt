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
import dev.dawnofwar911.core.protocol.GlassKeys
import dev.dawnofwar911.enhancedfeed.blur.GlassGrainSpec
import dev.dawnofwar911.enhancedfeed.blur.GlassTexture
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
    /**
     * The host's effective light/dark theme (Origami 170+: its launcher theme setting, or the
     * system night mode when it follows the system). Null when absent: the system setting decides.
     */
    val dark: Boolean? = null,
    /**
     * The grain the host draws over its glass (v2 `texture`): "none", "film" or "paper", as sent
     * (trimmed, lower case). Null when absent (an older host): no grain, as before.
     */
    val texture: String? = null,
    /** The grain's strength, 0..1 (v2 `texture_intensity`), or null when absent. */
    val textureIntensity: Float? = null,
) {
    /**
     * The grain to draw: the host's texture at its intensity, or null when it sends none, "none",
     * an unknown texture or no strength. Enhanced Feed has no grain setting of its own.
     */
    val grain: GlassGrainSpec?
        get() {
            val t = GlassTexture.fromWire(texture) ?: return null
            val i = textureIntensity?.takeIf { it > 0f } ?: return null
            return GlassGrainSpec(t, i)
        }

    /** For diagnostics: only what the host sent. */
    fun describe(): String = buildList {
        add("v$version")
        enabled?.let { add("enabled=$it") }
        liquid?.let { add("style=${if (it) STYLE_LIQUID else STYLE_STANDARD}") }
        radiusDp?.let { add("radius=${it}dp") }
        opacity?.let { add("opacity=$it") }
        tint?.let { add("tint=#%08X".format(it)) }
        wallpaperCapture?.let { add("wallpaper_capture=$it") }
        dark?.let { add("dark=$it") }
        texture?.let { add("texture=$it") }
        textureIntensity?.let { add("texture_intensity=$it") }
    }.joinToString(" ")

    companion object {
        // Shared wire keys from origami-core v0.1.0 (core/, GlassKeys); values unchanged.
        const val KEY_VERSION = GlassKeys.KEY_VERSION
        const val KEY_ENABLED = GlassKeys.KEY_ENABLED
        const val KEY_STYLE = GlassKeys.KEY_STYLE
        const val KEY_RADIUS = GlassKeys.KEY_RADIUS
        const val KEY_OPACITY = GlassKeys.KEY_OPACITY
        const val KEY_TINT = GlassKeys.KEY_TINT
        const val KEY_WALLPAPER_CAPTURE = GlassKeys.KEY_WALLPAPER_CAPTURE
        const val KEY_DARK = GlassKeys.KEY_DARK

        // Glass texture (format v2). Same strings as origami-core GlassKeys.KEY_TEXTURE /
        // KEY_TEXTURE_INTENSITY / TEXTURE_* (origami-core PR #11); switch to GlassKeys when the
        // core pin is bumped to a release that has them.
        const val KEY_TEXTURE = "dev.dawnofwar911.glass.texture"
        const val KEY_TEXTURE_INTENSITY = "dev.dawnofwar911.glass.texture_intensity"
        const val TEXTURE_NONE = "none"

        const val STYLE_STANDARD = GlassKeys.STYLE_STANDARD
        const val STYLE_LIQUID = GlassKeys.STYLE_LIQUID

        /** The newest version this build understands. */
        const val VERSION = GlassKeys.VERSION

        private val KEYS = listOf(
            KEY_VERSION, KEY_ENABLED, KEY_STYLE, KEY_RADIUS, KEY_OPACITY, KEY_TINT, KEY_WALLPAPER_CAPTURE, KEY_DARK,
            KEY_TEXTURE, KEY_TEXTURE_INTENSITY,
        )

        /**
         * The host's glass from [bundle], or null when it sends none of the keys. A value of the
         * wrong type is ignored (that key falls back to our setting) rather than failing the attach.
         */
        fun from(bundle: Bundle?): HostGlass? {
            if (bundle == null) return null
            @Suppress("DEPRECATION")
            return fromValues { key -> if (bundle.containsKey(key)) runCatching { bundle.get(key) }.getOrNull() else ABSENT }
        }

        /** Marks a key the host didn't send, as opposed to one it sent as null. */
        internal val ABSENT = Any()

        /**
         * [from] without Android: [raw] gives each key's value, or [ABSENT] when the host didn't
         * send it. Kept pure so the parsing is unit tested on the JVM.
         */
        internal fun fromValues(raw: (String) -> Any?): HostGlass? {
            val values = KEYS.associateWith(raw)
            if (values.values.all { it === ABSENT }) return null
            fun v(key: String): Any? = values[key].takeUnless { it === ABSENT }
            val version = (v(KEY_VERSION) as? Number)?.toInt() ?: VERSION
            val style = (v(KEY_STYLE) as? String)?.trim()?.lowercase()
            return HostGlass(
                version = version,
                enabled = v(KEY_ENABLED) as? Boolean,
                liquid = when (style) {
                    STYLE_LIQUID, "liquid_glass" -> true
                    STYLE_STANDARD -> false
                    else -> null
                },
                radiusDp = (v(KEY_RADIUS) as? Number)?.toInt()?.coerceIn(0, 500),
                opacity = (v(KEY_OPACITY) as? Number)?.toFloat()?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f),
                tint = (v(KEY_TINT) as? Number)?.toInt()?.takeIf { it != 0 },
                wallpaperCapture = v(KEY_WALLPAPER_CAPTURE) as? Boolean,
                dark = v(KEY_DARK) as? Boolean,
                texture = (v(KEY_TEXTURE) as? String)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                textureIntensity = (v(KEY_TEXTURE_INTENSITY) as? Number)?.toFloat()?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f),
            )
        }

        /**
         * The windowAttached2 bundle as received, for diagnostics: each glass key with its type and
         * value (absent keys left out), then how many other keys there were.
         */
        fun describeRaw(bundle: Bundle?): String {
            if (bundle == null) return "no bundle (legacy windowAttached)"
            @Suppress("DEPRECATION")
            val glass = bundle.keySet().filter { it.startsWith(KEY_PREFIX) }.sorted().joinToString(" ") { key ->
                val v = runCatching { bundle.get(key) }.getOrNull()
                val shown = when (v) {
                    null -> "null"
                    is Int -> if (key == KEY_TINT) "#%08X".format(v) else v.toString()
                    is String -> "\"$v\""
                    else -> v.toString()
                }
                "${key.removePrefix(KEY_PREFIX)}=$shown:${v?.javaClass?.simpleName ?: "null"}"
            }
            val others = bundle.keySet().count { !it.startsWith(KEY_PREFIX) }
            return "${glass.ifEmpty { "no glass keys" }} (+$others other keys)"
        }

        private const val KEY_PREFIX = "dev.dawnofwar911.glass."

        private val _active = MutableStateFlow<HostGlass?>(null)

        /** The glass a launcher is sending now (null when none), for Feed settings' note. */
        val active: StateFlow<HostGlass?> = _active.asStateFlow()

        internal fun setActive(glass: HostGlass?) {
            _active.value = glass
        }
    }
}
