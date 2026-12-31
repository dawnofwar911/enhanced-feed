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
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsDeepLinks
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsStack
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three-dot menu's Settings always opens the settings home (docs/SETTINGS.md, "Opening and
 * back"), never the page left open last time: the -1 page's settings task is replaced rather than
 * brought back, and every launch starts a fresh back stack at its route.
 */
class SettingsLaunchTest {

    private fun has(flags: Int, flag: Int) = flags and flag == flag

    @Test
    fun overlay_replacesALeftoverSettingsTask() {
        val flags = SettingsLaunch.flags(overlay = true)
        // A bare NEW_TASK only brings an existing ".overlaysettings" task to the front on the page
        // it was left on (intents are compared without extras, so the route was ignored).
        assertTrue("new task", has(flags, Intent.FLAG_ACTIVITY_NEW_TASK))
        assertTrue("clears the old settings task", has(flags, Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    @Test
    fun standalone_replacesAnOldInstanceButKeepsTheFeed() {
        val flags = SettingsLaunch.flags(overlay = false)
        assertTrue("clear top", has(flags, Intent.FLAG_ACTIVITY_CLEAR_TOP))
        // FeedActivity shares the task: clearing it would drop the feed under the settings.
        assertTrue("no clear task", !has(flags, Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue("no new task", !has(flags, Intent.FLAG_ACTIVITY_NEW_TASK))
        assertTrue("not single top (a fresh activity, not onNewIntent)", !has(flags, Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    @Test
    fun menuOpensTheHomeWithNothingRestored() {
        assertEquals(SettingsRoute.HOME, SettingsDeepLinks.MENU)
        assertEquals(listOf(SettingsRoute.HOME), SettingsStack.opening(SettingsDeepLinks.MENU))
        // Customise and the other deep links are unchanged: their page alone, back leaves settings.
        assertEquals(listOf(SettingsRoute.YOUR_FEED), SettingsStack.opening(SettingsDeepLinks.CUSTOMISE))
        assertEquals(listOf(SettingsRoute.YOUR_INTERESTS), SettingsStack.opening(SettingsDeepLinks.WHY_THIS_STORY))
        assertEquals(listOf(SettingsRoute.SAVED), SettingsStack.opening(SettingsDeepLinks.SAVED_PILL))
    }

    @Test
    fun everySettingsIntentCarriesTheLaunchFlags() {
        val src = listOf(
            "src/main/java/dev/dawnofwar911/enhancedfeed/FeedSettingsActivity.kt",
            "app/src/main/java/dev/dawnofwar911/enhancedfeed/FeedSettingsActivity.kt",
        ).map(::File).first { it.exists() }.readText()
        val builder = src.substringAfter("fun intent(context: Context").substringBefore("\n    }")
        assertTrue("FeedSettingsActivity.intent adds SettingsLaunch.flags(overlay)", "SettingsLaunch.flags(overlay)" in builder)
        // A launch that still reaches a live instance starts over at its route.
        assertTrue("handles onNewIntent", "override fun onNewIntent" in src && "launch++" in src)
        assertTrue("fresh composition per launch", "key(launch)" in src)
    }
}
