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

import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Classification
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Group
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Kind
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Network
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Source
import dev.dawnofwar911.enhancedfeed.feed.SportTeams.Entry
import dev.dawnofwar911.enhancedfeed.feed.SportTeams.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Club stories left out of general sport topics ([SportTeams]); the Wikidata lookup itself is in FollowKindsTest. */
class SportTeamsTest {

    private fun item(title: String, sourceId: String = FOOTBALL, id: String = title) =
        FeedItem(id, sourceId, "Football", title, "https://news.google.com/rss/articles/x", "BBC Sport", null, 0L, null, fromGoogleNews = true)

    private val cache = SportTeams.Cache(
        mapOf(
            "arsenal" to Entry(Verdict.CLUB, "Q9617", 1L, "football"),
            "chelsea" to Entry(Verdict.CLUB, "Q9616", 1L, "football"),
            "liverpool" to Entry(Verdict.CLUB, "Q1130849", 1L, "football"),
            "manchester city" to Entry(Verdict.CLUB, "Q50602", 1L, "football"),
            "manchester" to Entry(Verdict.CLUB, "Q18656", 1L, "football"),
            "spurs" to Entry(Verdict.CLUB, "Q18741", 1L, "football"),
            "hamilton" to Entry(Verdict.CLUB, "Q208159", 1L, "football"),
            "ferrari" to Entry(Verdict.CLUB, "Q169898", 1L, "motorsport"),
            "england" to Entry(Verdict.NATIONAL, "Q47762", 1L, "football"),
            "bukayo saka" to Entry(Verdict.NONE, null, 1L),
        ),
    )

    private val lanes = mapOf(FOOTBALL to "football", F1 to "motorsport")

    private val filter = SportTeams.Filter(lanes, SportTeams.withSeed(cache), MatchReports.Follows(listOf("Tottenham Hotspur")), setOf("Q18741"))

    @Test
    fun sportTopics() {
        fun topic(name: String) = Classification(name, Kind.TOPIC, Source.WIKIDATA, "Q2736")
        val rows = listOf(
            "Football" to true,
            "Premier League" to true,
            "Formula 1" to true,
            "F1 news" to true,
            "Women's football" to true,
            "Rugby union" to true,
            "Cricket" to true,
            "Sport" to true,
            "Tottenham Hotspur" to false,
            "England cricket" to false,
            "Electric cars" to false,
        )
        for ((name, sport) in rows) assertEquals(name, sport, SportTeams.isSportTopic(name, topic(name)))
        // A team, or anything moved to People & teams, is never a general sport topic.
        assertFalse(SportTeams.isSportTopic("Football", Classification("Football", Kind.TOPIC, Source.OVERRIDE, override = Group.PEOPLE_TEAMS)))
        assertFalse(SportTeams.isSportTopic("McLaren F1", Classification("McLaren F1", Kind.TEAM, Source.WIKIDATA, "Q172030")))
        // Only Google News topics switched on are lanes, each with its sport.
        val sources = listOf(
            FeedSource(FOOTBALL, FeedSource.Kind.GOOGLE_NEWS, "Football", "https://news.google.com/rss/search?q=Football", "Football", query = "Football"),
            FeedSource(F1, FeedSource.Kind.GOOGLE_NEWS, "Formula 1", "https://news.google.com/rss/search?q=Formula+1", "Formula 1", query = "Formula 1"),
            FeedSource("gn-spurs", FeedSource.Kind.GOOGLE_NEWS, "Tottenham Hotspur", "https://news.google.com/rss/search?q=Tottenham", "Tottenham Hotspur", query = "Tottenham Hotspur"),
            FeedSource("gn-off", FeedSource.Kind.GOOGLE_NEWS, "Cricket", "https://news.google.com/rss/search?q=Cricket", "Cricket", enabled = false, query = "Cricket"),
            FeedSource("rss-sport", FeedSource.Kind.RSS, "Sport", "https://example.com/sport.xml", "Sport"),
        )
        val spurs = FollowKinds.Cache(names = mapOf("tottenham hotspur" to FollowKinds.Verdict(Kind.TEAM, "Q18741")))
        assertEquals(lanes, SportTeams.lanes(sources, spurs, emptyMap()))
    }

    @Test
    fun sportOfTopicsAndTeamDescriptions() {
        val rows = listOf(
            "Football" to "football",
            "Premier League" to "football",
            "association football club in London, England" to "football",
            "Women's Super League" to null,
            "F1" to "motorsport",
            "Italian Formula One team" to "motorsport",
            "American football" to "american football",
            "rugby union club in Bath" to "rugby",
            "county cricket club" to "cricket",
            "Sport" to null,
        )
        for ((text, sport) in rows) assertEquals(text, sport, SportTeams.sportOf(text))
    }

    @Test
    fun candidatesFromHeadlines() {
        val items = listOf(
            item("Saka injury blow for Arsenal - BBC Sport"),
            item("Arsenal agree deal for Brighton striker - Sky Sports"),
            item("Transfer news: Bukayo Saka wanted by Chelsea"),
            item("Watch: Premier League goals of the week"),
            item("Defeat leaves Nottingham Forest in trouble"),
            item("Every Goal From The Weekend As Leaders Slip Up"), // Title Case: capitals say nothing
            item("Liverpool beat City on penalties"),
        )
        val known = SportTeams.Cache(mapOf("liverpool" to Entry(Verdict.CLUB, "Q1130849", 1L)))
        // Arsenal twice first; "Saka" and "Defeat" only start headlines, "Watch" and "Transfer" are starters; "Premier League" is sport words;
        // "City" names no team on its own; Liverpool is known already.
        assertEquals(
            listOf("Arsenal", "Brighton", "Bukayo Saka", "Chelsea", "Nottingham Forest"),
            SportTeams.candidates(items, known),
        )
        // The built-in clubs are never looked up.
        assertEquals(listOf("Bukayo Saka"), SportTeams.candidates(items, SportTeams.withSeed(known)))
    }

    @Test
    fun knownNamesLongestFirst() {
        val found = SportTeams.known("Manchester City and Chelsea draw at the Etihad", cache)
        assertEquals(listOf("Manchester City", "Chelsea"), found.map { it.text })
        assertEquals(listOf("Arsenal"), SportTeams.known("Arsenal's Saka: 'I'm fine' - BBC Sport", cache).map { it.text })
        assertTrue(SportTeams.known("ARSENAL SIGN STRIKER", cache).isEmpty())
        // Built-in clubs (SportTeamsSeed) only where the name ends its run of capitals; a possessive ends a run.
        val seeded = SportTeams.withSeed(SportTeams.Cache())
        val rows = listOf(
            "Man Utd boss under pressure" to listOf("Man Utd"),
            "Arsenal's Saka wins award" to listOf("Arsenal"),
            "Liverpool FC confirm signing" to listOf("Liverpool"),
            "Verstappen wins Monaco Grand Prix" to emptyList(), // the race, not AS Monaco
            "Newcastle Falcons beat Bath" to emptyList(), // the rugby club, not Newcastle United
        )
        for ((title, names) in rows) assertEquals(title, names, SportTeams.known(title, seeded).map { it.text })
    }

    @Test
    fun clubStoriesLeftOutOfSportTopics() {
        // Rows: headline, source, left out. 2 Jan 2027: a "Football" topic filled with clubs Alex doesn't follow.
        val rows = listOf(
            Triple("Arsenal agree \u00a360m deal for striker - BBC Sport", FOOTBALL, true),
            Triple("Saka injury blow for Arsenal", FOOTBALL, true),
            Triple("Arsenal Agree Deal For New Striker", FOOTBALL, true), // Title Case still names the club
            Triple("Manchester City boss on the title race", FOOTBALL, true),
            Triple("Chelsea v Liverpool: team news", FOOTBALL, true),
            Triple("Spurs complete signing of defender", FOOTBALL, false), // a team you follow, by its item
            Triple("Arsenal v Tottenham Hotspur: five talking points", FOOTBALL, false), // names a team you follow
            Triple("Premier League clubs vote to change spending rules", FOOTBALL, false), // league-wide
            Triple("England name squad for World Cup qualifiers", FOOTBALL, false), // national team
            Triple("Arsenal, Chelsea and Liverpool fined after brawl", FOOTBALL, false), // a round-up of three clubs
            Triple("Hashtag United win again", FOOTBALL, false), // not known yet: shows until it is looked up
            // EF 1.2.0, 2 Jan 2027: no club ever looked up (the feed refreshes in the background), so nothing was left out.
            Triple("Wrexham win again", FOOTBALL, true), // built in (SportTeamsSeed), nothing looked up
            Triple("Newcastle complete signing of striker", FOOTBALL, true), // built in
            Triple("Tottenham complete signing of defender", FOOTBALL, false), // built in, but a team you follow
            Triple("Arsenal agree \u00a360m deal for striker", "rss-bbc-sport", false), // not a sport topic
            Triple("Hamilton says Ferrari car is improving", F1, true), // an F1 team in F1
            Triple("Hamilton on pole in Abu Dhabi", F1, false), // the football club of that name doesn't count in F1
        )
        for ((title, source, out) in rows) assertEquals(title, out, filter.hides(item(title, source)))
        assertFalse(SportTeams.Filter(emptyMap(), cache, MatchReports.Follows.NONE, emptySet()).active)
        assertTrue(SportTeams.Filter(lanes, SportTeams.withSeed(SportTeams.Cache()), MatchReports.Follows.NONE, emptySet()).active)
        assertEquals(
            "team stories left out of sport topics (last ranking): 6 from 2 topics; clubs known: ${SportTeams.seedClubs} built in, 8 looked up (10 names looked up)",
            SportTeams.summary(6, 2, cache),
        )
    }

    @Test
    fun cacheRoundTripsAndKeepsTheNewest() {
        assertEquals(cache, SportTeams.Cache.decode(cache.encode()))
        assertEquals(SportTeams.Cache(), SportTeams.Cache.decode("not json"))
        val full = SportTeams.Cache(mapOf("a" to Entry(Verdict.NONE, at = 1L), "b" to Entry(Verdict.NONE, at = 3L)))
        val next = full.plus(mapOf("c" to Entry(Verdict.CLUB, "Q1", 2L)), max = 2)
        assertEquals(setOf("b", "c"), next.names.keys)
        val answer = FollowKinds.Lookup.TeamAnswer(FollowKinds.Candidate("Q169898", "Scuderia Ferrari", "Ferrari F1 team", "Italian Formula One team"), false, true)
        assertEquals(Entry(Verdict.CLUB, "Q169898", 5L, "motorsport"), SportTeams.entry(answer, 5L))
        assertEquals(Entry(Verdict.NONE, null, 5L), SportTeams.entry(FollowKinds.Lookup.TeamAnswer(null, false, true), 5L))
    }

    @Test
    fun namesAllowedPerRefresh() {
        val rows = listOf(
            Triple(Network.NONE, false, 0),
            Triple(Network.UNMETERED, true, SportTeams.UNMETERED_NAMES),
            Triple(Network.METERED, false, SportTeams.METERED_NAMES),
            Triple(Network.METERED, true, 0),
        )
        for ((network, lighter, n) in rows) assertEquals("$network lighter=$lighter", n, SportTeams.namesAllowed(network, lighter))
    }

    private companion object {
        const val FOOTBALL = "gn-football"
        const val F1 = "gn-f1"
    }
}
