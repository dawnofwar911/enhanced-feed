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

import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class F1ResultsTest {

    private val abuDhabi = """{"MRData":{"RaceTable":{"season":"2026","round":"24","Races":[{"season":"2026","round":"24",
        "raceName":"Abu Dhabi Grand Prix","date":"2026-12-06","time":"13:00:00Z","Results":[
        {"position":"1","Driver":{"code":"NOR","familyName":"Norris"}},
        {"position":"2","Driver":{"code":"VER","familyName":"Verstappen"}},
        {"position":"3","Driver":{"code":"","familyName":"Piastri"}}]}]}}}"""

    /** A new season before its first race: the API's empty race list. */
    private val emptySeason = """{"MRData":{"total":"0","RaceTable":{"season":"2027","Races":[]}}}"""

    private val raceAt = Instant.parse("2026-12-06T13:00:00Z").toEpochMilli()
    private val day = 24 * 60 * 60_000L

    @Test
    fun a404OnTheCurrentSeasonFallsBackToLastSeason() {
        val asked = ArrayList<Int>()
        val item = F1Results.pick(listOf(2027, 2026), raceAt + 2 * day) { season ->
            asked += season
            if (season == 2027) throw IOException("HTTP 404") else abuDhabi
        }
        assertEquals(listOf(2027, 2026), asked)
        assertNotNull(item)
        assertEquals("f1:result:2026:24", item!!.key)
        assertEquals("Abu Dhabi GP", item.headline)
        assertEquals("Result · NOR · VER · Piastri", item.detail)
        assertNull(item.startsAt)
    }

    @Test
    fun anEmptyOrMissingSeasonFallsBackToo() {
        assertNotNull(F1Results.pick(listOf(2027, 2026), raceAt + day) { if (it == 2027) emptySeason else abuDhabi })
        assertNotNull(F1Results.pick(listOf(2027, 2026), raceAt + day) { if (it == 2027) null else abuDhabi })
        assertNull(F1Results.pick(listOf(2027, 2026), raceAt + day) { emptySeason })
    }

    @Test
    fun aResultShowsForSevenDaysAfterItsRace() {
        assertNotNull(F1Results.pick(listOf(2026), raceAt + 3 * 60 * 60_000L) { abuDhabi })
        assertNotNull(F1Results.pick(listOf(2026), raceAt + 7 * day) { abuDhabi })
    }

    @Test
    fun aResultOlderThanSevenDaysIsHidden() {
        assertNull(F1Results.pick(listOf(2026), raceAt + 7 * day + 1) { abuDhabi })
        // 1 January 2027: Abu Dhabi 2026 is weeks old, so nothing shows (the intended off-season).
        val newYear = Instant.parse("2027-01-01T12:00:00Z").toEpochMilli()
        assertNull(F1Results.pick(listOf(2027, 2026), newYear) { if (it == 2027) throw IOException("HTTP 404") else abuDhabi })
    }

    @Test
    fun raceTimesWithAndWithoutATime() {
        assertEquals(raceAt, F1Results.raceTime("2026-12-06", "13:00:00Z"))
        assertEquals(Instant.parse("2026-12-06T12:00:00Z").toEpochMilli(), F1Results.raceTime("2026-12-06", ""))
        assertNull(F1Results.raceTime("not a date", "13:00:00Z"))
    }
}
