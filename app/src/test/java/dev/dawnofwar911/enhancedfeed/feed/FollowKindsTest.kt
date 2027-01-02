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
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Placement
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
import org.junit.Assert.assertNotEquals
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
    fun jaguarIsTheCarMarqueNotTheCat() {
        // Same-case label first: "Jaguar" (the marque), not "jaguar" (the animal).
        val v = lookup("Jaguar")
        assertEquals(Kind.COMPANY, v.kind)
        assertEquals("Q21170490", v.id)
        assertEquals(Group.TOPICS, classify("Jaguar", v).group)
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
    fun placementNeverShowsANameBeingLookedUpInTopics() {
        // Alex, 2 Jan 2027 (nightly 243): chips showed in Topics on first open, then hopped to People &
        // teams when Wikidata answered. A name still being looked up waits in Sorting…; one waiting
        // with no lookup running gets the local guess; an answer, a query or your choice decides.
        val team = FollowKinds.Verdict(Kind.TEAM, "Q18741")
        val company = FollowKinds.Verdict(Kind.COMPANY, "Q26777551")
        data class Row(val name: String, val verdict: FollowKinds.Verdict?, val lookingUp: Boolean, val followed: Boolean, val expected: Placement, val override: Group? = null)
        val rows = listOf(
            Row("Tottenham Hotspur", null, lookingUp = true, followed = false, expected = Placement.SORTING),
            Row("Electric cars", null, lookingUp = true, followed = false, expected = Placement.SORTING),
            Row("Lando Norris", null, lookingUp = true, followed = true, expected = Placement.SORTING),
            // Not being looked up (offline, Lighter feed): the local guess.
            Row("McLaren F1", null, lookingUp = false, followed = false, expected = Placement.PEOPLE_TEAMS),
            Row("Lando Norris", null, lookingUp = false, followed = true, expected = Placement.PEOPLE_TEAMS),
            Row("Electric cars", null, lookingUp = false, followed = false, expected = Placement.TOPICS),
            // Answered: where the answer says, even if a lookup is somehow marked running.
            Row("Tottenham Hotspur", team, lookingUp = true, followed = false, expected = Placement.PEOPLE_TEAMS),
            Row("JLR", company, lookingUp = false, followed = false, expected = Placement.TOPICS),
            Row("Electric cars", FollowKinds.Verdict(Kind.TOPIC, null), lookingUp = false, followed = false, expected = Placement.TOPICS),
            // Queries are never looked up; your choice always wins.
            Row("Spurs OR Tottenham", null, lookingUp = true, followed = false, expected = Placement.TOPICS),
            Row("Mazda", null, lookingUp = true, followed = false, expected = Placement.PEOPLE_TEAMS, override = Group.PEOPLE_TEAMS),
        )
        rows.forEach { r ->
            val cache = FollowKinds.Cache(names = r.verdict?.let { mapOf(FollowKinds.key(r.name) to it) } ?: emptyMap())
            val overrides = r.override?.let { mapOf(FollowKinds.key(r.name) to it) } ?: emptyMap()
            val c = FollowKinds.classify(r.name, cache, overrides, learnedName = r.followed)
            val got = FollowKinds.placement(c, FollowKinds.needsLookup(r.name, cache), r.lookingUp, r.followed)
            assertEquals(r.toString(), r.expected, got)
            // The rule itself: no unclassified chip being looked up is shown in Topics.
            if (r.lookingUp && r.override == null && FollowKinds.needsLookup(r.name, cache)) assertNotEquals(r.toString(), Placement.TOPICS, got)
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
