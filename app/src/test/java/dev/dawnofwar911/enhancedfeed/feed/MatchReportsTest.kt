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

import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Football match reports and the teams you follow ([MatchReports]). */
class MatchReportsTest {

    private val bbcFootball = "https://www.bbc.co.uk/sport/football/articles/c0000000"
    private val gnews = "https://news.google.com/rss/articles/CBMiXX"

    /** A headline with where it came from. */
    private data class Case(val title: String, val topic: String = "Football", val link: String = "", val publisher: String = "BBC Sport", val summary: String? = null)

    private fun detect(c: Case) = MatchReports.detect(c.title, c.summary, c.link, c.topic, c.publisher)

    private val reports = listOf(
        Case("Blackpool 2-2 Doncaster", topic = "", link = "https://www.skysports.com/football/news/13628891/blackpool-2-2-doncaster", publisher = "Sky Sports"),
        Case("Arsenal 3-1 Chelsea: Player ratings"),
        Case("Man Utd 1\u20130 Aston Villa: Amorim's side edge tight game"),
        Case("Brighton & Hove Albion 2-1 Wolves"),
        Case("Nott'm Forest 0-0 Fulham"),
        Case("Blackpool 2 Doncaster 2"),
        Case("Wrexham 3 Stockport County 1: Dragons roar on"),
        Case("LIVE: Blackpool vs Doncaster"),
        Case("Blackpool v Doncaster live: score and updates"),
        Case("Arsenal player ratings vs Chelsea: Saka shines"),
        Case("Celtic 4-0 Rangers - BBC Sport", link = gnews, publisher = "BBC Sport"),
        Case("Bayern 2:1 Dortmund", topic = "Bundesliga", link = gnews, publisher = "Kicker"),
        Case("Spurs beat Chelsea 2-1 to move fourth"),
        Case("Match report: Leeds United v Sunderland"),
        Case("Blackpool 2-2 Doncaster", topic = "Sport", link = gnews, publisher = "Sky Sports"),
        Case("Real Madrid 3-2 Barcelona", topic = "La Liga", link = gnews, publisher = "Marca"),
        Case("Atl\u00e9tico Madrid 1-1 Sevilla", topic = "La Liga", link = gnews, publisher = "AS"),
        Case("Newcastle United vs Liverpool LIVE: Premier League result and reaction", topic = "Premier League", link = gnews, publisher = "The Independent"),
        Case("Tottenham Hotspur 2-0 Brentford: Frank's side climb", topic = "Premier League", link = gnews, publisher = "Football.London"),
        Case("Chelsea 1-1 Arsenal", topic = "", link = gnews, publisher = "Football.London"),
        Case("Ipswich Town v Norwich City: as it happened", link = bbcFootball),
        Case("Sheff Wed 0-3 Sheff Utd: Blades run riot in Steel City derby"),
    )

    private val notReports = listOf(
        Case("Labour 3-2 Reform in council by-election shock", topic = "UK news", publisher = "BBC News"),
        Case("24-7 GP service launched across the county", topic = "UK news", publisher = "BBC News"),
        Case("England v India: second Test, day three live", topic = "Sport", link = gnews, publisher = "BBC Sport"),
        Case("Leinster 12-10 Munster", topic = "Sport", link = gnews, publisher = "RTE Sport", summary = "Leinster edge the derby in the United Rugby Championship."),
        Case("Leinster 12-10 Munster", topic = "Rugby union", link = gnews, publisher = "RTE"),
        Case("Sinner beats Alcaraz 6-4 6-3 in Turin final", topic = "Sport", link = gnews, publisher = "BBC Sport"),
        Case("Saracens 24-10 Bath", topic = "Sport", link = gnews, publisher = "Sky Sports"),
        Case("Chiefs 13-10 Bills", topic = "Sport", link = gnews, publisher = "ESPN"),
        Case("Chiefs 20-17 Bills", topic = "NFL", link = gnews, publisher = "ESPN"),
        Case("Warriors 112-98 Lakers", topic = "Sport", link = gnews, publisher = "ESPN"),
        Case("Rangers 3-2 Bruins in overtime", topic = "Sport", link = gnews, publisher = "ESPN"),
        Case("Tottenham switch to 4-4-2 under Frank"),
        Case("Son out for 3-6 weeks with hamstring injury"),
        Case("Premier League 2025-26 fixtures released"),
        Case("Top 10 Premier League goals of 2026"),
        Case("Arsenal vs Chelsea prediction, odds and team news"),
        Case("How to watch Arsenal vs Chelsea: TV channel and live stream"),
        Case("Arsenal agree \u00a360m deal for striker"),
        Case("iPhone 17 vs Galaxy S26: which is best?", topic = "Technology", publisher = "The Verge"),
        Case("Premier League Darts: Littler 7-3 Humphries", topic = "Premier League", link = gnews, publisher = "Sky Sports"),
        Case("Norris 1-2 for McLaren in Abu Dhabi", topic = "Formula 1", link = gnews, publisher = "Autosport"),
        Case("England 2-1 India: Root century seals series", topic = "Sport", link = gnews, publisher = "BBC Sport"),
        Case("Gameweek 12-14 fixtures: what to expect"),
        Case("Transfer news live: Spurs close in on winger"),
        Case("Ange: 'We need 3-4 more signings'"),
        Case("Blackpool 2-2 Doncaster", topic = "Science", link = "https://www.example.com/news/1", publisher = "Example"),
    )

    @Test
    fun findsMatchReports() {
        for (c in reports) assertNotNull("should be a match report: ${c.title} (${c.topic})", detect(c))
    }

    @Test
    fun leavesOtherStoriesAlone() {
        for (c in notReports) assertNull("not a football match report: ${c.title} (${c.topic})", detect(c))
    }

    @Test
    fun readsTheTeams() {
        assertEquals(MatchReports.Report("Blackpool", "Doncaster"), detect(reports[0]))
        assertEquals(MatchReports.Report("Arsenal", "Chelsea"), detect(reports[1]))
        assertEquals(MatchReports.Report("Brighton & Hove Albion", "Wolves"), detect(reports[3]))
        assertEquals(MatchReports.Report("Wrexham", "Stockport County"), detect(reports[6]))
        assertEquals(MatchReports.Report("Blackpool", "Doncaster"), detect(reports[7]))
        assertEquals(MatchReports.Report("Celtic", "Rangers"), detect(reports[10]))
        assertEquals(MatchReports.Report(), detect(reports[12]))
        assertEquals("Chelsea", MatchReports.detect("Arsenal 3-1 Chelsea Player Ratings", topic = "Football")?.away)
    }

    @Test
    fun knowsWhereFootballIs() {
        assertEquals(MatchReports.Setting.FOOTBALL, MatchReports.setting("Football", "", ""))
        assertEquals(MatchReports.Setting.FOOTBALL, MatchReports.setting("Premier League", gnews, ""))
        assertEquals(MatchReports.Setting.FOOTBALL, MatchReports.setting("", "https://www.skysports.com/football/news/1/x", "Sky Sports"))
        assertEquals(MatchReports.Setting.FOOTBALL, MatchReports.setting("", gnews, "Football.London"))
        assertEquals(MatchReports.Setting.SPORT, MatchReports.setting("Sport", gnews, "BBC Sport"))
        assertEquals(MatchReports.Setting.SPORT, MatchReports.setting("", gnews, "Sky Sports"))
        assertEquals(MatchReports.Setting.NONE, MatchReports.setting("UK news", gnews, "BBC News"))
        assertEquals(MatchReports.Setting.NONE, MatchReports.setting("American football", "", ""))
        assertEquals(MatchReports.Setting.NONE, MatchReports.setting("Rugby World Cup", gnews, "RFU"))
    }

    @Test
    fun matchesTeamNamesLoosely() {
        val spurs = MatchReports.Follows(listOf("Tottenham Hotspur"))
        for (name in listOf("Spurs", "Tottenham", "TOTTENHAM HOTSPUR", "Tottenham Hotspur FC", "Tottenham Hotspur Women")) {
            assertTrue(name, spurs.follows(name))
        }
        for (name in listOf("Chelsea", "Manchester City", "City", "Doncaster")) assertFalse(name, spurs.follows(name))
        val united = MatchReports.Follows(listOf("Manchester United"))
        for (name in listOf("Man Utd", "Man United", "Manchester Utd", "United", "Manchester United FC")) assertTrue(name, united.follows(name))
        for (name in listOf("Manchester City", "Man City", "Newcastle United", "West Ham United", "Leeds Utd")) assertFalse(name, united.follows(name))
        val atleti = MatchReports.Follows(listOf("Atl\u00e9tico Madrid"))
        assertTrue(atleti.follows("Atletico Madrid"))
        assertTrue(atleti.follows("Atleti"))
        assertFalse(atleti.follows("Real Madrid"))
        assertTrue(MatchReports.Follows(listOf("Spurs")).follows("Tottenham Hotspur"))
        assertTrue(MatchReports.Follows(listOf("Nottingham Forest")).follows("Nott'm Forest"))
        assertTrue(MatchReports.Follows(listOf("Brighton & Hove Albion")).follows("Brighton"))
        assertFalse(MatchReports.Follows(listOf("West Ham United")).follows("West Brom"))
    }

    @Test
    fun competitionsAndGenericWordsFollowNoTeam() {
        assertTrue(MatchReports.Follows(listOf("Premier League", "Football", "Sport", "Scottish Premiership", "City", "United")).isEmpty())
        assertTrue(MatchReports.Follows(listOf("Tottenham Hotspur transfer news")).follows("Tottenham"))
        assertEquals(1, MatchReports.Follows(listOf("Tottenham Hotspur", "tottenham hotspur", "Tottenham Hotspur FC")).size)
    }

    @Test
    fun findsAFollowedTeamAnywhereInTheHeadline() {
        val spurs = MatchReports.Follows(listOf("Tottenham Hotspur"))
        assertTrue(spurs.mentioned("Spurs beat Chelsea 2-1 to move fourth"))
        assertFalse(spurs.mentioned("Blackpool 2-2 Doncaster"))
        val united = MatchReports.Follows(listOf("Manchester United"))
        assertFalse(united.mentioned("Newcastle United 2-0 Everton"))
        assertTrue(united.mentioned("Man Utd 1-0 Aston Villa"))
        val city = MatchReports.Follows(listOf("Manchester City"))
        assertFalse(city.mentioned("Leicester City 1-0 Stoke City"))
        assertFalse(MatchReports.Follows(listOf("West Ham United")).mentioned("West Brom 2-0 Stoke"))
    }

    private fun item(id: String, title: String, topic: String = "Football", link: String = bbcFootball) = FeedItem(
        id = id,
        sourceId = "rss:bbc-football",
        topic = topic,
        title = title,
        link = link,
        publisher = "BBC Sport",
        publisherSite = null,
        publishedAt = 0L,
        imageUrl = null,
        fromGoogleNews = false,
    )

    @Test
    fun hidesOnlyReportsOfTeamsYouDontFollow() {
        val spurs = MatchReports.Follows(listOf("Tottenham Hotspur"))
        assertTrue(MatchReports.hides(item("a", "Blackpool 2-2 Doncaster"), spurs))
        assertFalse(MatchReports.hides(item("b", "Tottenham 2-0 Brentford"), spurs))
        assertFalse(MatchReports.hides(item("c", "Chelsea 1-3 Spurs: Son double"), spurs))
        assertFalse(MatchReports.hides(item("d", "Spurs beat Chelsea 2-1 to move fourth"), spurs))
        assertFalse(MatchReports.hides(item("e", "Arsenal agree deal for striker"), spurs))
        // Nobody followed: every match report goes.
        assertTrue(MatchReports.hides(item("f", "Tottenham 2-0 Brentford"), MatchReports.Follows.NONE))
    }

    @Test
    fun dropsACardOnlyWhenEveryStoryIsAHiddenReport() {
        val spurs = MatchReports.Follows(listOf("Tottenham Hotspur"))
        val reportOnly = FeedCluster(item("1", "Blackpool 2-2 Doncaster"), listOf(item("2", "Blackpool 2 Doncaster 2")))
        val mixed = FeedCluster(item("3", "Blackpool 2-2 Doncaster"), listOf(item("4", "Blackpool manager sacked after draw")))
        val followed = FeedCluster(item("5", "Tottenham 2-0 Brentford"))
        val news = FeedCluster(item("6", "Arsenal agree deal for striker"))
        val result = MatchReports.filter(listOf(reportOnly, mixed, followed, news), spurs)
        assertEquals(listOf("3", "5", "6"), result.cards.map { it.id })
        assertEquals(1, result.hiddenCards)
        assertEquals(2, result.hiddenStories)
    }

    @Test
    fun trimsTheTopStoriesCard() {
        val none = MatchReports.Follows.NONE
        val heads = listOf(
            item("t1", "Storm warning for the north", topic = "UK news", link = gnews),
            item("t2", "Blackpool 2-2 Doncaster", topic = "Sport", link = "https://www.skysports.com/football/news/1/x"),
            item("t3", "Bank of England holds rates", topic = "Business", link = gnews),
            item("t4", "New Mars rover lands", topic = "Science", link = gnews),
        )
        val card = FeedCluster(heads.first(), heads.drop(1), topStories = true)
        val kept = MatchReports.filter(listOf(card), none)
        assertEquals(listOf("t1", "t3", "t4"), kept.cards.single().items.map { it.id })
        assertTrue(kept.cards.single().topStories)
        assertEquals(0, kept.hiddenCards)
        assertEquals(1, kept.hiddenStories)
        val tooFew = MatchReports.filter(listOf(card), none, topStoriesMin = 4)
        assertTrue(tooFew.cards.isEmpty())
        assertEquals(1, tooFew.hiddenCards)
    }

    @Test
    fun followsComeFromEveryPlaceYouFollowATeam() {
        val now = 1_800_000_000_000L
        val model = InterestModel()
            .pin(InterestKeys.entity("tottenham"), true, now, "Tottenham Hotspur")
            .pin(InterestKeys.entity("hotspur"), true, now, "Tottenham Hotspur")
            .pin(InterestKeys.topic("premier league"), true, now, "Premier League")
            .mute(InterestKeys.entity("chelsea"), true, now, "Chelsea")
        val sources = listOf(FeedSource.googleNews("Wrexham AFC"), FeedSource.googleNews("Arsenal", enabled = false))
        val follows = MatchReports.followsOf(model, sources, listOf("Doncaster Rovers"), now)
        assertTrue(follows.follows("Spurs"))
        assertTrue(follows.follows("Wrexham"))
        assertTrue(follows.follows("Doncaster"))
        assertFalse(follows.follows("Arsenal"))
        assertFalse(follows.follows("Chelsea"))
        assertFalse(follows.follows("Blackpool"))
        // Nothing followed anywhere: no team.
        assertTrue(MatchReports.followsOf(InterestModel(), emptyList(), emptyList(), now).isEmpty())
    }

    @Test
    fun theFootballPillsTeamsByNameAndShortName() {
        val teams = listOf(
            GlanceFootballTeams.Team(espnId = "367", name = "Tottenham Hotspur", shortName = "Spurs"),
            GlanceFootballTeams.Team(espnId = "1", name = "ESPN team 1"),
        )
        assertEquals(listOf("Tottenham Hotspur", "Spurs"), MatchReports.teamNames(teams))
    }
}
