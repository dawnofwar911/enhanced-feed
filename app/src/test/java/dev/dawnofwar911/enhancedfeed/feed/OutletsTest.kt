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

import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Outlet-level mutes (Outlets): a muted section of a multi-outlet website leaves the others alone. */
class OutletsTest {
    private val now = 1_767_000_000_000L
    private val multi = Outlets.BUILT_IN_MULTI

    private val bbcNews = FeedSource.rss("https://feeds.bbci.co.uk/news/rss.xml", "BBC News", "UK news", "https://www.bbc.co.uk/news")
    private val bbcTech = FeedSource.rss("https://feeds.bbci.co.uk/news/technology/rss.xml", "BBC News · Technology", "Technology", "https://www.bbc.co.uk/news/technology")
    private val bbcSport = FeedSource.rss("https://feeds.bbci.co.uk/sport/football/rss.xml", "BBC Sport · Football", "Football", "https://www.bbc.co.uk/sport/football")

    /** What the ranker checks for a story (FeedRanker.storyKeys without the entities). */
    private fun story(publisher: String, vararg urls: String?, site: String? = null) =
        StoryKeys("News", "src", publisher, site = site ?: Outlets.host(urls.firstOrNull()), sections = Outlets.storySections(urls.toList(), multi))

    private fun mute(outlet: Outlets.Outlet): InterestModel =
        Outlets.muteKeys(outlet).fold(InterestModel()) { m, k -> m.mute(k, true, now, Outlets.label(outlet), fromStory = true) }

    private fun hidden(m: InterestModel, s: StoryKeys) = m.storyLog(s, now) == null

    @Test
    fun sectionsAndBrands() {
        assertEquals("news", Outlets.section("https://www.bbc.co.uk/news/articles/c123"))
        assertEquals("sport", Outlets.section("https://www.bbc.co.uk/sport/football/articles/c456"))
        // An edition part isn't a section.
        assertEquals("film", Outlets.section("https://www.theguardian.com/uk/film"))
        assertEquals("football", Outlets.section("https://www.theguardian.com/football/2027/jan/02/match-report"))
        assertNull(Outlets.section("https://www.bbc.co.uk"))
        assertEquals("bbc", Outlets.brand("www.bbc.co.uk"))
        assertEquals("theguardian", Outlets.brand("theguardian.com"))
        assertTrue(Outlets.isBrandOnly("The Guardian", "theguardian.com"))
        assertTrue(Outlets.isBrandOnly("Guardian", "theguardian.com"))
        assertTrue(Outlets.isBrandOnly("BBC", "bbc.co.uk"))
        assertFalse(Outlets.isBrandOnly("BBC News", "bbc.co.uk"))
        assertEquals("UK news", Outlets.sectionLabel("uk-news"))
    }

    @Test
    fun mutingBbcNewsKeepsBbcSport() {
        // Muted from a BBC News story (RSS).
        val outlet = Outlets.of("BBC News", listOf(bbcTech.siteUrl, "https://www.bbc.co.uk/news/articles/c123"), multi)
        assertEquals(Outlets.Outlet("BBC News", "bbc.co.uk", "news", multi = true), outlet)
        assertEquals(listOf("p:bbc news", "w:bbc.co.uk/news"), Outlets.muteKeys(outlet))
        val m = mute(outlet)
        // BBC News from any feed or Google News is hidden…
        assertTrue(hidden(m, story("BBC News", "https://www.bbc.co.uk/news", "https://www.bbc.co.uk/news/articles/c9")))
        assertTrue(hidden(m, story("BBC News", "https://www.bbc.co.uk")))
        // …and a Google News "BBC" story whose article is under /news.
        assertTrue(hidden(m, story("BBC", "https://www.bbc.co.uk", "https://www.bbc.co.uk/news/articles/c10")))
        // BBC Sport isn't, by name or by address.
        assertFalse(hidden(m, story("BBC Sport", "https://www.bbc.co.uk/sport/football", "https://www.bbc.co.uk/sport/football/articles/c7")))
        assertFalse(hidden(m, story("BBC Sport", "https://www.bbc.co.uk")))
        // Nor is a Google News "BBC" story with no known article (it could be either).
        assertFalse(hidden(m, story("BBC", "https://www.bbc.co.uk")))
        // Only BBC News feeds are switched off.
        val sources = listOf(bbcNews, bbcTech, bbcSport)
        assertEquals(listOf(bbcNews, bbcTech), FollowsAndMutes.matchingFeeds(sources, bbcTech.id, outlet, multi))
    }

    @Test
    fun guardianSectionsAreSeparate() {
        val film = FeedSource.rss("https://www.theguardian.com/uk/film/rss", "The Guardian · Film", "Film & TV", "https://www.theguardian.com/uk/film")
        val football = FeedSource.rss("https://www.theguardian.com/football/rss", "The Guardian · Football", "Football", "https://www.theguardian.com/football")
        val outlet = Outlets.of("The Guardian", listOf(film.siteUrl, "https://www.theguardian.com/film/2027/jan/02/review"), multi)
        // The name is only the brand, so the section is the outlet.
        assertEquals(listOf("w:theguardian.com/film"), Outlets.muteKeys(outlet))
        assertEquals("The Guardian · Film", Outlets.label(outlet))
        val m = mute(outlet)
        assertTrue(hidden(m, story("The Guardian", film.siteUrl, "https://www.theguardian.com/film/2027/jan/02/review")))
        assertFalse(hidden(m, story("The Guardian", football.siteUrl, "https://www.theguardian.com/football/2027/jan/02/report")))
        assertFalse(hidden(m, story("The Guardian", "https://www.theguardian.com/uk-news/2027/jan/02/story")))
        assertFalse(hidden(m, story("The Guardian", "https://www.theguardian.com")))
        assertEquals(listOf(film), FollowsAndMutes.matchingFeeds(listOf(film, football), film.id, outlet, multi))
    }

    @Test
    fun singleOutletWebsiteStillMutesTheWholeSite() {
        val outlet = Outlets.of("Example News", listOf("https://www.example.com/news"), multi)
        assertFalse(outlet.multi)
        assertEquals(listOf("p:example news", "w:example.com"), Outlets.muteKeys(outlet))
        assertEquals(FollowsAndMutes.storyMuteKeys("Example News", "example.com"), Outlets.muteKeys(outlet))
        val m = mute(outlet)
        assertTrue(hidden(m, story("Example", "https://example.com/world/a-story")))
        assertTrue(hidden(m, story("Example News", "https://www.example.com/sport/b-story")))
        assertFalse(hidden(m, story("Other", "https://other.example")))
        val feeds = listOf(
            FeedSource.rss("https://example.com/a.xml", "Example News · World", "World", "https://www.example.com/world"),
            FeedSource.rss("https://other.example/feed", "Other", "World", "https://other.example"),
        )
        assertEquals(listOf(feeds[0]), FollowsAndMutes.matchingFeeds(feeds, null, outlet, multi))
    }

    @Test
    fun googleNewsNameVariants() {
        assertEquals(InterestKeys.outletName("The Guardian"), InterestKeys.outletName("Guardian"))
        assertEquals(InterestKeys.outletName("BBC.com"), InterestKeys.outletName("BBC"))
        assertEquals(InterestKeys.outletName("Sky News"), InterestKeys.outletName("sky  news"))
        assertFalse(InterestKeys.outletName("BBC Sport") == InterestKeys.outletName("BBC News"))
        assertFalse(InterestKeys.outletName("BBC") == InterestKeys.outletName("BBC News"))
        // A name mute covers its spellings, but not another outlet that shares a word.
        val m = InterestModel().mute(InterestKeys.publisher("BBC News"), true, now, "BBC News", fromStory = true)
        assertNull(m.storyLog(StoryKeys("News", "gnews:uk", "bbc news"), now))
        assertNotNull(m.storyLog(StoryKeys("News", "gnews:uk", "BBC Sport"), now))
        assertNotNull(m.storyLog(StoryKeys("News", "gnews:uk", "BBC"), now))
        val g = InterestModel().mute(InterestKeys.publisher("The Example Times"), true, now, "The Example Times")
        assertNull(g.storyLog(StoryKeys("News", "gnews:uk", "Example Times"), now))
        // A Google News "BBC Sport" story with only the home page: its name alone, never the whole site.
        val sport = Outlets.of("BBC Sport", listOf("https://www.bbc.co.uk"), multi)
        assertEquals(listOf("p:bbc sport"), Outlets.muteKeys(sport))
        // Distinct names on one website make it multi-outlet; spellings of one name don't.
        assertTrue(Outlets.distinctOutlets(listOf("BBC News", "BBC Sport")))
        assertFalse(Outlets.distinctOutlets(listOf("BBC", "BBC News", "bbc news")))
        assertTrue("bbc.co.uk" in Outlets.multiFromSources(listOf(bbcNews, bbcSport)))
        assertTrue(Outlets.multiFromSources(listOf(FeedSource.rss("https://example.com/a.xml", "Example", "World", "https://example.com"))).isEmpty())
    }

    @Test
    fun oldWholeWebsiteMutesBecomeTheirOutlet() {
        // 1.1.x: muting BBC News from a story muted the name and all of bbc.co.uk and switched its feed off.
        val old = InterestModel()
            .mute("p:bbc news", true, now, "BBC News", fromStory = true)
            .mute("w:bbc.co.uk", true, now, "BBC News", fromStory = true)
        val off = mapOf(bbcNews.id to listOf("p:bbc news", "w:bbc.co.uk"))
        val done = Outlets.migrate(old, off, listOf(bbcNews.copy(enabled = false), bbcSport), multi, now + 1)
        assertNull(done.model["w:bbc.co.uk"])
        assertTrue(done.model["w:bbc.co.uk/news"]!!.muted)
        assertTrue(done.model["w:bbc.co.uk/news"]!!.fromStory)
        assertTrue(done.model["p:bbc news"]!!.muted)
        assertEquals(setOf("p:bbc news", "w:bbc.co.uk/news"), done.storyOff.getValue(bbcNews.id).toSet())
        // BBC Sport shows again; BBC News stays hidden; still one row on the Muted page.
        assertFalse(hidden(done.model, story("BBC Sport", bbcSport.siteUrl, "https://www.bbc.co.uk/sport/football/articles/x")))
        assertTrue(hidden(done.model, story("BBC News", bbcNews.siteUrl)))
        assertEquals(1, FollowsAndMutes.mutedPublications(done.model).size)

        // From Google News (no feed): the outlet's own name stays, the whole website goes.
        val google = InterestModel()
            .mute("p:bbc news", true, now, "BBC News", fromStory = true)
            .mute("w:bbc.co.uk", true, now, "BBC News", fromStory = true)
        val g = Outlets.migrate(google, emptyMap(), emptyList(), multi, now + 1)
        assertNull(g.model["w:bbc.co.uk"])
        assertTrue(g.model["p:bbc news"]!!.muted)

        // Not known which section ("BBC" from Google News): kept exactly as it was.
        val unknown = InterestModel()
            .mute("p:bbc", true, now, "BBC", fromStory = true)
            .mute("w:bbc.co.uk", true, now, "BBC", fromStory = true)
        assertEquals(unknown, Outlets.migrate(unknown, emptyMap(), emptyList(), multi, now + 1).model)

        // A single-outlet website is left alone.
        val single = InterestModel().mute("w:example.com", true, now, "Example News", fromStory = true)
        assertEquals(single, Outlets.migrate(single, emptyMap(), emptyList(), multi, now + 1).model)
    }

    @Test
    fun oldGuardianMuteBecomesItsSection() {
        val film = FeedSource.rss("https://www.theguardian.com/uk/film/rss", "The Guardian · Film", "Film & TV", "https://www.theguardian.com/uk/film", enabled = false)
        val old = InterestModel()
            .mute("p:the guardian", true, now, "The Guardian", fromStory = true)
            .mute("w:theguardian.com", true, now, "The Guardian", fromStory = true)
        val done = Outlets.migrate(old, mapOf(film.id to listOf("p:the guardian", "w:theguardian.com")), listOf(film), multi, now + 1)
        assertNull(done.model["p:the guardian"])
        assertNull(done.model["w:theguardian.com"])
        assertEquals("The Guardian · Film", done.model["w:theguardian.com/film"]!!.label)
        assertEquals(listOf("w:theguardian.com/film"), done.storyOff.getValue(film.id))
    }
}
