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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.dawnofwar911.enhancedfeed.setup.WhatsNewAfterUpdate
import dev.dawnofwar911.enhancedfeed.ui.FeedTheme
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsApp
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsDeepLinks
import dev.dawnofwar911.enhancedfeed.ui.settings.MutedWordsPrefill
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
        if (savedInstanceState == null) intent?.getStringExtra(EXTRA_MUTE_TITLE)?.let { MutedWordsPrefill.title = it }
        start = startOf(intent)
        launch = savedInstanceState?.getInt(STATE_LAUNCH) ?: 0
        // The update notification opens About and downloads and installs the new build.
        if (savedInstanceState == null && intent?.getBooleanExtra(UpdateLinks.EXTRA_INSTALL_UPDATE, false) == true) {
            AppUpdater.get(this).downloadAndInstall()
        }
        setContent {
            FeedTheme(dark = isSystemInDarkTheme()) {
                // A page other than home is a deep link: it is the root, so back returns to the feed.
                // A new launch ([onNewIntent]) starts over: fresh back stack, no saved pages.
                key(launch) { SettingsApp(start = start, onExit = { finish() }) }
                // Once after an update, if the reader didn't show it first.
                WhatsNewAfterUpdate()
            }
        }
    }

    /**
     * Re-applies the window's attributes once the window is attached, so the system sends the back
     * gesture's progress to the settings' predictive back. On Android 15+ enableEdgeToEdge() changes
     * the window's layout attributes in place before the window is attached and never re-applies
     * them; on some Android 17 builds the system then sends only the start and the end of a back
     * gesture, with no progress in between (the page didn't shrink, it only faded once you let go).
     */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        window.decorView.post {
            if (!isDestroyed && window.decorView.isAttachedToWindow) {
                runCatching { windowManager.updateViewLayout(window.decorView, window.attributes) }
            }
        }
    }

    /** Where this launch opens; replaced by [onNewIntent]. */
    private var start by mutableStateOf(SettingsRoute.HOME)

    /** Bumped by [onNewIntent]: a new launch, so [SettingsApp] starts over at [start]. */
    private var launch by mutableIntStateOf(0)

    /**
     * Starts are sent with [SettingsLaunch.flags], which always make a fresh activity; should an
     * intent still reach this one (a launcher or ROM reusing it), open its page from scratch rather
     * than keeping the pages left open.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_MUTE_TITLE)?.let { MutedWordsPrefill.title = it }
        start = startOf(intent)
        launch++
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_LAUNCH, launch)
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
        private const val EXTRA_MUTE_TITLE = "mute_title"
        private const val STATE_LAUNCH = "settings_launch"

        private fun startOf(intent: Intent?): SettingsRoute =
            SettingsRoute.fromName(intent?.getStringExtra(EXTRA_ROUTE))
                ?: if (intent?.getBooleanExtra(EXTRA_INTERESTS, false) == true) SettingsRoute.YOUR_INTERESTS else SettingsRoute.HOME

        /** A story's "Mute words…": Muted words on their own with the story's names offered. */
        fun muteWordsIntent(context: Context, title: String, overlay: Boolean = false): Intent =
            intent(context, overlay, SettingsDeepLinks.MUTE_WORDS).putExtra(EXTRA_MUTE_TITLE, title.take(500))

        /** Opens "Your interests" on its own, back returns to the feed (over the -1 page with [overlay]). */
        fun interestsIntent(context: Context, overlay: Boolean = false): Intent =
            intent(context, overlay, SettingsDeepLinks.WHY_THIS_STORY).putExtra(EXTRA_INTERESTS, true)

        /**
         * Opens the settings at [route] (by default "Your feed", where Customise lands):
         * [OverlaySettingsActivity] from the launcher's -1 page, else this. A route other than
         * [SettingsRoute.HOME] opens on its own (no home behind it), so back returns to the feed.
         * Always a fresh settings activity at [route] ([SettingsLaunch]), never the pages left open
         * last time: the three-dot menu's Settings always lands on the home.
         */
        fun intent(context: Context, overlay: Boolean = false, route: SettingsRoute = SettingsDeepLinks.CUSTOMISE): Intent =
            Intent(context, if (overlay) OverlaySettingsActivity::class.java else FeedSettingsActivity::class.java)
                .putExtra(EXTRA_ROUTE, route.name)
                .addFlags(SettingsLaunch.flags(overlay))
    }
}
