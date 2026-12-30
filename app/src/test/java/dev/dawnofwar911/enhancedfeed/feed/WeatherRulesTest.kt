/*
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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

package dev.dawnofwar911.enhancedfeed.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherRulesTest {
    /** FeedRepository.STRIP_FRESH_MS. */
    private val fresh = 2 * 60_000L

    @Test
    fun firstOpenAfterInstallOrUpdateAlwaysLoads() {
        // A new process (install, update): nothing loaded yet, so the strip loads on open.
        assertTrue(WeatherRules.stripStale(force = false, loadedAt = 0L, now = 5_000L, freshMs = fresh, weatherOn = true, weatherLive = false))
        assertTrue(WeatherRules.stripStale(force = false, loadedAt = 0L, now = 5_000L, freshMs = fresh, weatherOn = false, weatherLive = false))
    }

    @Test
    fun missingWeatherIsRetriedSoonNotAfterTwoMinutes() {
        val loaded = 100_000L
        // The -1 page loaded the strip without weather (no location there): opening the feed 20 s
        // later loads it again, where before it waited out the two minutes (or a Refresh).
        assertTrue(WeatherRules.stripStale(false, loaded, loaded + 20_000L, fresh, weatherOn = true, weatherLive = false))
        // But not on every frame: within the retry window it waits.
        assertFalse(WeatherRules.stripStale(false, loaded, loaded + 5_000L, fresh, weatherOn = true, weatherLive = false))
    }

    @Test
    fun aStripWithLiveWeatherKeepsTheNormalFreshness() {
        val loaded = 100_000L
        assertFalse(WeatherRules.stripStale(false, loaded, loaded + 20_000L, fresh, weatherOn = true, weatherLive = true))
        assertTrue(WeatherRules.stripStale(false, loaded, loaded + fresh, fresh, weatherOn = true, weatherLive = true))
    }

    @Test
    fun weatherSwitchedOffNeverTriggersTheRetry() {
        val loaded = 100_000L
        assertFalse(WeatherRules.stripStale(false, loaded, loaded + 20_000L, fresh, weatherOn = false, weatherLive = false))
    }

    @Test
    fun forceAndAClockGoingBackwardsLoad() {
        assertTrue(WeatherRules.stripStale(true, 100_000L, 100_001L, fresh, weatherOn = true, weatherLive = true))
        assertTrue(WeatherRules.stripStale(false, 100_000L, 50_000L, fresh, weatherOn = true, weatherLive = true))
    }

    @Test
    fun aShownCardIsKeptForThreeHoursOnly() {
        val now = 1_800_000_000_000L
        assertTrue(WeatherRules.keepShown(now - 60_000L, now))
        assertTrue(WeatherRules.keepShown(now - WeatherRules.KEEP_MS + 1, now))
        assertFalse(WeatherRules.keepShown(now - WeatherRules.KEEP_MS, now))
        assertFalse(WeatherRules.keepShown(0L, now))
        assertFalse(WeatherRules.keepShown(now + 60_000L, now))
    }

    @Test
    fun rememberedPlaceAges() {
        val now = 1_800_000_000_000L
        assertTrue(WeatherRules.savedPlaceUsable(now - 60_000L, now, WeatherRules.SAVED_PLACE_FRESH_MS))
        assertFalse(WeatherRules.savedPlaceUsable(now - WeatherRules.SAVED_PLACE_FRESH_MS, now, WeatherRules.SAVED_PLACE_FRESH_MS))
        assertTrue(WeatherRules.savedPlaceUsable(now - WeatherRules.SAVED_PLACE_FRESH_MS, now, WeatherRules.SAVED_PLACE_MAX_MS))
        assertFalse(WeatherRules.savedPlaceUsable(now - WeatherRules.SAVED_PLACE_MAX_MS, now, WeatherRules.SAVED_PLACE_MAX_MS))
        assertFalse(WeatherRules.savedPlaceUsable(0L, now, WeatherRules.SAVED_PLACE_MAX_MS))
    }

    @Test
    fun placeIsRememberedToTwoDecimals() {
        assertEquals(1.23, WeatherRules.coarse(1.2349), 1e-9)
        assertEquals(-0.5, WeatherRules.coarse(-0.4951), 1e-9)
    }
}
