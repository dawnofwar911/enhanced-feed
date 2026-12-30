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

import dev.dawnofwar911.enhancedfeed.update.AppUpdater
import dev.dawnofwar911.enhancedfeed.update.UpdateLinks
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import dev.dawnofwar911.enhancedfeed.setup.WhatsNewAfterUpdate
import dev.dawnofwar911.enhancedfeed.ui.FeedTheme
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsApp
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute

/**
 * Enhanced Feed's settings ([SettingsApp]: a home page of categories, Origami's design). The feed's
 * Customise opens "Your feed" ([intent]) and "Why this story?" opens "Your interests"
 * ([interestsIntent]), each on its own, so back returns to the feed; the three-dot menu's Settings
 * opens the settings home. Opened from the launcher's -1 page it is
 * [OverlaySettingsActivity] instead, the same screens in a translucent window, so the launcher and
 * the feed stay on screen underneath.
 */
open class FeedSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val start = SettingsRoute.fromName(intent?.getStringExtra(EXTRA_ROUTE))
            ?: if (intent?.getBooleanExtra(EXTRA_INTERESTS, false) == true) SettingsRoute.YOUR_INTERESTS else SettingsRoute.HOME
        // The update notification opens About and downloads and installs the new build.
        if (savedInstanceState == null && intent?.getBooleanExtra(UpdateLinks.EXTRA_INSTALL_UPDATE, false) == true) {
            AppUpdater.get(this).downloadAndInstall()
        }
        setContent {
            FeedTheme(dark = isSystemInDarkTheme()) {
                // A page other than home is a deep link: it is the root, so back returns to the feed.
                SettingsApp(start = start, onExit = { finish() })
                // Once after an update, if the reader didn't show it first.
                WhatsNewAfterUpdate()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Access and permissions are granted in the system's own screens: re-read them.
        resumes.value++
    }

    companion object {
        /** Bumped on every resume, so settings re-check access, permissions and Shizuku. */
        val resumes = kotlinx.coroutines.flow.MutableStateFlow(0)

        private const val EXTRA_INTERESTS = "interests"
        private const val EXTRA_ROUTE = "route"

        /** Opens "Your interests" on its own, back returns to the feed (over the -1 page with [overlay]). */
        fun interestsIntent(context: Context, overlay: Boolean = false): Intent =
            intent(context, overlay, SettingsRoute.YOUR_INTERESTS).putExtra(EXTRA_INTERESTS, true)

        /**
         * Opens the settings at [route] (by default "Your feed", where Customise lands):
         * [OverlaySettingsActivity] from the launcher's -1 page, else this. A route other than
         * [SettingsRoute.HOME] opens on its own (no home behind it), so back returns to the feed.
         */
        fun intent(context: Context, overlay: Boolean = false, route: SettingsRoute = SettingsRoute.YOUR_FEED): Intent =
            Intent(context, if (overlay) OverlaySettingsActivity::class.java else FeedSettingsActivity::class.java)
                .putExtra(EXTRA_ROUTE, route.name)
    }
}
