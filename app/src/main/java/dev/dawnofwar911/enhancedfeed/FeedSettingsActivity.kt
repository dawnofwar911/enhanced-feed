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

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.dawnofwar911.enhancedfeed.ui.FeedTheme
import dev.dawnofwar911.enhancedfeed.ui.settings.FeedSettingsScreen
import dev.dawnofwar911.enhancedfeed.ui.settings.GlanceFootballTeamsPreferences
import dev.dawnofwar911.enhancedfeed.ui.settings.InterestsScreen

/**
 * The feed's settings (Origami's "Feed sources & topics" page, plus its football teams picker), and
 * "Your interests" (feed learning v2), opened straight from "Why this story?" with [interestsIntent].
 */
class FeedSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FeedTheme(dark = isSystemInDarkTheme()) {
                var teams by rememberSaveable { mutableStateOf(false) }
                val direct = remember { intent?.getBooleanExtra(EXTRA_INTERESTS, false) == true }
                var interests by rememberSaveable { mutableStateOf(direct) }
                when {
                    teams -> {
                        BackHandler { teams = false }
                        GlanceFootballTeamsPreferences(onBack = { teams = false })
                    }
                    interests -> {
                        // Opened from the feed: back returns to the feed, not to settings.
                        val back: () -> Unit = {
                            if (direct) {
                                finish()
                            } else {
                                interests = false
                            }
                        }
                        BackHandler { back() }
                        InterestsScreen(onBack = back)
                    }
                    else -> FeedSettingsScreen(onBack = { finish() }, onFootballTeams = { teams = true }, onInterests = { interests = true })
                }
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

        /** Opens "Your interests" directly. */
        fun interestsIntent(context: Context): Intent =
            Intent(context, FeedSettingsActivity::class.java).putExtra(EXTRA_INTERESTS, true)
    }
}
