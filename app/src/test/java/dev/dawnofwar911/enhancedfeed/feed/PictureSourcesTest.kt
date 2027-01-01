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

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class PictureSourcesTest {

    // ---- The two Google lanes back off on their own ----

    @Test
    fun aPageRefusalNeverPausesThePerStoryLane() {
        val lanes = PictureSources.Lanes()
        lanes.pagesEnabled = true
        assertTrue(lanes.pagesAllowed())
        lanes.pageRefused(1_000L, "HTTP 429 www.google.com/sorry/index")
        assertFalse(lanes.pagesAllowed())
        assertFalse(lanes.storyPaused(1_000L))
        assertEquals(0L, lanes.storyPausedUntil)
        assertEquals(0, lanes.storyRefusals)
        assertEquals("HTTP 429 www.google.com/sorry/index", lanes.pagesOffReason)
    }

    @Test
    fun aPerStoryRefusalPausesOnlyThatLaneAndDoubles() {
        val lanes = PictureSources.Lanes(storyPauseMinMs = 100L, storyPauseMaxMs = 350L)
        lanes.pagesEnabled = true
        assertEquals(100L, lanes.storyRefused(0L))
        assertTrue(lanes.storyPaused(50L))
        assertFalse(lanes.storyPaused(100L))
        assertEquals(200L, lanes.storyRefused(100L))
        assertEquals(350L, lanes.storyRefused(300L))
        assertTrue(lanes.pagesAllowed())
        lanes.storyOk()
        assertEquals(100L, lanes.storyRefused(1_000L))
    }

    @Test
    fun pagesAreOffByDefault() {
        assertFalse(PictureSources.Lanes().pagesAllowed())
    }

    @Test
    fun aRefusedRoundReleasesEveryWaitingFeedAtOnce() {
        val round = PictureSources.PageRound()
        round.start(listOf("top", "tech", "sport"))
        assertTrue(round.waiting("tech"))
        round.done("top")
        assertFalse(round.waiting("top"))
        assertEquals(setOf("tech", "sport"), round.abort())
        assertFalse(round.waiting("tech"))
        assertFalse(round.waiting("sport"))
        assertTrue(round.pending.isEmpty())
    }

    // ---- What a refusal was ----

    @Test
    fun refusalsAreClassifiedByWhereTheRedirectsEnded() {
        assertEquals(PictureSources.Kind.SORRY, PictureSources.classify(429, "www.google.com", "/sorry/index"))
        assertEquals(PictureSources.Kind.SORRY, PictureSources.classify(200, "www.google.com", "/sorry/index"))
        assertEquals(PictureSources.Kind.CONSENT, PictureSources.classify(200, "consent.google.com", "/ml"))
        assertEquals(PictureSources.Kind.REFUSED, PictureSources.classify(403, "news.google.com", "/topstories"))
        assertEquals(PictureSources.Kind.REFUSED, PictureSources.classify(403, "www.androidauthority.com", "/x"))
        assertEquals(PictureSources.Kind.ERROR, PictureSources.classify(404, "news.google.com", "/x"))
        assertEquals(PictureSources.Kind.OK, PictureSources.classify(200, "news.google.com", "/topstories"))
    }

    @Test
    fun aRefusalSaysStatusHostPathSizeAndTitleWithoutTheQuery() {
        val html = "<html><head><title>https://news.google.com/topstories?hl=en-GB&amp;gl=GB&amp;ceid=GB:en</title></head>"
        val r = PictureSources.Refusal(429, "www.google.com", "/sorry/index", 3308, PictureSources.titleOf(html))
        assertEquals(PictureSources.Kind.SORRY, r.kind)
        assertEquals("HTTP 429 www.google.com/sorry/index, 3308 bytes, title \"https://news.google.com/topstories?…\"", r.describe())
        assertNull(PictureSources.titleOf("<html>no title</html>"))
        assertEquals(80, PictureSources.titleOf("<title>" + "a".repeat(200) + "</title>")!!.length)
    }

    // ---- Publisher pages: User-Agent fallback ----

    @Test
    fun aHostThatRefusesChromeIsTriedWithTheAppUaAndRemembered() {
        val ua = PictureSources.PublisherUa()
        assertEquals(listOf(PictureSources.Ua.CHROME, PictureSources.Ua.APP), ua.order("www.androidauthority.com"))
        assertTrue(ua.retryOn(403))
        assertFalse(ua.retryOn(404))
        assertFalse(ua.retryOn(500))
        ua.worked("www.androidauthority.com", PictureSources.Ua.APP)
        assertEquals(listOf(PictureSources.Ua.APP, PictureSources.Ua.CHROME), ua.order("androidauthority.com"))
        assertEquals(listOf(PictureSources.Ua.CHROME, PictureSources.Ua.APP), ua.order("news.sky.com"))
        ua.worked("androidauthority.com", PictureSources.Ua.CHROME)
        assertEquals(PictureSources.Ua.CHROME, ua.known("www.androidauthority.com"))
    }

    @Test
    fun theUaMemoryIsBounded() {
        val ua = PictureSources.PublisherUa(maxHosts = 2)
        ua.worked("a.com", PictureSources.Ua.APP)
        ua.worked("b.com", PictureSources.Ua.APP)
        ua.worked("c.com", PictureSources.Ua.APP)
        assertNull(ua.known("a.com"))
        assertEquals(PictureSources.Ua.APP, ua.known("c.com"))
    }

    // ---- Bing News RSS ----

    private val bingXml = """<?xml version="1.0" encoding="utf-8" ?><rss version="2.0" xmlns:News="https://www.bing.com/news/search?q=x&amp;format=rss"><channel><title>x - BingNews</title>
        <item><title>Transfer news LIVE: Man Utd strike agreement, Liverpool face Ngumoha fight, Arsenal latest</title><link>http://www.bing.com/news/apiclick.aspx?ref=FexRss&amp;aid=&amp;tid=6b37&amp;url=https%3a%2f%2fwww.mirror.co.uk%2fsport%2ffootball%2ftransfer-news-38025678&amp;c=165&amp;mkt=en-gb</link><description>It's now…</description><pubDate>Wed, 30 Dec 2026 23:49:00 GMT</pubDate><News:Source>The Mirror</News:Source><News:Image>http://www.bing.com/th?id=ONUT.VrW-cXGa21MEA_CWi70Tcg&amp;pid=News</News:Image><News:ImageSize>w={0}&amp;h={1}&amp;c=14</News:ImageSize></item>
        <item><title>Chelsea in talks over Oxford wonderkid as Arsenal watch on</title><link>http://www.bing.com/news/apiclick.aspx?ref=FexRss&amp;url=https%3a%2f%2fwww.standard.co.uk%2fsport%2fchelsea.html%3fpage%3d2&amp;mkt=en-gb</link><News:Source>Evening Standard</News:Source></item>
        </channel></rss>"""

    @Test
    fun bingItemsGiveAnHttpsPictureAndThePublisherUrl() {
        assertTrue(PictureSources.Bing.isRss(bingXml))
        assertFalse(PictureSources.Bing.isRss("<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0"))
        val items = PictureSources.Bing.parse(bingXml)
        assertEquals(2, items.size)
        assertEquals("https://www.bing.com/th?id=ONUT.VrW-cXGa21MEA_CWi70Tcg&pid=News&w=800", items[0].image)
        assertEquals("https://www.mirror.co.uk/sport/football/transfer-news-38025678", items[0].article)
        assertEquals("The Mirror", items[0].source)
        assertNull(items[1].image)
        assertEquals("https://www.standard.co.uk/sport/chelsea.html?page=2", items[1].article)
    }

    @Test
    fun bingMatchesTheSameStoryOnlyAndOnlyWithAPicture() {
        val items = PictureSources.Bing.parse(bingXml)
        val hit = PictureSources.Bing.best(items, "Transfer news LIVE: Man Utd strike agreement, Liverpool face Ngumoha fight - The Mirror", "The Mirror")
        assertNotNull(hit)
        assertEquals("The Mirror", hit!!.source)
        // The Chelsea story has no picture; an unrelated headline matches nothing.
        assertNull(PictureSources.Bing.best(items, "Chelsea in talks over Oxford wonderkid as Arsenal watch on", null))
        assertNull(PictureSources.Bing.best(items, "Storm warnings issued for the north of Scotland tonight", null))
    }

    @Test
    fun bingUrlsAndMarkets() {
        assertEquals("en-GB", PictureSources.Bing.market("en", "GB"))
        assertEquals("pt-BR", PictureSources.Bing.market("pt", "br"))
        val url = PictureSources.Bing.searchUrl("Spurs & City: 2-1", "en-GB")
        assertTrue(url.startsWith("https://www.bing.com/news/search?q="))
        assertTrue(url.endsWith("&format=rss&mkt=en-GB"))
        assertEquals("Spurs & City: 2-1", URLDecoder.decode(url.substringAfter("q=").substringBefore("&format"), "UTF-8"))
        assertEquals("https://www.bing.com/th?id=X&pid=News&w=400", PictureSources.Bing.image("http://www.bing.com/th?id=X&pid=News&w=400"))
        assertEquals("https://cdn.example.com/a.jpg", PictureSources.Bing.image("//cdn.example.com/a.jpg"))
        assertNull(PictureSources.Bing.image("th?id=X"))
        assertFalse(PictureSources.Bing.USER_AGENT.contains("Android"))
    }

    // ---- Google batched decode ----

    @Test
    fun aBatchIsOneArrayOfEveryEntryNotOneArrayEach() {
        val e1 = GoogleNewsLinks.batchEntry("CBMiAAA", "1798806508", "AcrgZTB1", "GB:en", "g0")
        val e2 = GoogleNewsLinks.batchEntry("CBMiBBB", "1798806509", "AcrgZTB2", "GB:en", "g1")
        val req = JSONArray(GoogleNewsLinks.batchRequestMany(listOf(e1, e2)))
        assertEquals(1, req.length())
        val entries = req.getJSONArray(0)
        assertEquals(2, entries.length())
        val first = entries.getJSONArray(0)
        assertEquals("Fbv4je", first.getString(0))
        assertTrue(first.isNull(2))
        assertEquals("g0", first.getString(3))
        val inner = JSONArray(first.getString(1))
        assertEquals("garturlreq", inner.getString(0))
        assertEquals("GB:en", inner.getJSONArray(1).getJSONArray(0).getString(7))
        assertEquals("CBMiAAA", inner.getString(2))
        assertEquals(1798806508L, inner.getLong(3))
        assertEquals("AcrgZTB1", inner.getString(4))
        assertEquals("g1", entries.getJSONArray(1).getString(3))
        val body = GoogleNewsLinks.batchBodyMany(listOf(e1, e2))
        assertTrue(body.startsWith("f.req="))
        assertEquals(GoogleNewsLinks.batchRequestMany(listOf(e1, e2)), URLDecoder.decode(body.removePrefix("f.req="), "UTF-8"))
    }

    @Test
    fun batchAnswersAreMatchedBySeqNotOrder() {
        val response = ")]}'\n\n1234\n" +
            "[[\"wrb.fr\",\"Fbv4je\",\"[\\\"garturlres\\\",\\\"https://www.bbc.co.uk/news/articles/c1\\\",1]\",null,null,null,\"g1\"]," +
            "[\"wrb.fr\",\"Fbv4je\",\"[\\\"garturlres\\\",\\\"https://news.sky.com/story/x-13629038\\\",1]\",null,null,null,\"g0\"]," +
            "[\"wrb.fr\",\"Fbv4je\",null,null,null,[3],\"g2\"]," +
            "[\"di\",42],[\"af.httprm\",41,\"123\",7]]\n"
        val bySeq = GoogleNewsLinks.parseBatchMany(response)
        assertEquals(mapOf("g1" to "https://www.bbc.co.uk/news/articles/c1", "g0" to "https://news.sky.com/story/x-13629038"), bySeq)
        assertTrue(GoogleNewsLinks.parseBatchMany("garbage").isEmpty())
    }

    @Test
    fun ceidComesFromTheEditionParams() {
        assertEquals("GB:en", GoogleNewsLinks.ceidOf("hl=en-GB&gl=GB&ceid=GB:en"))
        assertEquals("BR:pt-419", GoogleNewsLinks.ceidOf("hl=pt-BR&gl=BR&ceid=BR%3Apt-419"))
        assertEquals("US:en", GoogleNewsLinks.ceidOf("hl=en"))
    }

    @Test
    fun consentRetryAddsOnlyMissingEditionParams() {
        assertEquals(
            "https://news.google.com/topstories?hl=en-GB&gl=GB&ceid=GB:en",
            GoogleNewsPages.withParams("https://news.google.com/topstories", "hl=en-GB&gl=GB&ceid=GB:en"),
        )
        assertEquals(
            "https://news.google.com/topstories?hl=en-GB&gl=GB&ceid=GB:en",
            GoogleNewsPages.withParams("https://news.google.com/topstories?hl=en-GB&gl=GB&ceid=GB:en", "hl=en-GB&gl=GB&ceid=GB:en"),
        )
        assertEquals(
            "https://news.google.com/topics/X?hl=en-GB&gl=GB&ceid=GB:en",
            GoogleNewsPages.withParams("https://news.google.com/topics/X?hl=en-GB", "hl=en-GB&gl=GB&ceid=GB:en"),
        )
    }

    // ---- The test's table ----

    @Test
    fun theTableSummarisesEachMethodAndListsEachStory() {

        val trials = listOf(
            PictureSources.Trial(PictureSources.Method.BATCH_DECODE, "G1 bbc.co.uk", true, 400, "publisher www.bbc.co.uk"),
            PictureSources.Trial(PictureSources.Method.GOOGLE_DECODE, "G1 bbc.co.uk", false, 900, "HTTP 429 rate limited (sorry page)"),
            PictureSources.Trial(PictureSources.Method.PAGE_CHROME, "G1 bbc.co.uk", true, 300, "picture"),
            PictureSources.Trial(PictureSources.Method.PAGE_CHROME, "P2 news.sky.com", false, 200, "HTTP 403"),
            PictureSources.Trial(PictureSources.Method.PAGE_APP, "P2 news.sky.com", true, 250, "picture"),
            PictureSources.Trial(PictureSources.Method.GOOGLE_DECODE, "P2 news.sky.com", false, 0, "publisher-direct", skipped = true),
        )
        val lines = PictureSources.table(trials, "2027-01-01 12:00:00", 2)
        assertEquals("picture source test 2027-01-01 12:00:00: 2 stories", lines[0])
        assertTrue(lines.any { it.contains("(a) ") && it.contains("0/1 ok") && it.contains("HTTP 429") })
        assertTrue(lines.any { it.contains("(c) ") && it.contains("1/2 ok, avg 250 ms") })
        assertTrue(lines.any { it.contains("(f) ") && it.contains("not tried") })
        assertTrue(lines.any { it.contains("(g) ") && it.contains("1/1 ok") })
        assertTrue(lines.any { it.trim().startsWith("P2 news.sky.com") && it.contains("a:-") && it.contains("c:no(HTTP 403)") && it.contains("d:ok(250ms)") })
    }
}
