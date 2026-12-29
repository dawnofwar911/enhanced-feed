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

/**
 * Whether an activity start from the overlay was dropped by Android's background activity launch
 * rules. That can't be read back, so it is inferred from what the start did to the launcher and to
 * the feed's window a moment later. Pure Kotlin, unit tested on the JVM.
 *
 * A start that worked shows up as at least one of:
 * - the launcher paused (a full-screen activity in front of it),
 * - the feed's window lost focus (the activity took it; this is the signal on a foldable's
 *   split screen or pop-up view, where the launcher stays resumed beside the new activity),
 * - for our own activities (Feed settings), a running task of ours with that activity on top.
 *
 * Only with none of them is the start reported as blocked. Without focus to watch (the feed's
 * window didn't have it when the start was sent), the launcher pause is the only signal, as before.
 */
internal object LaunchCheck {

    /** What was true when the start was sent. */
    data class Before(val launcherPauses: Int, val focusLosses: Int, val hadFocus: Boolean)

    /** What is true at the check. */
    data class After(
        val attached: Boolean,
        val launcherResumed: Boolean,
        val launcherPauses: Int,
        val focusLosses: Int,
        val hasFocus: Boolean,
        val ownActivityRunning: Boolean,
    )

    fun blocked(before: Before, after: After): Boolean {
        // The feed went away meanwhile (detached, launcher recreated): nothing to tell.
        if (!after.attached) return false
        if (after.ownActivityRunning) return false
        if (!after.launcherResumed || after.launcherPauses != before.launcherPauses) return false
        if (before.hadFocus && (after.focusLosses != before.focusLosses || !after.hasFocus)) return false
        return true
    }
}
