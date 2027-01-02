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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryDedupeTest {

    private fun item(
        id: String,
        title: String,
        link: String,
        publisher: String = "Example News",
        google: Boolean = false,
        source: String = if (google) "top:uk" else "example",
    ) = FeedItem(
        id = id,
        sourceId = source,
        topic = "News",
        title = title,
        link = link,
        publisher = publisher,
        publisherSite = "https://news.example.com",
        publishedAt = 1_800_000_000_000L,
        imageUrl = "https://img.example.com/$id.jpg",
        fromGoogleNews = google,
    )

    private val headline = "The rising cost of running - are marathons worth it?"

    @Test
    fun articleKeysIgnoreWwwQueryTrailingSlashAndAmp() {
        assertEquals("news.example.com/a/b", StoryDedupe.articleKey("https://www.news.example.com/a/b/?at_medium=rss#x"))
        assertEquals("news.example.com/a/b", StoryDedupe.articleKey("https://amp.news.example.com/a/b/amp"))
        assertNull(StoryDedupe.articleKey("https://news.google.com/rss/articles/CBMiAbCdEfGh"))
        assertNull(StoryDedupe.articleKey("https://news.example.com/"))
    }

    @Test
    fun theSameStoryOnTwoCardsShowsOnce() {
        val rss = item("a", headline, "https://news.example.com/articles/123")
        // The Google News copy that borrowed the publisher's link and picture.
        val google = item("g", headline, "https://news.example.com/articles/123?at_medium=RSS", google = true)
        val other = item("b", "Something else entirely happened in the town today", "https://news.example.com/articles/456")
        val out = StoryDedupe.cards(listOf(FeedCluster(rss), FeedCluster(other), FeedCluster(google)), topStoriesMin = 3)
        assertEquals(listOf("a", "b"), out.map { it.id })
    }

    @Test
    fun aResolvedGoogleLinkAndTheSameHeadlineFromAnotherFeedCountToo() {
        val rss = item("a", headline, "https://news.example.com/articles/123")
        val google = item("g", "$headline - Example News", "https://news.google.com/rss/articles/CBMiXyZ123456", google = true)
        val resolved = mapOf("g" to "https://news.example.com/articles/123")
        val byUrl = StoryDedupe.cards(listOf(FeedCluster(rss), FeedCluster(google)), 3) { resolved[it.id] }
        assertEquals(listOf("a"), byUrl.map { it.id })
        // Unresolved: the headline (Google's " - Outlet" removed) still matches.
        val byHeadline = StoryDedupe.cards(listOf(FeedCluster(rss), FeedCluster(google)), 3)
        assertEquals(listOf("a"), byHeadline.map { it.id })
    }

    @Test
    fun aCardWhoseLeadRepeatsKeepsItsOtherStories() {
        val first = item("a", headline, "https://news.example.com/articles/123")
        val repeat = item("a2", headline, "https://news.example.com/articles/123", publisher = "Other")
        val fresh = item("c", "A different report on marathon costs from another outlet", "https://other.example.org/c", publisher = "Other")
        val out = StoryDedupe.cards(listOf(FeedCluster(first), FeedCluster(repeat, listOf(fresh))), 3)
        assertEquals(listOf("a", "c"), out.map { it.id })
        assertEquals(emptyList<FeedItem>(), out[1].others)
    }

    @Test
    fun withinACardOnlyTheSameArticleOrOutletHeadlineGoes() {
        val lead = item("a", headline, "https://news.example.com/articles/123")
        val syndicated = item("s", headline, "https://other.example.org/s", publisher = "Other Outlet")
        val sameOutlet = item("d", headline, "https://news.example.com/live/999")
        val out = StoryDedupe.cards(listOf(FeedCluster(lead, listOf(syndicated, sameOutlet))), 3)
        assertEquals(listOf("a", "s"), out.single().items.map { it.id })
    }

    @Test
    fun theTopStoriesCardNeverTakesAStoryFromAnOrdinaryCard() {
        val heads = (1..3).map { item("t$it", "Top story number $it about something important", "https://news.example.com/top/$it", google = true) }
        val later = item("x", "Top story number 2 about something important", "https://news.example.com/top/2")
        val top = FeedCluster(heads.first(), heads.drop(1), topStories = true)
        val out = StoryDedupe.cards(listOf(top, FeedCluster(later)), topStoriesMin = 3)
        // The ordinary card keeps its story; the Top stories card, down to two headlines, goes.
        assertEquals(listOf("x"), out.map { it.id })
    }

    // ---- January 2027: no duplicates anywhere ----

    @Test
    fun nearIdenticalHeadlinesFromTwoOutletsShowOnce() {
        val mine = item("a", "Chancellor unveils sweeping pension reforms in budget statement", "https://news.example.com/a")
        val other = item("b", "Chancellor unveils sweeping pension reforms in Budget statement - Other Times", "https://other.example.org/b", publisher = "Other Times")
        val out = StoryDedupe.dedupe(listOf(FeedCluster(mine), FeedCluster(other)), 3)
        assertEquals(listOf("a"), out.cards.map { it.id })
        assertTrue((out.dropped[StoryDedupe.Reason.SIMILAR_HEADLINE] ?: 0) + (out.dropped[StoryDedupe.Reason.SAME_HEADLINE] ?: 0) == 1)
        // Different numbers keep two stories apart.
        val day2 = item("d2", "Ashes third test day 2 report from Sydney cricket ground", "https://news.example.com/d2")
        val day3 = item("d3", "Ashes third test day 3 report from Sydney cricket ground", "https://news.example.com/d3")
        assertFalse(StoryDedupe.similar(StoryDedupe.headlineTokens(day2.title), StoryDedupe.headlineTokens(day3.title)))
        assertEquals(2, StoryDedupe.dedupe(listOf(FeedCluster(day2), FeedCluster(day3)), 3).cards.size)
    }

    @Test
    fun theSameGoogleNewsStoryInTheHeadlinesAndASectionShowsOnce() {
        val link = "https://news.google.com/rss/articles/CBMiSameStory0001"
        val headline = item("h", "Storm warning issued for the whole north west tonight", link, google = true, source = TopStories.HEADLINES_ID)
        val section = item("s", "Weather: storm warning for north west tonight", link, google = true, source = "top:world")
        val out = StoryDedupe.dedupe(listOf(FeedCluster(headline), FeedCluster(section)), 3)
        assertEquals(listOf("h"), out.cards.map { it.id })
        assertEquals(1, out.dropped[StoryDedupe.Reason.SAME_GOOGLE_STORY])
    }

    @Test
    fun relatedSearchAndTopStoryCandidatesDedupeAgainstYourSources() {
        // The candidates rank above your own story, yet your source keeps it.
        val top = item("t", headline, "https://news.google.com/rss/articles/CBMiTopCopy000001", google = true)
        val hunted = item("r", "$headline - Example News", "https://news.google.com/rss/articles/CBMiHuntCopy00001", google = true, source = "rel:marathons")
        val mine = item("m", headline, "https://news.example.com/articles/123")
        val out = StoryDedupe.dedupe(listOf(FeedCluster(top), FeedCluster(hunted), FeedCluster(mine)), 3)
        assertEquals(listOf("m"), out.cards.map { it.id })
        assertEquals(2, out.dropped[StoryDedupe.Reason.SAME_HEADLINE])
    }

    @Test
    fun aStorySeenInTheTopStoriesCardNeverComesBackAsAFeedCard() {
        val seenInCard = item("x", headline, "https://news.example.com/articles/123")
        val joined = item("y", "A different report on marathon costs from another outlet", "https://other.example.org/y", publisher = "Other")
        val shown = StoryDedupe.keys(seenInCard).toSet()
        val out = StoryDedupe.dedupe(listOf(FeedCluster(seenInCard), FeedCluster(item("x2", headline, "https://news.example.com/articles/123?x=1"), listOf(joined))), 3, shownInCard = shown)
        // The event's card keeps only what joined it since; the repeat goes.
        assertEquals(listOf("y"), out.cards.flatMap { c -> c.items.map { it.id } })
        assertEquals(2, out.dropped[StoryDedupe.Reason.SHOWN_EARLIER])
    }

    @Test
    fun theTopStoriesCardTakesASpareWhenAHeadlineIsAlreadyAFeedCard() {
        val heads = (1..3).map { item("t$it", "Top story number $it about something important", "https://news.example.com/top/$it", google = true) }
        val spare = item("t4", "An entirely separate fourth headline about the economy", "https://news.example.com/top/4", google = true)
        val feed = item("x", "Top story number 2 about something important", "https://news.example.com/top/2")
        val card = FeedCluster(heads.first(), heads.drop(1), topStories = true, spares = listOf(spare))
        val out = StoryDedupe.dedupe(listOf(FeedCluster(feed), card), 3)
        val top = out.cards.single { it.topStories }
        assertEquals(listOf("t1", "t3", "t4"), top.items.map { it.id })
        assertEquals(1, out.dropped[StoryDedupe.Reason.IN_FEED])
        // The card and the feed share no story.
        val feedKeys = out.cards.filter { !it.topStories }.flatMap { c -> c.items.flatMap { StoryDedupe.keys(it) } }.toSet()
        assertTrue(top.items.none { i -> StoryDedupe.keys(i).any { it in feedKeys } })
    }
    /**
     * One outlet's story under two headlines: its own feed gives the page's `<title>` and a subtitle,
     * Google News the og:title, and Google's copy learns its URL and picture only from the lookup.
     * From a phone report (2 Jan 2027): two Android Police cards, same picture, "5 unconventional
     * Android keyboards worth trying" / "I got tired of QWERTY, so I tried these 5 weird Android
     * keyboards", diagnostics "duplicates removed: same article link 1".
     */
    @Test
    fun theSamePictureFromOneOutletIsOneStory() {
        val hour = 60 * 60_000L
        val t = 1_800_000_000_000L
        val pic = "https://static0.anpoimages.com/wordpress/wp-content/uploads/wm/2025/10/qwerty-mini-keyboard-text.JPG"
        // A Google News topic you follow, not the Top stories pool: ranked like your own feeds.
        fun story(id: String, title: String, publisher: String, image: String?, at: Long = t, summary: String? = null, google: Boolean = false) =
            item(id, title, if (google) "https://news.google.com/rss/articles/CBMi$id" else "https://$id.example.com/a", publisher, google, source = "example")
                .copy(imageUrl = if (google) null else image, publishedAt = at, summary = summary)
        data class Row(val name: String, val first: FeedItem, val second: FeedItem, val looked: String?, val kept: List<String>, val summary: String? = null)
        val rss = story("rss", "5 unconventional Android keyboards worth trying", "Android Police", pic, summary = "Typing, but make it weird")
        val gn = story("gn", "I got tired of QWERTY, so I tried these 5 weird Android keyboards - Android Police", "Android Police", null, google = true)
        val rows = listOf(
            // The real case: the og:image the lookup found carries a size query.
            Row("feed copy first", rss, gn, "$pic?w=1600&h=900&fit=crop", listOf("rss"), "Typing, but make it weird"),
            // Google's copy ranked first stays where it is and takes the subtitle.
            Row("Google copy first", gn, rss, pic, listOf("gn"), "Typing, but make it weird"),
            Row("WordPress size suffix", rss, gn, pic.replace(".JPG", "-1600x900.JPG"), listOf("rss"), "Typing, but make it weird"),
            Row("picture not looked up yet", rss, gn, null, listOf("rss", "gn")),
            Row("another outlet's story with the same picture", rss,
                story("other", "Keyboard apps we liked this year", "Other Outlet", pic), null, listOf("rss", "other")),
            Row("the outlet reuses the picture two days later", rss,
                story("later", "The best Android keyboards for one-handed typing", "Android Police", pic, at = t + 48 * hour), null, listOf("rss", "later")),
            Row("a logo picture", story("logo1", "Phone prices rise again this spring", "Android Police", "https://a.example.com/site-logo.png"),
                story("logo2", "Tablet sales fall for a third quarter", "Android Police", "https://a.example.com/site-logo.png"), null, listOf("logo1", "logo2")),
        )
        for (r in rows) {
            val out = StoryDedupe.dedupe(listOf(FeedCluster(r.first), FeedCluster(r.second)), 3, picture = { it.imageUrl ?: r.looked.takeIf { _ -> it.fromGoogleNews } })
            assertEquals(r.name, r.kept, out.cards.map { it.id })
            assertEquals(r.name, if (r.kept.size == 1) 1 else null, out.dropped[StoryDedupe.Reason.SAME_PICTURE])
            r.summary?.let { assertEquals(r.name, it, out.cards.single().lead.summary) }
        }
        // A picture three different headlines of one outlet share is a placeholder, whatever its name.
        val same = "https://a.example.com/uploads/header.jpg"
        val three = (1..3).map { story("h$it", listOf("Phone prices rise again this spring", "Tablet sales fall for a third quarter", "Watch makers cut prices before the summer")[it - 1], "Android Police", same) }
        assertEquals(3, StoryDedupe.dedupe(three.map { FeedCluster(it) }, 3).cards.size)
    }
}
