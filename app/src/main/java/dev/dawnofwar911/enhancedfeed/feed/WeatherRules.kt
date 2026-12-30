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

import kotlin.math.roundToLong

/**
 * When the weather card (and the greeting's temperature) loads, kept free of Android so it is
 * unit tested.
 *
 * The weather needs the phone's approximate location, and Android only hands it to an app it counts
 * as in the foreground. The -1 page runs in a process the launcher binds, which is not, so a strip
 * loaded there (for example the very first load after an install or update, when the launcher binds
 * the feed again before you open anything) used to come back without weather; the strip then counted
 * as fresh for two minutes, so opening the feed did not try again until a Refresh. Now:
 *
 * - a strip that should have weather but doesn't is reloaded after [RETRY_MS] instead of
 *   [FeedRepository.STRIP_FRESH_MS], whenever the feed opens, resumes or changes screen;
 * - the approximate place of the last fix is remembered (rounded, on the phone only, never backed
 *   up or in a debug report), so weather still loads where Android withholds the location;
 * - a weather card already shown is kept for [KEEP_MS] when one load can't get the weather, instead
 *   of vanishing.
 */
object WeatherRules {
    /** A strip without the weather it should have is tried again this soon. */
    const val RETRY_MS = 15_000L

    /** A weather card already shown stays this long when a load can't get the weather. */
    const val KEEP_MS = 3 * 60 * 60_000L

    /** A remembered place this recent is used before asking Android for a new fix. */
    const val SAVED_PLACE_FRESH_MS = 6 * 60 * 60_000L

    /** A remembered place older than this isn't used at all. */
    const val SAVED_PLACE_MAX_MS = 7 * 24 * 60 * 60_000L

    /**
     * Whether the strip should load now. [loadedAt] and [now] are on the same clock
     * (elapsedRealtime); [loadedAt] is 0 before the first load. [weatherLive]: the last load got
     * the weather fresh (a kept card from an earlier load doesn't count).
     */
    fun stripStale(
        force: Boolean,
        loadedAt: Long,
        now: Long,
        freshMs: Long,
        weatherOn: Boolean,
        weatherLive: Boolean,
    ): Boolean {
        if (force || loadedAt == 0L) return true
        val age = now - loadedAt
        if (age < 0) return true
        if (weatherOn && !weatherLive && age >= RETRY_MS) return true
        return age >= freshMs
    }

    /** Whether a weather card fetched at [fetchedAt] (wall clock, 0 unknown) may still be shown at [now]. */
    fun keepShown(fetchedAt: Long, now: Long): Boolean = fetchedAt > 0L && now - fetchedAt in 0L until KEEP_MS

    /** Whether a place remembered at [savedAt] (wall clock) is usable at [now], up to [maxAgeMs] old. */
    fun savedPlaceUsable(savedAt: Long, now: Long, maxAgeMs: Long): Boolean =
        savedAt > 0L && now - savedAt in 0L until maxAgeMs

    /** Two decimals (about a kilometre): all the forecast needs, and all that is remembered. */
    fun coarse(degrees: Double): Double = (degrees * 100.0).roundToLong() / 100.0
}
