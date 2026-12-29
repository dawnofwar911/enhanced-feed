/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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

package dev.dawnofwar911.enhancedfeed.feed

import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf

/**
 * Fold Launcher: where the feed was, kept for the whole process so it outlives the panel's
 * composition, the panel view and even the launcher activity being recreated.
 *
 * The position is saved as the first visible card's KEY and its pixel offset, never an index, so
 * it still points at the same story if cards above it were removed. Coming back from a story,
 * or reopening the feed within [KEEP_MS] of closing it, restores it exactly; after longer the feed
 * starts at the top again with the freshest ranking.
 */
object FeedViewMemory {
    /** Reopened within this long of closing, the feed is where you left it. */
    const val KEEP_MS = 10 * 60_000L

    @Volatile var anchorKey: Any? = null
    @Volatile var anchorOffset = 0

    /** When the feed last closed ([SystemClock.elapsedRealtime]); 0 while it shows or never did. */
    @Volatile var closedAt = 0L

    /** How many story cards the list has revealed so far (cards beyond wait for their picture). */
    val revealed = mutableStateOf(0)

    fun noteClosed() {
        if (closedAt == 0L) closedAt = SystemClock.elapsedRealtime()
    }

    /** True once, when the feed opens after being closed for longer than [KEEP_MS]. */
    fun takeExpired(): Boolean {
        val at = closedAt
        closedAt = 0L
        return at > 0L && SystemClock.elapsedRealtime() - at > KEEP_MS
    }

    fun reset() {
        anchorKey = null
        anchorOffset = 0
        revealed.value = 0
    }
}
