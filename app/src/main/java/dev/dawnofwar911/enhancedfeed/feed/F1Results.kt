/*
 * Copyright (C) 2027 dawnofwar911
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

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.json.JSONObject

/**
 * Enhanced Feed: the F1 result pip between race weekends (FeedStrip.f1), pure and unit tested
 * (F1ResultsTest). The last race of the newest season that has one (this year, then last year: a
 * season with no races yet answers 404 or an empty race list, which means "no data", not an
 * error), shown for at most [SHOW_FOR_MS] after that race. Older than that, nothing shows until
 * the next session's countdown applies, whatever race it was (the season finale included).
 */
object F1Results {

    /** A race's result shows for a week after the race. */
    const val SHOW_FOR_MS = 7 * 24 * 60 * 60_000L

    /** The Ergast-style (api.jolpi.ca) last results of [season]. */
    fun url(season: Int) = "https://api.jolpi.ca/ergast/f1/$season/last/results.json?limit=3"

    /**
     * The result pip, or null. [fetch] gives a season's last-results JSON, or null when there is
     * none (404, unreachable, nothing cached); each season is asked in turn, newest first, and the
     * first one with a race decides: shown within [SHOW_FOR_MS] of that race, else nothing.
     */
    fun pick(seasons: List<Int>, now: Long, fetch: (Int) -> String?): StripItem.F1? {
        for (season in seasons) {
            val json = runCatching { fetch(season) }.getOrNull() ?: continue
            val race = runCatching {
                JSONObject(json).optJSONObject("MRData")?.optJSONObject("RaceTable")?.optJSONArray("Races")?.optJSONObject(0)
            }.getOrNull() ?: continue
            val results = race.optJSONArray("Results") ?: continue
            val at = raceTime(race.optString("date"), race.optString("time")) ?: return null
            if (now - at > SHOW_FOR_MS) return null
            val podium = (0 until minOf(3, results.length())).mapNotNull { i ->
                results.optJSONObject(i)?.optJSONObject("Driver")?.let { d ->
                    d.optString("code").ifBlank { d.optString("familyName") }
                }
            }
            return StripItem.F1(
                key = "f1:result:$season:${race.optString("round")}",
                headline = race.optString("raceName").replace("Grand Prix", "GP"),
                detail = "Result · " + podium.joinToString(" · "),
                startsAt = null,
                live = false,
                url = "https://www.formula1.com/en/results/$season/races",
            )
        }
        return null
    }

    /** The race's start ("2026-12-06" and "13:00:00Z"), or its day at noon UTC without a time; null when unreadable. */
    fun raceTime(date: String, time: String?): Long? {
        val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return null
        if (!time.isNullOrBlank()) {
            runCatching { Instant.parse("${date}T${time.let { if (it.endsWith("Z")) it else "${it}Z" }}") }.getOrNull()?.let { return it.toEpochMilli() }
        }
        return day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    }
}
