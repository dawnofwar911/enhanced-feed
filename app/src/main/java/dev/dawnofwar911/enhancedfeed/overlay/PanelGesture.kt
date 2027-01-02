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

import kotlin.math.abs

/**
 * What one touch gesture on the feed panel is, decided once, the first time the finger leaves the
 * slop circle ([FeedPanelView] routes every event by it).
 *
 * - [UNDECIDED] (down outside the pill row): a deliberate, mostly horizontal swipe towards closing
 *   is [CLOSE]; anything else is [SCROLL].
 * - [STRIP] (down on the pill row): decided per axis, as Compose decides between the row and the
 *   story list: the row claims the drag once the horizontal movement reaches the slop, the list once
 *   the vertical one does, the row first when both do on the same event. Horizontal is
 *   [STRIP_SWIPE], which belongs to the pills alone: its release velocity never starts the story
 *   list's fling (the row's fling reaches the list's fling behaviour with no vertical velocity of
 *   its own, and the finger's small vertical drift used to be flung in instead: in a phone
 *   recording of 2 Jan 2027 the page jumped about 20 px on each pill swipe). Vertical is an ordinary [SCROLL].
 */
internal enum class PanelGesture {
    NONE,
    UNDECIDED,
    STRIP,
    STRIP_SWIPE,
    SCROLL,
    CLOSE,
    ;

    /** Whether this gesture's release velocity may start the story list's fling. */
    val flingsList: Boolean get() = this != STRIP_SWIPE && this != CLOSE

    companion object {
        /**
         * The gesture after the finger moved [dx], [dy] (px) from where it went down, with [slop]
         * the touch slop; [current] when it is already decided or still inside the slop.
         */
        fun decide(current: PanelGesture, dx: Float, dy: Float, slop: Float, rtl: Boolean): PanelGesture = when (current) {
            UNDECIDED -> when {
                dx * dx + dy * dy <= slop * slop -> UNDECIDED
                (if (rtl) dx > 0 else dx < 0) && abs(dx) > slop * 0.75f && abs(dx) > abs(dy) * 1.5f -> CLOSE
                else -> SCROLL
            }
            STRIP -> when {
                abs(dx) >= slop -> STRIP_SWIPE
                abs(dy) >= slop -> SCROLL
                else -> STRIP
            }
            else -> current
        }
    }
}
