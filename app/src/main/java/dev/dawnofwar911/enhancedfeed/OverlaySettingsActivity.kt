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

import android.app.Activity
import android.os.Build
import android.os.Bundle

/**
 * [FeedSettingsActivity] as opened from the launcher's -1 page (Customise, Feed sources & topics,
 * Why this story > Your interests).
 *
 * An opaque activity hides the launcher, and with it the feed's window, which is a child window
 * of the launcher's activity. Coming back then is the system's return-to-home transition: the
 * launcher (on One UI, a third-party home can't animate it itself) appears from transparent and
 * zooms in, so the wallpaper showed on its own for a frame and then the whole feed faded and
 * scaled back in. This window is translucent instead (its Compose content still paints an opaque
 * background), so the launcher never stops being visible: the feed stays exactly where it was,
 * scroll position included, and back only takes this window away.
 *
 * Its own task affinity keeps it out of the task of [FeedActivity] (the standalone app), which a
 * FLAG_ACTIVITY_NEW_TASK start would otherwise join, so back can't land in the app instead of on
 * the launcher. Started from [FeedActivity] the opaque [FeedSettingsActivity] is still used.
 */
class OverlaySettingsActivity : FeedSettingsActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // The theme's window animations, for every route in and out (task or activity).
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, R.anim.overlay_settings_enter, R.anim.overlay_settings_hold)
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.overlay_settings_hold, R.anim.overlay_settings_exit)
        }
        super.onCreate(savedInstanceState)
    }
}
