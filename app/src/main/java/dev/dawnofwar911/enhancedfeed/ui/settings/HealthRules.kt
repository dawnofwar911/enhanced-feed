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
 * The settings health check (pure, HealthRulesTest): what is in the way of the feed working as set
 * up, each with a one-tap fix on the settings home.
 */
object HealthRules {
    enum class Issue {
        /** The home app can show Enhanced Feed as its -1 page (Origami, Lawnchair-based, Neo) but isn't. */
        LAUNCHER_NOT_CONNECTED,

        /** Glass is on over a live wallpaper, which needs the live wallpaper capture (Shizuku), and it is off. */
        LIVE_CAPTURE_OFF,

        /** The football pill is on with no team picked, so it shows nothing. */
        FOOTBALL_NO_TEAMS,

        /** The weather pill is on without location access. */
        LOCATION_MISSING,

        /** Sources that have failed to fetch several refreshes in a row. */
        SOURCES_FAILING,
    }

    data class Input(
        val homeKind: LauncherHosts.Kind,
        val launcherState: LauncherHosts.State,
        val glassOn: Boolean,
        /** A live wallpaper on this screen or the other one (a Fold's cover and inner screens). */
        val liveWallpaper: Boolean,
        val captureOn: Boolean,
        val footballOn: Boolean,
        val footballTeams: Int,
        val weatherOn: Boolean,
        val locationGranted: Boolean,
        val failingSources: List<String>,
    )

    private val CAPABLE = setOf(LauncherHosts.Kind.ORIGAMI, LauncherHosts.Kind.LAWNCHAIR, LauncherHosts.Kind.NEO)

    fun evaluate(input: Input): List<Issue> = buildList {
        if (input.homeKind in CAPABLE && input.launcherState == LauncherHosts.State.HOME_NOT_USING) add(Issue.LAUNCHER_NOT_CONNECTED)
        if (input.glassOn && input.liveWallpaper && !input.captureOn) add(Issue.LIVE_CAPTURE_OFF)
        if (input.footballOn && input.footballTeams == 0) add(Issue.FOOTBALL_NO_TEAMS)
        if (input.weatherOn && !input.locationGranted) add(Issue.LOCATION_MISSING)
        if (input.failingSources.isNotEmpty()) add(Issue.SOURCES_FAILING)
    }
}
