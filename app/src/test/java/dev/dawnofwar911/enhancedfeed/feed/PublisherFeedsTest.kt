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

class PublisherFeedsTest {

    private fun entry(title: String, link: String, image: String?) =
        FeedParser.Entry(title = title, link = link, publishedAt = null, imageUrl = image, sourceName = null, sourceUrl = null)

    private val entries = listOf(
        entry("Energy price cap jumps and may not fall for some time yet", "https://news.sky.com/story/energy-price-cap-jumps-13628978", "https://example.org/a.jpg"),
        entry("Trade row deepens as tariffs on car parts are raised again", "https://news.sky.com/story/trade-row-13629038", "https://example.org/b.jpg"),
        entry("A story the feed gave no picture for at all today", "https://news.sky.com/story/no-picture-1", null),
    )

    @Test
    fun knownPublishersOnly() {
        assertTrue(PublisherFeeds.feedsFor("news.sky.com").isNotEmpty())
        assertTrue(PublisherFeeds.feedsFor("NEWS.SKY.COM").all { it.startsWith("https://feeds.skynews.com/") })
        assertTrue(PublisherFeeds.feedsFor("www.example.com").isEmpty())
        assertTrue(PublisherFeeds.feedsFor(null).isEmpty())
    }

    @Test
    fun matchesTheSameArticleWhateverTheQueryOrScheme() {
        assertEquals("https://example.org/b.jpg", PublisherFeeds.match(entries, "http://www.news.sky.com/story/trade-row-13629038/?utm_source=x#top", null))
    }

    @Test
    fun matchesByHeadlineWithoutGoogleNewsOutletEnding() {
        val url = PublisherFeeds.match(entries, "https://news.sky.com/story/other-link", "Energy price cap jumps and may not fall for some time yet - Sky News", "Sky News")
        assertEquals("https://example.org/a.jpg", url)
    }

    @Test
    fun noMatchOrNoPictureGivesNull() {
        assertNull(PublisherFeeds.match(entries, "https://news.sky.com/story/unknown", "Something else entirely happened somewhere today"))
        assertNull(PublisherFeeds.match(entries, "https://news.sky.com/story/no-picture-1", null))
    }

    @Test
    fun normalizeKeepsHostAndPath() {
        assertEquals("news.sky.com/story/x", PublisherFeeds.normalize("https://www.News.Sky.com/story/x/?a=1"))
        assertNull(PublisherFeeds.normalize("not a url"))
    }
    @Test
    fun aRenamedSlugMatchesByTheStoryNumber() {
        assertEquals("https://example.org/b.jpg", PublisherFeeds.match(entries, "https://news.sky.com/story/an-older-slug-for-it-13629038", null))
        assertEquals("13629038", PublisherFeeds.storyNumber("https://news.sky.com/story/trade-row-13629038/"))
        assertNull(PublisherFeeds.storyNumber("https://news.sky.com/story/no-picture-1"))
    }

    @Test
    fun aHeadlineWordedALittleDifferentlyStillMatches() {
        // Nightly 195: Google News's headline for a Sky story differed from Sky's own feed by a word.
        val feed = listOf(
            entry("Trump reignites trade war by raising tariffs on Canadian cars and auto parts", "https://news.sky.com/story/x-13629038", "https://example.org/t.jpg"),
        )
        val url = PublisherFeeds.match(feed, "https://news.sky.com/story/live-page", "Donald Trump reignites trade war by raising tariffs on Canadian cars and auto parts - Sky News", "Sky News")
        assertEquals("https://example.org/t.jpg", url)
        assertTrue(PublisherFeeds.similarTitles("Lawyer allegedly murdered by her son 'helped countless women flee violence'", "Lawyer allegedly murdered by her son 'helped countless women flee the violence of men'"))
    }

    @Test
    fun differentStoriesOnTheSameSubjectDoNotMatch() {
        assertFalse(PublisherFeeds.similarTitles("Murder investigation launched after triple stabbing in Slough", "Murder arrest after man stabbed to death - as victim named"))
        assertFalse(PublisherFeeds.similarTitles("Storm latest", "Storm latest"))
    }
}
