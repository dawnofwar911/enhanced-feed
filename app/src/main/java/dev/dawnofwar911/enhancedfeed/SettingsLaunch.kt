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

package dev.dawnofwar911.enhancedfeed

import android.content.Intent

/**
 * How the feed starts its settings (docs/SETTINGS.md, "Opening and back"): every open from the
 * feed lands on the page it asks for (the three-dot menu's Settings on the settings home, Customise
 * on Your feed, ...), never on whatever page was last left open.
 *
 * Over the launcher's -1 page the settings are [OverlaySettingsActivity], in their own task
 * (taskAffinity ".overlaysettings"), started with FLAG_ACTIVITY_NEW_TASK. When that task was left
 * alive (Home pressed on a settings page rather than back, or the feed closed under it), a plain
 * NEW_TASK start only brought the old task to the front: Android compares intents without their
 * extras, so the new route was ignored and the settings came back on the page left open, e.g.
 * Look › Glass instead of the home. CLEAR_TASK replaces that task with a fresh activity started from
 * this intent, so its route (and a fresh back stack, no saved state) always wins.
 *
 * In the standalone reader the settings are [FeedSettingsActivity] on top of [FeedActivity] in the
 * app's task; CLEAR_TOP replaces an instance still in that task (opened from outside, e.g. the
 * update notification) instead of stacking a second one, without clearing the feed under it.
 * Pure Kotlin; the flags are compile-time constants (SettingsLaunchTest).
 */
object SettingsLaunch {
    fun flags(overlay: Boolean): Int =
        if (overlay) {
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        } else {
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
}
