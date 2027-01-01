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
import java.util.Base64

/**
 * [GoogleNewsPages] against a cut-down Google News topic page (test resource gnews/topic-page.html:
 * the page's story markup with made-up stories, example.* sites and made-up tokens).
 */
class GoogleNewsPagesTest {

    private val page: String by lazy {
        requireNotNull(javaClass.classLoader?.getResourceAsStream("gnews/topic-page.html")) { "missing fixture" }
            .bufferedReader().use { it.readText() }
    }

    private val first = "CBMiVkFVX3lxTFBrNFQzdnQ0X1YyTVpDb3B5dHRWeW9Qc3hYQ0ZjaVpQZmZyOF8xTHBQdnBweVNqZ1RvdVVJWnBVQ1VUU3I5b1UzU3V5YUl6QWJqSVJ4NjFn"
    private val second = "CBMisAFBVV95cUxPNC1yTVMyUzlCWThOWEF2WnpsUGVMQ1pod1pPcThvaENXbk5XNExiQkFPMkVtUHZvSWt0UjRWemZtSEpvc3lBSS1YTGNsZ2Vq"

    @Test
    fun everyStoryOnThePageWithItsId() {
        val stories = GoogleNewsPages.parse(page)
        assertEquals(4, stories.size)
        assertEquals(first, stories[0].articleId)
        assertEquals(second, stories[1].articleId)
    }

    @Test
    fun theThumbnailIsMadeFullAndCardSized() {
        val s = GoogleNewsPages.parse(page).first { it.articleId == first }
        assertEquals("https://news.google.com/api/attachments/CC8iK0NnNVRaak5hU1VoeWRXUkVXbXhzVFJDNEFSaXNBaWdCTWdZQk1JS0hwUVE=-w720-h432-p-df-rw", s.picture)
    }

    @Test
    fun anOlderGoogleusercontentPictureCountsButFaviconsAndAvatarsDoNot() {
        val stories = GoogleNewsPages.parse(page)
        val lh3 = stories.last()
        assertEquals("https://lh3.googleusercontent.com/proxy/EXAMPLEpictureTOKEN_abc-123=s0-w720-h720-dcF2A0wqVZ", lh3.picture)
        // The story without a picture has only a favicon and a 40 px avatar: no picture.
        assertNull(stories[2].picture)
    }

    @Test
    fun theHeadlineIsKeyedLikeTheFeedsAndEntitiesAreText() {
        val s = GoogleNewsPages.parse(page).first { it.articleId == second }
        assertEquals(GoogleNewsLinks.headlineKey("Storm brings snow, ice & strong winds – here's where it’s falling"), s.headlineKey)
        assertEquals(GoogleNewsLinks.headlineKey("Storm brings snow, ice & strong winds - here's where it's falling - Example News", "Example News"), s.headlineKey)
    }

    @Test
    fun thePublishersUrlComesFromTheStoryLink() {
        val stories = GoogleNewsPages.parse(page)
        assertEquals("https://www.example.org/news/fireworks-new-year-1234567", stories[0].article)
        assertEquals("https://news.example.com/story/storm-latest-snow-ice-winds-13629001?src=rss", stories[1].article)
    }

    @Test
    fun pagesWithoutArticleTagsAreSplitAtTheStoryLinks() {
        val flat = page.replace(Regex("</?article[^>]*>"), "")
        val stories = GoogleNewsPages.parse(flat)
        assertTrue(stories.size >= 3)
        assertTrue(stories.any { it.articleId == second && it.picture != null })
    }

    @Test
    fun aConsentOrEmptyPageGivesNothing() {
        assertTrue(GoogleNewsPages.parse("").isEmpty())
        assertTrue(GoogleNewsPages.parse("<html><body>Before you continue to Google</body></html>").isEmpty())
    }

    @Test
    fun theSameStoryTwiceIsOneAndKeepsThePicture() {
        val noPicture = "<article><a href=\"./read/$first\">Fireworks light up the sky as the new year arrives</a></article>"
        val stories = GoogleNewsPages.parse(noPicture + page)
        assertEquals(1, stories.count { it.articleId == first })
        assertTrue(stories.first { it.articleId == first }.picture != null)
    }

    @Test
    fun rssFeedsMapToTheirWebPages() {
        assertEquals("https://news.google.com/topstories?hl=en-GB&gl=GB&ceid=GB:en", GoogleNewsPages.pageUrl("https://news.google.com/rss?hl=en-GB&gl=GB&ceid=GB:en"))
        assertEquals(
            "https://news.google.com/headlines/section/topic/WORLD?hl=en-GB&gl=GB&ceid=GB:en",
            GoogleNewsPages.pageUrl("https://news.google.com/rss/headlines/section/topic/WORLD?hl=en-GB&gl=GB&ceid=GB:en"),
        )
        assertEquals("https://news.google.com/topics/CAAqABC?hl=en-GB", GoogleNewsPages.pageUrl("https://news.google.com/rss/topics/CAAqABC?hl=en-GB&oc=5"))
        assertEquals("https://news.google.com/search?q=formula+1&hl=en-GB", GoogleNewsPages.pageUrl("https://news.google.com/rss/search?q=formula+1&hl=en-GB"))
        assertNull(GoogleNewsPages.pageUrl("https://news.google.com/rss/articles/CBMiABCDEFGH"))
        assertNull(GoogleNewsPages.pageUrl("https://feeds.example.com/rss/news.xml"))
    }

    @Test
    fun readingStopsOnceEveryWantedStoryIsThere() {
        assertTrue(GoogleNewsPages.hasAll(page, listOf(first, second)))
        assertFalse(GoogleNewsPages.hasAll(page, listOf(first, "CBMiNotOnThisPage123")))
        assertFalse(GoogleNewsPages.hasAll(page, emptyList()))
    }

    @Test
    fun sizingKeepsTheShapeAndLeavesBigPicturesAlone() {
        assertEquals(
            "https://news.google.com/api/attachments/AB=-w720-h405-p-df-rw",
            GoogleNewsPages.sized("https://news.google.com/api/attachments/AB=-w320-h180-p-df-rw"),
        )
        assertEquals(
            "https://news.google.com/api/attachments/AB=-w720-h405-p-df-rw",
            GoogleNewsPages.sized("https://news.google.com/api/attachments/AB"),
        )
        assertEquals("https://lh3.googleusercontent.com/x=w1200-h675", GoogleNewsPages.sized("https://lh3.googleusercontent.com/x=w1200-h675"))
    }

    @Test
    fun smallOrForeignPicturesAreNotStoryPictures() {
        assertFalse(GoogleNewsPages.isStoryPicture("https://lh3.googleusercontent.com/a-/avatar=s40-c"))
        assertFalse(GoogleNewsPages.isStoryPicture("https://encrypted-tbn2.gstatic.com/faviconV2?url=https://www.example.org"))
        assertFalse(GoogleNewsPages.isStoryPicture("https://www.example.org/picture.jpg"))
        assertTrue(GoogleNewsPages.isStoryPicture("https://news.google.com/api/attachments/AB=-w280-h168-p-df-rw"))
    }

    @Test
    fun unreadablePackedLinksAreIgnored() {
        assertNull(GoogleNewsPages.packedArticle("%%%not-base64"))
        val google = Base64.getEncoder().encodeToString("[null,\"https://news.google.com/read/x\"]".toByteArray())
        assertNull(GoogleNewsPages.packedArticle(google))
    }
}
