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
package dev.dawnofwar911.enhancedfeed.glance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** No team until one is chosen; a team someone actually stored (old setting or the list) is kept. */
class GlanceFootballTeamsTest {
    @Test
    fun noTeamByDefault() {
        assertTrue(GlanceFootballTeams.decode(null, null, null).isEmpty())
        assertTrue(GlanceFootballTeams.decode("", "", "all").isEmpty())
        assertTrue(GlanceFootballTeams.decode("  ", "  ", null).isEmpty())
        assertNull(GlanceFootballTeams.migrate("", "all"))
        assertNull(GlanceFootballTeams.migrate(null, null))
    }

    @Test
    fun storedOldSingleTeamCarriesOver() {
        val teams = GlanceFootballTeams.decode(null, "359", "eng.1")
        assertEquals(listOf("359"), teams.map { it.espnId })
        assertEquals("eng.1", teams.single().league)
        // Whichever club was stored, it is kept the same way (no club is special).
        assertEquals(listOf("367"), GlanceFootballTeams.decode("", "367", null).map { it.espnId })
        assertEquals(GlanceFootball.DEFAULT_LEAGUE, GlanceFootballTeams.decode("", "367", null).single().league)
    }

    @Test
    fun storedListWinsAndEmptyListStaysEmpty() {
        val list = GlanceFootballTeams.encode(listOf(GlanceFootballTeams.Team(espnId = "382", name = "Example FC", league = "eng.1")))
        assertEquals(listOf("382"), GlanceFootballTeams.decode(list, "359", null).map { it.espnId })
        assertTrue(GlanceFootballTeams.decode("[]", "359", null).isEmpty())
        // Unreadable list: falls back to the old setting, which is empty unless something was stored.
        assertTrue(GlanceFootballTeams.decode("not json", "", null).isEmpty())
        assertEquals(listOf("359"), GlanceFootballTeams.decode("not json", "359", null).map { it.espnId })
    }
}
