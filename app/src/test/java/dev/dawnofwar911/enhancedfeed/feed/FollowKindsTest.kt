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

import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Group
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.JobPlan
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Kind
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Network
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Source
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Trigger
import dev.dawnofwar911.enhancedfeed.learning.Interest
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [FollowKinds] with Wikidata answers recorded on 2 Jan 2027 (app/src/test/resources/wikidata/:
 * search_*.json are wbsearchentities answers, claims_Q18741_P31.json a raw wbgetclaims answer, and
 * p31.json / p279.json the "instance of" and "subclass of" claims of the items and classes these
 * names lead to). No network: [Recorded] answers every URL from those files.
 */
class FollowKindsTest {

    private fun resource(name: String): String? =
        javaClass.classLoader?.getResourceAsStream("wikidata/$name")?.bufferedReader()?.use { it.readText() }

    /** A fetcher that answers from the recorded files and counts what it was asked. */
    private inner class Recorded {
        val p31 = JSONObject(resource("p31.json")!!)
        val p279 = JSONObject(resource("p279.json")!!)
        val urls = ArrayList<String>()

        private fun params(url: String): Map<String, String> =
            url.substringAfter('?').split('&').associate { p -> p.substringBefore('=') to URLDecoder.decode(p.substringAfter('=', ""), "UTF-8") }

        private fun claims(property: String, ids: JSONArray?): String {
            val arr = JSONArray()
            for (i in 0 until (ids?.length() ?: 0)) {
                arr.put(JSONObject().put("mainsnak", JSONObject().put("datavalue", JSONObject().put("value", JSONObject().put("id", ids!!.getString(i))))))
            }
            return JSONObject().put("claims", JSONObject().put(property, arr)).toString()
        }

        suspend fun fetch(url: String): String {
            urls += url
            val p = params(url)
            return when (p["action"]) {
                "wbsearchentities" -> resource("search_" + p.getValue("search").lowercase().replace(' ', '_') + ".json") ?: """{"search":[]}"""
                "wbgetclaims" -> {
                    val id = p.getValue("entity")
                    when (p["property"]) {
                        "P31" -> resource("claims_${id}_P31.json") ?: claims("P31", p31.optJSONArray(id))
                        else -> claims("P279", p279.optJSONArray(id))
                    }
                }
                else -> error("unexpected $url")
            }
        }
    }

    private fun lookup(name: String, recorded: Recorded = Recorded()): FollowKinds.Verdict = runBlocking {
        val result = FollowKinds.Lookup({ recorded.fetch(it) }).classify(name, listOf("en"), now = 1L)
        assertTrue("$name: complete", result.complete)
        result.verdict
    }

    private fun classify(name: String, verdict: FollowKinds.Verdict?, overrides: Map<String, Group> = emptyMap(), learned: Boolean = false) =
        FollowKinds.classify(
            name,
            FollowKinds.Cache(names = verdict?.let { mapOf(FollowKinds.key(name) to it) } ?: emptyMap()),
            overrides,
            learned,
        )

    @Test
    fun clubIsATeam() {
        val v = lookup("Tottenham Hotspur")
        assertEquals(Kind.TEAM, v.kind)
        assertEquals("Q18741", v.id)
        val c = classify("Tottenham Hotspur", v)
        assertEquals(Source.WIKIDATA, c.source)
        assertEquals(Group.PEOPLE_TEAMS, c.group)
        assertTrue(c.followsEntity)
    }

    @Test
    fun nationalTeamIsFoundThroughTheTeamName() {
        // "England football" itself matches "football in England" (a topic); the sport word sends
        // the lookup on to England national football team, whose class is two levels below sports team.
        val v = lookup("England football")
        assertEquals(Kind.TEAM, v.kind)
        assertEquals("Q47762", v.id)
        assertEquals(Group.PEOPLE_TEAMS, classify("England football", v).group)
    }

    @Test
    fun f1TeamBeatsTheCarOfTheSameName() {
        // "McLaren F1" is also a road car (an exact label); the team is an alias, "McLaren F1 team".
        val v = lookup("McLaren F1")
        assertEquals(Kind.TEAM, v.kind)
        assertEquals("Q172030", v.id)
    }

    @Test
    fun personIsAPerson() {
        val v = lookup("Lando Norris")
        assertEquals(Kind.PERSON, v.kind)
        assertEquals(Group.PEOPLE_TEAMS, classify("Lando Norris", v).group)
    }

    @Test
    fun companiesStayInTopicsButAreFollowedAsEntities() {
        for ((name, id) in listOf("Mazda" to "Q35996", "JLR" to "Q6122893")) {
            val v = lookup(name)
            assertEquals(name, Kind.COMPANY, v.kind)
            assertEquals(name, id, v.id)
            val c = classify(name, v)
            assertEquals(name, Group.TOPICS, c.group)
            assertTrue(name, c.followsEntity)
        }
    }

    @Test
    fun generalConceptIsATopicUnlessTheNameIsAPersonTeamOrCompany() {
        // Lookup.readings: a name Wikidata also knows as a general concept (written in lower case) is
        // that topic, unless the leading proper noun of the name is a person, team or company. Rows:
        // name, kind, item. EF 1.2.0 report, 2 Jan 2027 (Developer options › Follow kinds): the old "same case first" rule
        // took the capitalised label, so "Gaming" was a place (Q676290, a town in Austria), "Space"
        // a product (Q61977583, a 2014 game), "Football" and "Technology" video games.
        data class Row(val name: String, val kind: Kind, val id: String)
        val rows = listOf(
            Row("Gaming", Kind.TOPIC, "Q11416"), // "gaming" (an alias); the town is a place, not an entity
            Row("Space", Kind.TOPIC, "Q1"), // "space" (the universe); the game is a product
            Row("Football", Kind.TOPIC, "Q2736"), // association football, not the 1986 game
            Row("Technology", Kind.TOPIC, "Q11016"), // not the 1994 game
            Row("Jaguar", Kind.COMPANY, "Q21170490"), // the marque (a company) beats "jaguar" the cat
        )
        for (r in rows) {
            val v = lookup(r.name)
            assertEquals(r.name, r.kind, v.kind)
            assertEquals(r.name, r.id, v.id)
            // An answer with an item: the learning's guess ("name") never outranks it.
            assertEquals(r.name, Source.WIKIDATA, classify(r.name, v, learned = true).source)
            assertEquals(r.name, Group.TOPICS, classify(r.name, v).group)
        }
    }

    @Test
    fun placeStaysInTopics() {
        val v = lookup("Aylesbury")
        assertEquals(Kind.PLACE, v.kind)
        val c = classify("Aylesbury", v)
        assertEquals(Group.TOPICS, c.group)
        assertFalse(c.followsEntity)
    }

    @Test
    fun leagueIsATopicEvenWhenItIsACompany() {
        val v = lookup("Premier League")
        assertEquals(Kind.TOPIC, v.kind)
        assertFalse(classify("Premier League", v).followsEntity)
    }

    @Test
    fun queryTopicsAreNeverLookedUp() {
        for (q in listOf("Jaguar I-Pace OR electric cars", "\"game development\"", "F1 site:bbc.co.uk", "Spurs -women", "(Mazda | Jaguar)")) {
            assertTrue(q, FollowKinds.isQuery(q))
            assertFalse(q, FollowKinds.needsLookup(q, FollowKinds.Cache()))
            assertEquals(q, Source.QUERY, classify(q, null).source)
            assertEquals(q, Group.TOPICS, classify(q, null).group)
        }
        for (name in listOf("Tottenham Hotspur", "Formula 1", "Jaguar I-Pace", "Or Yehuda", "McLaren F1")) assertFalse(name, FollowKinds.isQuery(name))
    }

    @Test
    fun yourChoiceWins() {
        val team = FollowKinds.Verdict(Kind.TEAM, "Q18741")
        val toTopics = classify("Tottenham Hotspur", team, mapOf(FollowKinds.key("Tottenham Hotspur") to Group.TOPICS))
        assertEquals(Source.OVERRIDE, toTopics.source)
        assertEquals(Group.TOPICS, toTopics.group)
        assertFalse(toTopics.followsEntity)

        val company = FollowKinds.Verdict(Kind.COMPANY, "Q35996")
        val toPeople = classify("Mazda", company, mapOf(FollowKinds.key("mazda") to Group.PEOPLE_TEAMS))
        assertEquals(Group.PEOPLE_TEAMS, toPeople.group)
        assertTrue(toPeople.followsEntity)
        assertEquals(Kind.NAME, toPeople.kind)

        // Even a search query, or one not looked up yet.
        assertEquals(Group.PEOPLE_TEAMS, classify("Spurs OR Tottenham", null, mapOf(FollowKinds.key("Spurs OR Tottenham") to Group.PEOPLE_TEAMS)).group)
    }

    @Test
    fun learningAndPendingFallBackToTopics() {
        val learned = classify("Ada Example", null, learned = true)
        assertEquals(Source.LEARNING, learned.source)
        assertEquals(Kind.NAME, learned.kind)
        assertEquals(Group.TOPICS, learned.group)
        assertFalse(learned.followsEntity)

        assertEquals(Source.PENDING, classify("Electric cars", null).source)
        assertEquals(Source.NOT_FOUND, classify("Electric cars", FollowKinds.Verdict(Kind.TOPIC, null)).source)
        // Wikidata having nothing doesn't hide what the learning knows.
        assertEquals(Source.LEARNING, classify("Ada Example", FollowKinds.Verdict(Kind.TOPIC, null), learned = true).source)
    }

    @Test
    fun learnedNameNeedsEveryWordAsAnEntity() {
        val keys = FollowKinds.entityKeys("Ada Example")
        assertTrue(keys.isNotEmpty())
        val model = InterestModel(interests = keys.associateWith { Interest(long = 0.2) })
        assertTrue(FollowKinds.learnedName("Ada Example", model))
        assertFalse(FollowKinds.learnedName("Ada Lovelace", model))
        assertFalse(FollowKinds.learnedName("Ada Example", InterestModel()))
    }

    @Test
    fun unknownNameIsATopicAndKept() {
        val v = lookup("Electric cars")
        assertEquals(Kind.TOPIC, v.kind)
        assertNull(v.id)
    }

    @Test
    fun teamInASportHeadline() = runBlocking {
        // Lookup.team, for SportTeams: in a sport topic a name is a team before a place or a given
        // name; results that read like a team (label or description) are tried first. Rows: name,
        // the team's item (null: no team), national.
        val rows = listOf(
            Triple("Arsenal", "Q9617", false),
            Triple("Liverpool", "Q1130849", false), // the city is the best match; the club reads like a team
            Triple("Chelsea", "Q9616", false), // sixth result, its class two levels below sports team
            Triple("Ferrari", "Q169898", false), // Scuderia Ferrari ("Ferrari F1 team"), not the car maker
            Triple("England", "Q47762", true), // the national football team, not the country
            Triple("Bukayo Saka", null, false), // a person: only the best match is checked
        )
        for ((name, id, national) in rows) {
            val recorded = Recorded()
            val answer = FollowKinds.Lookup({ recorded.fetch(it) }).team(name, listOf("en"))
            assertTrue("$name: complete", answer.complete)
            assertEquals(name, id, answer.team?.id)
            assertEquals(name, national, answer.national)
            assertTrue("$name: ${recorded.urls.size} requests", recorded.urls.size <= 4)
        }
    }

    @Test
    fun budgetRunOutIsNotKept() = runBlocking {
        val recorded = Recorded()
        val result = FollowKinds.Lookup({ recorded.fetch(it) }, maxFetches = 2).classify("England football", listOf("en"))
        assertFalse(result.complete)
        assertEquals(2, recorded.urls.size)
    }

    @Test
    fun classesAreCachedForTheNextName() = runBlocking {
        val recorded = Recorded()
        val first = FollowKinds.Lookup({ recorded.fetch(it) })
        first.classify("England football", listOf("en"))
        assertEquals(Kind.TEAM, first.classes["Q135408445"])
        val before = recorded.urls.size
        val second = FollowKinds.Lookup({ recorded.fetch(it) }, first.classes)
        assertEquals(Kind.TEAM, second.classify("England national football team", listOf("en")).verdict.kind)
        // One search and one P31: the class is known now.
        assertEquals(2, recorded.urls.size - before)
    }

    @Test
    fun sportHints() {
        assertEquals("McLaren", FollowKinds.sportHint("McLaren F1")?.base)
        assertTrue(FollowKinds.sportHint("England football")!!.national)
        assertTrue(FollowKinds.sportHint("Jaguar Formula E")!!.motorsport)
        assertNull(FollowKinds.sportHint("Formula 1"))
        assertNull(FollowKinds.sportHint("Tottenham Hotspur"))
        assertEquals(
            listOf("England football team", "England national football team"),
            FollowKinds.teamRewrites("England football", FollowKinds.sportHint("England football")!!),
        )
    }

    @Test
    fun parsesRealAnswers() {
        assertEquals(listOf("Q476028"), FollowKinds.parseClaims(resource("claims_Q18741_P31.json")!!, "P31"))
        val c = FollowKinds.parseSearch(resource("search_mclaren_f1.json")!!)
        assertEquals("Q849607", c.first().id)
        assertEquals("McLaren F1 team", c.first { it.id == "Q172030" }.matchText)
        assertEquals("association football club in London, England", FollowKinds.parseSearch(resource("search_arsenal.json")!!).first().description)
        assertTrue(FollowKinds.parseSearch("not json").isEmpty())
    }

    @Test
    fun cacheAndOverridesRoundTrip() {
        val cache = FollowKinds.Cache(
            names = mapOf("tottenham hotspur" to FollowKinds.Verdict(Kind.TEAM, "Q18741", 5L), "electric cars" to FollowKinds.Verdict(Kind.TOPIC, null, 6L)),
            classes = mapOf("Q135408445" to Kind.TEAM),
        )
        assertEquals(cache, FollowKinds.Cache.decode(cache.encode()))
        assertEquals(FollowKinds.Cache(), FollowKinds.Cache.decode("{broken"))
        // Kept by older rules (no "lookup" version, 2 Jan 2027: "Gaming" a place): asked again, people and teams aside.
        val old = JSONObject(cache.encode()).apply { remove("lookup") }.toString()
        assertEquals(cache.copy(names = cache.names.filterKeys { it == "tottenham hotspur" }), FollowKinds.Cache.decode(old))
        val overrides = mapOf("mazda" to Group.PEOPLE_TEAMS, "spurs" to Group.TOPICS)
        assertEquals(overrides, FollowKinds.decodeOverrides(FollowKinds.encodeOverrides(overrides)))
        assertEquals(FollowKinds.key("Tottenham  Hotspur!"), FollowKinds.key("tottenham hotspur"))
    }

    @Test
    fun namesAllowedPerRun() {
        // Sorted ahead of time, never on page open: the one-off job after an update may use mobile
        // data for its small batch; a refresh on mobile data does one name; a topic you just
        // followed is one lookup on any network; Lighter feed keeps batches to Wi-Fi.
        data class Row(val trigger: Trigger, val network: Network, val lighter: Boolean, val names: Int)
        listOf(
            Row(Trigger.INSTALL, Network.UNMETERED, false, FollowKinds.BATCH_NAMES),
            Row(Trigger.INSTALL, Network.METERED, false, FollowKinds.BATCH_NAMES),
            Row(Trigger.INSTALL, Network.METERED, true, 0),
            Row(Trigger.INSTALL, Network.NONE, false, 0),
            Row(Trigger.REFRESH, Network.UNMETERED, true, FollowKinds.BATCH_NAMES),
            Row(Trigger.REFRESH, Network.METERED, false, 1),
            Row(Trigger.REFRESH, Network.METERED, true, 0),
            Row(Trigger.ADDED, Network.METERED, true, 1),
            Row(Trigger.ADDED, Network.UNMETERED, false, 1),
            Row(Trigger.ADDED, Network.NONE, false, 0),
        ).forEach { r -> assertEquals(r.toString(), r.names, FollowKinds.namesAllowed(r.trigger, r.network, r.lighter)) }
    }

    @Test
    fun jobsScheduledAfterAnUpdateAndForLeftovers() {
        // After an update or the first launch: Wi-Fi now, any network a little later (whichever
        // runs first sorts everything). Names a refresh left waiting: Wi-Fi only.
        listOf(
            Trigger.INSTALL to listOf(JobPlan(true, 0L), JobPlan(false, FollowKinds.MOBILE_FALLBACK_DELAY_MS)),
            Trigger.REFRESH to listOf(JobPlan(true, 0L)),
        ).forEach { (trigger, jobs) -> assertEquals(trigger.toString(), jobs, FollowKinds.jobsFor(trigger)) }
        assertTrue(FollowKinds.MOBILE_FALLBACK_DELAY_MS > 0)
    }

    @Test
    fun placementGuessesFirstThenMovesToTheAnswer() {
        // Alex, 2 Jan 2027 (nightly 243): chips showed in Topics on first open, then hopped to People &
        // teams when Wikidata answered. Nightly 245 held names being looked up in a Sorting… group;
        // Alex (2 Jan 2027) wants sorting quick and invisible instead: a name not answered yet is placed
        // at once by the local guess (a sport word, a name you follow, the learning), looked up or not,
        // and moves to the answer's section if that differs (the page animates the move). An answer,
        // a query or your choice decides outright.
        val team = FollowKinds.Verdict(Kind.TEAM, "Q18741")
        val person = FollowKinds.Verdict(Kind.PERSON, "Q1")
        val company = FollowKinds.Verdict(Kind.COMPANY, "Q26777551")
        val topic = FollowKinds.Verdict(Kind.TOPIC, null)
        data class Row(val name: String, val answer: FollowKinds.Verdict, val followed: Boolean, val guess: Group, val answered: Group, val override: Group? = null)
        val rows = listOf(
            // Guess right first time: no move.
            Row("McLaren F1", team, followed = false, guess = Group.PEOPLE_TEAMS, answered = Group.PEOPLE_TEAMS),
            Row("Lando Norris", person, followed = true, guess = Group.PEOPLE_TEAMS, answered = Group.PEOPLE_TEAMS),
            Row("Electric cars", topic, followed = false, guess = Group.TOPICS, answered = Group.TOPICS),
            Row("JLR", company, followed = false, guess = Group.TOPICS, answered = Group.TOPICS),
            // Guess wrong: placed in Topics, then moves to People & teams when Wikidata answers.
            Row("Tottenham Hotspur", team, followed = false, guess = Group.TOPICS, answered = Group.PEOPLE_TEAMS),
            // Queries are never looked up; your choice always wins, before and after an answer.
            Row("Spurs OR Tottenham", topic, followed = false, guess = Group.TOPICS, answered = Group.TOPICS),
            Row("Mazda", company, followed = false, guess = Group.PEOPLE_TEAMS, answered = Group.PEOPLE_TEAMS, override = Group.PEOPLE_TEAMS),
        )
        rows.forEach { r ->
            val overrides = r.override?.let { mapOf(FollowKinds.key(r.name) to it) } ?: emptyMap()
            fun placed(cache: FollowKinds.Cache) =
                FollowKinds.placement(FollowKinds.classify(r.name, cache, overrides, learnedName = r.followed), FollowKinds.needsLookup(r.name, cache), r.followed)
            // Not answered yet (being looked up or not, there is no "sorting" state): the guess, a real section.
            assertEquals("$r guess", r.guess, placed(FollowKinds.Cache()))
            // Answered: the answer's section (a move when it differs from the guess).
            assertEquals("$r answered", r.answered, placed(FollowKinds.Cache(names = mapOf(FollowKinds.key(r.name) to r.answer))))
        }
    }

    @Test
    fun followedAsNameNeedsEveryWordPinned() {
        val keys = FollowKinds.entityKeys("Ada Example")
        assertTrue(FollowKinds.followedAsName("Ada Example", InterestModel(interests = keys.associateWith { Interest(pinned = true) })))
        assertFalse(FollowKinds.followedAsName("Ada Example", InterestModel(interests = keys.associateWith { Interest(long = 0.5) })))
        assertFalse(FollowKinds.followedAsName("Ada Example", InterestModel()))
    }
}
