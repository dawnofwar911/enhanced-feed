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

import dev.dawnofwar911.enhancedfeed.feed.SourceHealth
import dev.dawnofwar911.enhancedfeed.ui.settings.HealthRules.Issue
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthRulesTest {
    private val ok = HealthRules.Input(
        homeKind = LauncherHosts.Kind.ORIGAMI,
        launcherState = LauncherHosts.State.USING,
        glassOn = true,
        liveWallpaper = false,
        captureOn = false,
        footballOn = true,
        footballTeams = 1,
        weatherOn = true,
        locationGranted = true,
        failingSources = emptyList(),
    )

    @Test
    fun nothingWrong() = assertEquals(emptyList<Issue>(), HealthRules.evaluate(ok))

    @Test
    fun launcherNotConnectedOnlyForCapableLaunchers() {
        for (kind in listOf(LauncherHosts.Kind.ORIGAMI, LauncherHosts.Kind.LAWNCHAIR, LauncherHosts.Kind.NEO)) {
            assertEquals(listOf(Issue.LAUNCHER_NOT_CONNECTED), HealthRules.evaluate(ok.copy(homeKind = kind, launcherState = LauncherHosts.State.HOME_NOT_USING)))
        }
        // One UI Home, other launchers, no home app: nothing to fix from here.
        for (kind in listOf(LauncherHosts.Kind.NO_THIRD_PARTY_FEED, LauncherHosts.Kind.OTHER, LauncherHosts.Kind.NONE)) {
            assertEquals(emptyList<Issue>(), HealthRules.evaluate(ok.copy(homeKind = kind, launcherState = LauncherHosts.State.HOME_NOT_USING)))
        }
    }

    @Test
    fun captureOnlyWhenGlassNeedsIt() {
        assertEquals(listOf(Issue.LIVE_CAPTURE_OFF), HealthRules.evaluate(ok.copy(liveWallpaper = true)))
        assertEquals(emptyList<Issue>(), HealthRules.evaluate(ok.copy(liveWallpaper = true, captureOn = true)))
        assertEquals(emptyList<Issue>(), HealthRules.evaluate(ok.copy(liveWallpaper = true, glassOn = false)))
    }

    @Test
    fun locationOnlyWhenWeatherIsOn() {
        assertEquals(listOf(Issue.LOCATION_MISSING), HealthRules.evaluate(ok.copy(locationGranted = false)))
        assertEquals(emptyList<Issue>(), HealthRules.evaluate(ok.copy(locationGranted = false, weatherOn = false)))
    }

    @Test
    fun footballWithNoTeamOnlyWhenThePillIsOn() {
        assertEquals(listOf(Issue.FOOTBALL_NO_TEAMS), HealthRules.evaluate(ok.copy(footballTeams = 0)))
        assertEquals(emptyList<Issue>(), HealthRules.evaluate(ok.copy(footballTeams = 0, footballOn = false)))
    }

    @Test
    fun everythingAtOnceInOrder() {
        val all = ok.copy(
            launcherState = LauncherHosts.State.HOME_NOT_USING,
            liveWallpaper = true,
            footballTeams = 0,
            locationGranted = false,
            failingSources = listOf("Some feed"),
        )
        assertEquals(
            listOf(Issue.LAUNCHER_NOT_CONNECTED, Issue.LIVE_CAPTURE_OFF, Issue.FOOTBALL_NO_TEAMS, Issue.LOCATION_MISSING, Issue.SOURCES_FAILING),
            HealthRules.evaluate(all),
        )
    }

    @Test
    fun sourcesFailInARowBeforeTheyCount() {
        val tried = listOf("a", "b", "c")
        var counts = SourceHealth.update(emptyMap(), tried, listOf("a"))
        assertEquals(mapOf("a" to 1), counts)
        assertEquals(emptyList<String>(), SourceHealth.failing(counts, tried))
        counts = SourceHealth.update(counts, tried, listOf("a", "b"))
        assertEquals(listOf("a"), SourceHealth.failing(counts, tried))
        // A refresh where every source failed is offline: it changes nothing.
        assertEquals(counts, SourceHealth.update(counts, tried, tried))
        // A success resets the count.
        counts = SourceHealth.update(counts, tried, listOf("b"))
        assertEquals(mapOf("b" to 2), counts)
        assertEquals(listOf("b"), SourceHealth.failing(counts, tried))
        // Switched-off sources don't count.
        assertEquals(emptyList<String>(), SourceHealth.failing(counts, listOf("a", "c")))
        // Nothing tried: nothing learned.
        assertEquals(counts, SourceHealth.update(counts, emptyList(), emptyList()))
    }

    @Test
    fun sourceHealthJson() {
        val counts = mapOf("rss:x" to 3, "gn:y" to 1)
        assertEquals(counts, SourceHealth.decode(SourceHealth.encode(counts)))
        assertEquals(emptyMap<String, Int>(), SourceHealth.decode("nope"))
        assertEquals(emptyMap<String, Int>(), SourceHealth.decode(null))
    }
}
