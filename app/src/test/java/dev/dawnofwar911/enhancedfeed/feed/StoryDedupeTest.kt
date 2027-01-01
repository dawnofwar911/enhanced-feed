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
import org.junit.Assert.assertNull
import org.junit.Test

class StoryDedupeTest {

    private fun item(
        id: String,
        title: String,
        link: String,
        publisher: String = "Example News",
        google: Boolean = false,
    ) = FeedItem(
        id = id,
        sourceId = if (google) "top:uk" else "example",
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
}
