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

import dev.dawnofwar911.enhancedfeed.feed.StripItem
import dev.dawnofwar911.enhancedfeed.feed.StripJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The strip's match choice during Spurs v Brighton, 29 Dec 2026 (kick-off 19:30 GMT), against the
 * responses captured that evening (app/src/test/resources/football/; fixtures_during_live.json
 * is the team's fixtures list at 20:26 GMT, trimmed to the fields the parser reads).
 */
class FootballStripLiveTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("football/$name")) { "missing $name" }
            .bufferedReader().use { it.readText() }

    private val minute = 60_000L
    private val kickOff = 1_798_572_600_000L // 19:30 GMT
    private val spurs = "367"
    private val matchId = "401879186"

    /** 20:24 GMT, when the old pill showed "Man City v Spurs · Sun 4:30pm". */
    private val screenshotAt = kickOff + 54 * minute

    @Test
    fun screenshotCaseTheTeamPageAloneShowsTheNextFixture() {
        // What the strip used to do: only the team page, which has moved on.
        val book = FootballStripLive(emptyMap(), screenshotAt)
        book.merge(GlanceFootball.parseTeam(fixture("team_during_live.json"))!!)
        val phase = book.phaseFor(spurs)
        assertTrue(phase is GlanceFootball.Phase.Upcoming)
        assertEquals("401879180", phase!!.match.id)
        // ...and nothing about the match being played, so the results are checked.
        assertTrue(book.needsResultsCheck(spurs))
    }

    @Test
    fun screenshotCaseTheLiveMatchIsFoundAndReadFromTheScoreboard() {
        val book = FootballStripLive(emptyMap(), screenshotAt)
        GlanceFootball.parseSchedule(fixture("fixtures_during_live.json")).forEach { book.merge(it) }
        book.merge(GlanceFootball.parseTeam(fixture("team_during_live.json"))!!)
        assertFalse(book.needsResultsCheck(spurs))
        val candidates = book.liveCandidates(spurs)
        assertEquals(listOf(matchId), candidates.map { it.id })
        assertTrue(book.liveWindow(listOf(spurs)))

        val live = GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), matchId)!!
        book.merge(live)
        val phase = book.phaseFor(spurs)
        assertTrue(phase is GlanceFootball.Phase.Live)
        assertEquals(matchId, phase!!.match.id)
        assertEquals("1", phase.match.home.score)
        assertEquals("0", phase.match.away.score)
    }

    @Test
    fun aStaleFixturesListNeverUndoesTheScoreboard() {
        val book = FootballStripLive(emptyMap(), screenshotAt)
        book.merge(GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), matchId)!!)
        val stale = GlanceFootball.parseSchedule(fixture("fixtures_during_live.json")).first { it.id == matchId }
            .copy(state = GlanceFootball.State.PRE)
        book.merge(stale)
        assertEquals(GlanceFootball.State.LIVE, book.match(matchId)!!.state)
    }

    @Test
    fun scoreGuardKeepsTheLastScoreAcrossLoads() {
        val first = FootballStripLive(emptyMap(), screenshotAt)
        first.merge(GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), matchId)!!)
        // Next load (from disk): ESPN answers once with no score.
        val next = FootballStripLive(FootballStripLive.decode(FootballStripLive.encode(first.toSeen())), screenshotAt + 25_000L)
        val live = next.match(matchId)!!
        next.merge(live.copy(home = live.home.copy(score = null), away = live.away.copy(score = null), clock = "25'"))
        val kept = next.match(matchId)!!
        assertEquals("1", kept.home.score)
        assertEquals("0", kept.away.score)
        assertEquals("25'", kept.clock)
    }

    @Test
    fun fullTimeShowsTheResultForTwoHoursThenTheNextFixture() {
        val book = FootballStripLive(emptyMap(), screenshotAt)
        val live = GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), matchId)!!
        book.merge(live)
        book.merge(GlanceFootball.parseTeam(fixture("team_during_live.json"))!!)
        val fullTime = kickOff + 112 * minute
        val after = FootballStripLive(book.toSeen(), fullTime)
        after.merge(live.copy(state = GlanceFootball.State.POST, clock = "FT", statusName = "STATUS_FULL_TIME"))
        assertTrue(after.phaseFor(spurs) is GlanceFootball.Phase.FullTime)
        // Polled 5 more minutes for late corrections, then the window closes.
        val tail = FootballStripLive(after.toSeen(), fullTime + 4 * minute)
        assertTrue(tail.liveWindow(listOf(spurs)))
        val later = FootballStripLive(after.toSeen(), fullTime + 6 * minute)
        assertFalse(later.liveWindow(listOf(spurs)))
        assertTrue(later.phaseFor(spurs) is GlanceFootball.Phase.FullTime)
        val gone = FootballStripLive(after.toSeen(), fullTime + GlanceFootball.FULL_TIME_SHOWN_MS + minute)
        val phase = gone.phaseFor(spurs)
        assertTrue(phase is GlanceFootball.Phase.Upcoming)
        assertEquals("401879180", phase!!.match.id)
    }

    @Test
    fun aResultFirstSeenAfterTheMatchIsShownFromItsEstimatedFullTime() {
        // Opened at 21:28 for the first time: fixtures and team page show only the next match,
        // the results list has the finished one.
        val at = kickOff + 118 * minute
        val book = FootballStripLive(emptyMap(), at)
        book.merge(GlanceFootball.parseTeam(fixture("team_during_live.json"))!!)
        assertTrue(book.needsResultsCheck(spurs))
        val result = GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), matchId)!!
            .copy(state = GlanceFootball.State.POST, clock = "FT")
        book.merge(result)
        assertEquals(kickOff + FootballStripLive.ASSUMED_LENGTH_MS, book.fullTimeAt(result))
        assertTrue(book.phaseFor(spurs) is GlanceFootball.Phase.FullTime)
        // Within 5 min of the estimated full time it is still read live, for late corrections.
        assertTrue(book.liveCandidates(spurs).isNotEmpty())
    }

    @Test
    fun theLiveWindowOpensFiveMinutesBeforeKickOff() {
        val before = kickOff - 30 * minute
        val book = FootballStripLive(emptyMap(), before)
        GlanceFootball.parseSchedule(fixture("fixtures_during_live.json")).forEach {
            book.merge(if (it.id == matchId) it.copy(state = GlanceFootball.State.PRE, home = it.home.copy(score = null), away = it.away.copy(score = null)) else it)
        }
        assertFalse(book.liveWindow(listOf(spurs)))
        assertEquals(kickOff - 5 * minute, book.nextWindowAt(listOf(spurs)))
        val phase = book.phaseFor(spurs)
        assertTrue(phase is GlanceFootball.Phase.Upcoming)
        assertEquals(matchId, phase!!.match.id)
        assertEquals(30L, (phase as GlanceFootball.Phase.Upcoming).minutesUntil)
    }

    @Test
    fun seenRoundTripsThroughJson() {
        val book = FootballStripLive(emptyMap(), screenshotAt)
        book.merge(GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), matchId)!!)
        val seen = book.toSeen()
        assertEquals(seen, FootballStripLive.decode(FootballStripLive.encode(seen)))
        assertTrue(FootballStripLive.decode("not json").isEmpty())
        assertTrue(FootballStripLive.decode(null).isEmpty())
    }

    @Test
    fun pillKeepsItsClockAnchorInTheOfflineCopy() {
        val live = GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), matchId)!!
        val anchor = GlanceFootballClock.anchor(live, screenshotAt)
        assertNotNull(anchor)
        val pill = StripItem.Football(
            key = "football:$matchId", competition = "Premier League", homeName = "Spurs", awayName = "Brighton",
            homeLogo = null, awayLogo = null, homeScore = "1", awayScore = "0", kickOff = kickOff,
            status = live.clock, live = true, url = "https://www.espn.co.uk/football/match/_/gameId/$matchId", clock = anchor,
        )
        assertEquals(listOf(pill), StripJson.fromJson(StripJson.toJson(listOf(pill))))
        val upcoming = pill.copy(key = "football:x", live = false, homeScore = null, awayScore = null, status = null, clock = null)
        assertNull((StripJson.fromJson(StripJson.toJson(listOf(upcoming))).single() as StripItem.Football).clock)
    }
}
