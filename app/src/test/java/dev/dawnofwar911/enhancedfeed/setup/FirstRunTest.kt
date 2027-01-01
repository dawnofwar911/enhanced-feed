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
package dev.dawnofwar911.enhancedfeed.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstRunTest {
    private val installed = 1_000_000L

    @Test
    fun freshInstallGetsTheSetup() {
        val state = FirstRun.decide(stored = null, hasFeedData = false, firstInstallTime = installed, lastUpdateTime = installed)
        assertEquals(FirstRun.State.PENDING, state)
        assertTrue(FirstRun.shouldShow(state))
    }

    @Test
    fun existingUsersNeverSeeItAutomatically() {
        // Feed data already on the device.
        assertEquals(FirstRun.State.EXISTING, FirstRun.decide(null, hasFeedData = true, firstInstallTime = installed, lastUpdateTime = installed))
        // Updated in place, even without feed data (installed, never opened, then updated).
        assertEquals(FirstRun.State.EXISTING, FirstRun.decide(null, hasFeedData = false, firstInstallTime = installed, lastUpdateTime = installed + 86_400_000L))
        assertFalse(FirstRun.shouldShow(FirstRun.State.EXISTING))
    }

    @Test
    fun theStoredDecisionWins() {
        assertEquals(FirstRun.State.DONE, FirstRun.decide("done", hasFeedData = false, firstInstallTime = installed, lastUpdateTime = installed))
        assertEquals(FirstRun.State.PENDING, FirstRun.decide("pending", hasFeedData = true, firstInstallTime = installed, lastUpdateTime = installed + 99_999L))
        assertFalse(FirstRun.shouldShow(FirstRun.State.DONE))
        // An unknown stored value is decided again.
        assertEquals(FirstRun.State.PENDING, FirstRun.decide("weird", false, installed, installed))
    }

    @Test
    fun clockSlackAndUnknownTimes() {
        assertEquals(FirstRun.State.PENDING, FirstRun.decide(null, false, installed, installed + FirstRun.UPDATE_SLACK_MS))
        assertEquals(FirstRun.State.PENDING, FirstRun.decide(null, false, 0L, 0L))
    }

    @Test
    fun whatsNewShowsOnceAfterAnUpdateOnly() {
        // A fresh install starts at its own build: no sheet.
        val fresh = WhatsNewGate.initialLastSeen(FirstRun.State.PENDING, 120)
        assertFalse(WhatsNewGate.shouldShow(true, fresh, 120))
        // An install from before What's new existed sees this update's notes once.
        val existing = WhatsNewGate.initialLastSeen(FirstRun.State.EXISTING, 120)
        assertTrue(WhatsNewGate.shouldShow(true, existing, 120))
        // The next update after notes for 120 were shown.
        assertTrue(WhatsNewGate.shouldShow(true, 120, 125))
        assertFalse(WhatsNewGate.shouldShow(true, 125, 125))
        // Switched off, or a local build (0): never.
        assertFalse(WhatsNewGate.shouldShow(false, 120, 125))
        assertFalse(WhatsNewGate.shouldShow(true, 0, 0))
    }

    @Test
    fun releaseNotesItems() {
        val body = """Build 112 from abc1234. Download the APK on your phone and install it over the previous build.

## What's new
- Saved stories, reading comfort, accessibility and haptics (#5)
- First-run setup, health check, what's new (#6)
*  Direct fix
-
"""
        assertEquals(
            listOf("Saved stories, reading comfort, accessibility and haptics (#5)", "First-run setup, health check, what's new (#6)", "Direct fix"),
            ReleaseNotes.items(body),
        )
        val old = "Build 106 from 15b641b. Download the APK on your phone and install it over the previous build."
        assertEquals(emptyList<String>(), ReleaseNotes.items(old))
        assertEquals(old, ReleaseNotes.text(old))
        assertEquals(emptyList<String>(), ReleaseNotes.items(null))
    }

    @Test
    fun afterANightlyUpdateOnlyTheUpdatesSheetShows() {
        val nightly = dev.dawnofwar911.enhancedfeed.update.UpdateVersion.BuildId(195, "f2d838b")
        // Nightly 193 -> 195 with an old stable's notes remembered: the commits, never the notes sheet.
        assertEquals(AfterUpdate.Sheet.CHANGES, AfterUpdate.decide(true, false, 192, nightly, "1.1.0"))
        assertEquals(AfterUpdate.Sheet.CHANGES, AfterUpdate.decide(true, false, 193, nightly, null))
        // Seen already, switched off, or first-run setup still to do: nothing.
        assertEquals(AfterUpdate.Sheet.NONE, AfterUpdate.decide(true, false, 195, nightly, null))
        assertEquals(AfterUpdate.Sheet.NONE, AfterUpdate.decide(false, false, 193, nightly, null))
        assertEquals(AfterUpdate.Sheet.NONE, AfterUpdate.decide(true, true, 193, nightly, null))
    }

    @Test
    fun theNotesSheetIsOnlyForANewStableRelease() {
        val stable = dev.dawnofwar911.enhancedfeed.update.UpdateVersion.BuildId(200, "", "1.2.0")
        assertEquals(AfterUpdate.Sheet.NOTES, AfterUpdate.decide(true, false, 195, stable, "1.1.1"))
        assertEquals(AfterUpdate.Sheet.NOTES, AfterUpdate.decide(true, false, 195, stable, null))
        // Its notes were shown already (same version): nothing again.
        assertEquals(AfterUpdate.Sheet.NONE, AfterUpdate.decide(true, false, 195, stable, "1.2.0"))
        // A local build (0) never shows anything.
        assertEquals(AfterUpdate.Sheet.NONE, AfterUpdate.decide(true, false, 0, dev.dawnofwar911.enhancedfeed.update.UpdateVersion.BuildId(0, ""), null))
    }
}
