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

import dev.dawnofwar911.enhancedfeed.learning.Interest
import dev.dawnofwar911.enhancedfeed.learning.InterestCodec
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Your feed vs Interests & learning (docs/SETTINGS.md): follows and mutes have one home in Your
 * feed, read from the one store, and survive Reset all learning and a backup.
 */
class FollowsAndMutesTest {
    private val now = 1_767_000_000_000L

    /** A model as an install from before this change could hold it (pins and mutes mixed with learning). */
    private val legacy = InterestModel(
        mapOf(
            "p:example news" to Interest(at = now, label = "Example News", muted = true),
            "t:celebrity" to Interest(at = now, label = "Celebrity", muted = true),
            "e:example" to Interest(at = now, label = "Example Rovers", muted = true),
            "e:rovers" to Interest(at = now, label = "Example Rovers", muted = true),
            "e:ada" to Interest(long = 0.4, at = now, label = "Ada Example", pinned = true),
            "t:formula 1" to Interest(at = now, label = "Formula 1", pinned = true),
            "t:technology" to Interest(long = 0.9, at = now, label = "Technology"),
            "t:football" to Interest(long = 0.7, at = now, label = "Football"),
            "p:tech daily" to Interest(long = 0.5, at = now, label = "Tech Daily"),
            "p:daily example" to Interest(long = 0.5, at = now, label = "Daily Example", pinned = true),
        ),
    )
    private val football = FeedSource.googleNews("Football")
    private val techDaily = FeedSource.rss("https://techdaily.example/feed", "Tech Daily", "Technology", "https://techdaily.example")

    @Test
    fun existingMutesShowInTheMutedPageGroupedByKind() {
        val muted = FollowsAndMutes.muted(legacy)
        assertEquals(3, muted.size)
        val pub = muted.single { it.kind == FollowsAndMutes.MuteKind.PUBLICATION }
        assertEquals("Example News", pub.label)
        assertEquals("Celebrity", muted.single { it.kind == FollowsAndMutes.MuteKind.TOPIC }.label)
        // A name's tokens are one row, and Unmute unmutes them all.
        val person = muted.single { it.kind == FollowsAndMutes.MuteKind.PERSON }
        assertEquals(setOf("e:example", "e:rovers"), person.keys.toSet())
        // Publications › Muted reads the same list.
        assertEquals(listOf(pub), FollowsAndMutes.mutedPublications(legacy))
        assertEquals(3 + 2, FollowsAndMutes.mutedCount(legacy, activeWords = 2))
    }

    @Test
    fun existingFollowsShowInYourFeed() {
        val sources = listOf(football, techDaily)
        assertEquals(listOf("Ada Example"), FollowsAndMutes.followedPeople(legacy, sources).map { it.label })
        // Followed from a card before follows became one kind: still a topic chip.
        assertEquals(listOf("Formula 1"), FollowsAndMutes.followedTopicsWithoutSource(legacy, sources).map { it.label })
        assertEquals(listOf("Daily Example"), FollowsAndMutes.followedOutlets(legacy).map { it.label })
        // Football (a topic that's on) + Formula 1 (pinned only).
        assertEquals(2, FollowsAndMutes.topicCount(legacy, sources))
        assertEquals(2 + 1 + 1, FollowsAndMutes.followedCount(legacy, sources))
        // Once Formula 1 is a topic source, it isn't counted twice.
        val withF1 = sources + FeedSource.googleNews("Formula 1")
        assertTrue(FollowsAndMutes.followedTopicsWithoutSource(legacy, withF1).isEmpty())
        assertEquals(2, FollowsAndMutes.topicCount(legacy, withF1))
    }

    @Test
    fun peopleAndTeamsAmongTopicsAreCountedThere() {
        val club = FeedSource.googleNews("Example Rovers")
        val maker = FeedSource.googleNews("Example Motors")
        val sources = listOf(football, club, maker, FeedSource.googleNews("Switched Off", enabled = false))
        val cache = FollowKinds.Cache(
            names = mapOf(
                FollowKinds.key("Example Rovers") to FollowKinds.Verdict(FollowKinds.Kind.TEAM, "Q1"),
                FollowKinds.key("Example Motors") to FollowKinds.Verdict(FollowKinds.Kind.COMPANY, "Q2"),
            ),
        )
        val kinds = FollowsAndMutes.topicKinds(InterestModel(), sources, cache, emptyMap())
        // Only topics that are on, each once.
        assertEquals(listOf(football.query, "Example Rovers", "Example Motors"), kinds.map { it.name })
        val people = FollowsAndMutes.peopleTopics(kinds)
        assertEquals(setOf("example rovers"), people)
        // The company stays a topic; the club counts with People & teams.
        assertEquals(2, FollowsAndMutes.topicCount(InterestModel(), sources, people))
        assertEquals(1, FollowsAndMutes.peopleCount(InterestModel(), sources, people))
        // Your choice moves it back.
        val moved = FollowsAndMutes.topicKinds(InterestModel(), sources, cache, mapOf(FollowKinds.key("Example Rovers") to FollowKinds.Group.TOPICS))
        assertTrue(FollowsAndMutes.peopleTopics(moved).isEmpty())
    }

    @Test
    fun placementsGuessThenFollowTheAnswer() {
        // The wiring for Topics, people & teams (the rule is FollowKindsTest's): the cache reaches
        // FollowKinds.placement by each topic's search in lower case; a name not answered yet gets
        // the local guess (a section, never held back) and the answer's section once it is kept.
        val club = FeedSource.googleNews("Example Rovers")
        val pending = FeedSource.googleNews("Example Thing")
        val cache = FollowKinds.Cache(names = mapOf(FollowKinds.key("Example Rovers") to FollowKinds.Verdict(FollowKinds.Kind.TEAM, "Q1")))
        val placements = FollowsAndMutes.placements(InterestModel(), listOf(club, pending), cache, emptyMap())
        assertEquals(FollowKinds.Group.PEOPLE_TEAMS, placements["example rovers"])
        assertEquals(FollowKinds.Group.TOPICS, placements["example thing"])
        val answered = FollowKinds.Cache(names = cache.names + (FollowKinds.key("Example Thing") to FollowKinds.Verdict(FollowKinds.Kind.PERSON, "Q2")))
        assertEquals(FollowKinds.Group.PEOPLE_TEAMS, FollowsAndMutes.placements(InterestModel(), listOf(pending), answered, emptyMap())["example thing"])
    }

    @Test
    fun yourInterestsListsOnlyWhatWasLearned() {
        val rows = FollowsAndMutes.learned(legacy, listOf(football, techDaily), now)
        val labels = rows.map { it.label }
        // Technology is learned; Football is one of your topics (a follow); pins and mutes are in Your feed.
        assertTrue("Technology" in labels)
        assertFalse("Football" in labels)
        assertFalse("Formula 1" in labels)
        assertFalse("Ada Example" in labels)
        assertFalse("Example News" in labels)
        assertFalse("Celebrity" in labels)
        assertTrue(rows.none { it.pinned || it.muted })
        // An outlet that's already a publication has no Follow; a topic does.
        assertFalse(FollowsAndMutes.canFollow(rows.single { it.label == "Tech Daily" }, listOf(techDaily)))
        assertTrue(FollowsAndMutes.canFollow(rows.single { it.label == "Technology" }, listOf(techDaily)))
        assertEquals(listOf("Technology", "Tech Daily"), FollowsAndMutes.strongest(rows, 2))
    }

    @Test
    fun resetAllLearningKeepsFollowsAndMutes() {
        val marked = legacy.mute("p:example news", true, now, "Example News", fromStory = true)
        val reset = marked.keepChoices(now + 1)
        assertNull(reset["t:technology"])
        assertNull(reset["p:tech daily"])
        assertTrue(reset["e:ada"]!!.pinned)
        assertEquals(0.0, reset["e:ada"]!!.long, 0.0)
        assertTrue(reset["t:celebrity"]!!.muted)
        assertTrue(reset["p:example news"]!!.fromStory)
        assertEquals(FollowsAndMutes.muted(marked), FollowsAndMutes.muted(reset))
        assertEquals(FollowsAndMutes.followedPeople(marked, emptyList()), FollowsAndMutes.followedPeople(reset, emptyList()))
    }

    @Test
    fun mutedFromAStoryIsMarkedAndSurvivesTheCodec() {
        val m = InterestModel().mute("p:example news", true, now, "Example News", fromStory = true)
            .mute(InterestKeys.site("www.example.com"), true, now, "Example News", fromStory = true)
        assertTrue(m["p:example news"]!!.fromStory)
        val back = InterestCodec.decode(InterestCodec.encode(m))!!
        assertTrue(back["p:example news"]!!.fromStory)
        // Name and website are one row, marked.
        val row = FollowsAndMutes.muted(back).single()
        assertEquals(setOf("p:example news", "w:example.com"), row.keys.toSet())
        assertTrue(row.fromStory)
        // Unmuting clears the mark; following unmutes and clears it too.
        assertFalse(m.mute("p:example news", false, now)["p:example news"]?.fromStory ?: false)
        assertFalse(m.pin("p:example news", true, now)["p:example news"]!!.fromStory)
        // A mute from Your interests keeps an earlier "from a story" mark.
        assertTrue(m.mute("p:example news", true, now)["p:example news"]!!.fromStory)
    }

    @Test
    fun aMutedSiteHidesItsStoriesFromAnyFeed() {
        val m = InterestModel().mute(InterestKeys.site("example.com"), true, now, "Example News", fromStory = true)
        // A Google News story naming the outlet differently is hidden by its website.
        val google = StoryKeys("Technology", "gnews:technology", "Example", site = "example.com")
        assertNull(m.storyLog(google, now))
        assertEquals(0.0, m.storyMultiplier(google, now), 0.0)
        // Another site isn't.
        assertNotNull(m.storyLog(StoryKeys("Technology", "gnews:technology", "Other", site = "other.example"), now))
        // The site key is never learned.
        assertFalse(google.allKeys().any { it.startsWith(InterestKeys.SITE) })
    }

    @Test
    fun dontShowStoriesFromSwitchesOffMatchingFeeds() {
        val bbc = FeedSource.rss("https://feeds.example.com/news.xml", "Example News · World", "World", "https://www.example.com/news")
        val other = FeedSource.rss("https://other.example/feed", "Other", "World", "https://other.example")
        val off = FeedSource.rss("https://example.com/off.xml", "Example News · Off", "World", "https://example.com").copy(enabled = false)
        val sources = listOf(bbc, other, off)
        // A Google News story: matched by name or website; feeds already off are left alone.
        assertEquals(listOf(bbc), FollowsAndMutes.matchingFeeds(sources, null, "Example News", "example.com"))
        // An RSS story: its own feed at least.
        assertEquals(listOf(other), FollowsAndMutes.matchingFeeds(sources, other.id, "Other", null))
        assertEquals(listOf("p:example news", "w:example.com"), FollowsAndMutes.storyMuteKeys("Example News", "example.com"))
        assertEquals(emptyList<String>(), FollowsAndMutes.storyMuteKeys(" ", null))
    }

    @Test
    fun lessTurnsAnInterestDown() {
        val m = legacy.less(listOf("t:technology"), "Technology", now)
        assertTrue(m.score("t:technology", now) < legacy.score("t:technology", now))
    }

    @Test
    fun backupCarriesFollowsAndAllMutes() {
        val meta = Backup.Meta("1.0.0-abc1234", 150, now)
        val choices = listOf(
            Backup.Choice("t:formula 1", "Formula 1", follow = true),
            Backup.Choice("e:ada", "Ada Example", follow = true),
            Backup.Choice("p:example news", "Example News", follow = false, fromStory = true),
            Backup.Choice("w:example.com", "Example News", follow = false, fromStory = true),
            Backup.Choice("t:celebrity", "Celebrity", follow = false),
        )
        val content = Backup.Content(emptyMap(), null, null, emptyList(), choices = choices)
        val parsed = Backup.decode(Backup.encode(content, meta)) as Backup.Parsed.Ok
        assertEquals(choices, parsed.content.choices)
        val p = Backup.preview(parsed)
        assertEquals(2, p.follows)
        assertEquals(3, p.mutes)
        // The learned scores never go in.
        assertFalse(Backup.encode(content, meta).contains("\"short\""))
    }

    @Test
    fun aHandEditedBackupCanOnlyRestoreRealChoices() {
        val o = JSONObject(Backup.encode(Backup.Content(emptyMap(), null, null, emptyList()), Backup.Meta("x", 1, now)))
        o.put(
            "choices",
            org.json.JSONArray()
                .put(JSONObject().put("key", "t:space").put("label", "Space").put("state", "follow"))
                .put(JSONObject().put("key", "update_channel").put("label", "x").put("state", "mute"))
                .put(JSONObject().put("key", "e:ada").put("label", "Ada").put("state", "maybe"))
                .put(JSONObject().put("key", "t:space").put("label", "Dup").put("state", "mute")),
        )
        val parsed = Backup.decode(o.toString()) as Backup.Parsed.Ok
        assertEquals(listOf(Backup.Choice("t:space", "Space", follow = true)), parsed.content.choices)
        // An older backup has none, and restoring it leaves your follows and mutes alone.
        val old = Backup.decode(Backup.encode(Backup.Content(emptyMap(), null, null, emptyList()), Backup.Meta("x", 1, now))) as Backup.Parsed.Ok
        assertNull(old.content.choices)
    }
}
