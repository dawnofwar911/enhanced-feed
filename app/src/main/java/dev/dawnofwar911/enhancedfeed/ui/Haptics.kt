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
package dev.dawnofwar911.enhancedfeed.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import dev.dawnofwar911.enhancedfeed.feed.FeedStore

/**
 * Touch feedback for switches, pills and chips (Settings › Look › Vibrate on taps). Uses the view's
 * haptics, so the system's own "touch feedback" setting still applies on top.
 */
class FeedHaptics(private val view: View, private val enabled: Boolean) {
    /** A switch or toggle changed to [on]. */
    fun toggle(on: Boolean) {
        if (!enabled) return
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(constant)
    }

    /** A pill or chip was tapped. */
    fun tap() {
        if (!enabled) return
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }
}

@Composable
fun rememberFeedHaptics(): FeedHaptics {
    val view = LocalView.current
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val enabled by store.haptics.collectAsState()
    return remember(view, enabled) { FeedHaptics(view, enabled) }
}
