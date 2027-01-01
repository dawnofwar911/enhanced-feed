/*
 * Copyright (C) 2026 dawnofwar911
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
package dev.dawnofwar911.enhancedfeed.ui.settings

/**
 * Taps on About & troubleshooting › Version, counted towards showing Developer options, the way
 * Android's build number works: [needed] taps, each within [gapMs] of the one before (a slower tap
 * starts the count again). Pure Kotlin, unit tested on the JVM (VersionTapsTest).
 */
class VersionTaps(private val needed: Int = DEFAULT_NEEDED, private val gapMs: Long = DEFAULT_GAP_MS) {
    private var count = 0
    private var lastAt = Long.MIN_VALUE

    /** Counts a tap at [now] (ms) and returns the taps still needed; 0 when this tap was the last. */
    fun tap(now: Long): Int {
        count = if (lastAt != Long.MIN_VALUE && now - lastAt in 0..gapMs) count + 1 else 1
        lastAt = now
        val left = (needed - count).coerceAtLeast(0)
        if (left == 0) count = 0
        return left
    }

    /** Starts the count again from nothing (Developer options hidden again). */
    fun reset() {
        count = 0
        lastAt = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_NEEDED = 7
        const val DEFAULT_GAP_MS = 1_500L

        /** Whether [left] taps to go is worth a "n taps away" hint (the last few, as Android does). */
        fun hint(left: Int): Boolean = left in 1..3
    }
}
