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
package dev.dawnofwar911.enhancedfeed.ui

import dev.dawnofwar911.enhancedfeed.ui.settings.LauncherHosts
import dev.dawnofwar911.enhancedfeed.ui.settings.LauncherHosts.Kind
import dev.dawnofwar911.enhancedfeed.ui.settings.LauncherHosts.Setup
import dev.dawnofwar911.enhancedfeed.ui.settings.LauncherHosts.State
import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherHostsTest {
    @Test
    fun classifiesKnownLaunchers() {
        assertEquals(Kind.ORIGAMI, LauncherHosts.classify("dev.dawnofwar911.foldlauncher"))
        assertEquals(Kind.ORIGAMI, LauncherHosts.classify("dev.dawnofwar911.foldlauncher.debug"))
        assertEquals(Kind.LAWNCHAIR, LauncherHosts.classify("app.lawnchair"))
        assertEquals(Kind.LAWNCHAIR, LauncherHosts.classify("app.lawnchair.nightly"))
        assertEquals(Kind.LAWNCHAIR, LauncherHosts.classify("app.lawnchair.play"))
        assertEquals(Kind.NEO, LauncherHosts.classify("com.saggitt.omega"))
        assertEquals(Kind.NO_THIRD_PARTY_FEED, LauncherHosts.classify("com.sec.android.app.launcher"))
        assertEquals(Kind.NO_THIRD_PARTY_FEED, LauncherHosts.classify("com.google.android.apps.nexuslauncher"))
        assertEquals(Kind.OTHER, LauncherHosts.classify("com.teslacoilsw.launcher"))
        assertEquals(Kind.NONE, LauncherHosts.classify(null))
        assertEquals(Kind.NONE, LauncherHosts.classify("android"))
        // a prefix only matches whole package segments
        assertEquals(Kind.OTHER, LauncherHosts.classify("app.lawnchairfork"))
    }

    @Test
    fun stateComparesHomeWithTheLastBoundLauncher() {
        assertEquals(State.USING, LauncherHosts.state("dev.dawnofwar911.foldlauncher", "dev.dawnofwar911.foldlauncher"))
        assertEquals(State.HOME_NOT_USING, LauncherHosts.state("com.sec.android.app.launcher", "dev.dawnofwar911.foldlauncher"))
        assertEquals(State.HOME_NOT_USING, LauncherHosts.state("app.lawnchair", null))
        assertEquals(State.USING, LauncherHosts.state(null, "app.lawnchair"))
        assertEquals(State.USING, LauncherHosts.state(null, null))
    }

    @Test
    fun setupShowsTheHomeAppsStepsFirst() {
        assertEquals(Setup.ORIGAMI, LauncherHosts.primarySetup(Kind.ORIGAMI))
        // Lawnchair gets its own steps: its picker hides providers off its whitelist (app.lawnchair.FeedBridge).
        assertEquals(Setup.LAWNCHAIR, LauncherHosts.primarySetup(Kind.LAWNCHAIR))
        assertEquals(Setup.PICKER, LauncherHosts.primarySetup(Kind.NEO))
        assertEquals(Setup.BRIDGE, LauncherHosts.primarySetup(Kind.OTHER))
        assertEquals(Setup.BRIDGE, LauncherHosts.primarySetup(Kind.NO_THIRD_PARTY_FEED))
        assertEquals(listOf(Setup.LAWNCHAIR, Setup.PICKER, Setup.BRIDGE), LauncherHosts.otherSetups(Kind.ORIGAMI))
        assertEquals(listOf(Setup.ORIGAMI, Setup.LAWNCHAIR, Setup.BRIDGE), LauncherHosts.otherSetups(Kind.NEO))
        assertEquals(listOf(Setup.ORIGAMI, Setup.PICKER, Setup.BRIDGE), LauncherHosts.otherSetups(Kind.LAWNCHAIR))
    }
}
