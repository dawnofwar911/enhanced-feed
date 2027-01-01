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

    // ---- The per-story Google lane backs off on its own ----

    @Test
    fun aPerStoryRefusalPausesTheLaneAndDoubles() {
        val lanes = PictureSources.Lanes(storyPauseMinMs = 100L, storyPauseMaxMs = 350L)
        assertEquals(100L, lanes.storyRefused(0L))
        assertTrue(lanes.storyPaused(50L))
        assertFalse(lanes.storyPaused(100L))
        assertEquals(200L, lanes.storyRefused(100L))
        assertEquals(350L, lanes.storyRefused(300L))
        lanes.storyOk()
        assertEquals(100L, lanes.storyRefused(1_000L))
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
    fun theOldAppUaGoesFirstAndChromeHeadersAreTheRetryOn403() {
        val ua = PictureSources.PublisherUa()
        // Nightly 200's test: the old app UA answered as many pages as Chrome's headers, faster.
        assertEquals(listOf(PictureSources.Ua.APP, PictureSources.Ua.CHROME), ua.order("www.bbc.co.uk"))
        assertEquals(listOf(PictureSources.Ua.APP, PictureSources.Ua.CHROME), ua.order(null))
        assertTrue(ua.retryOn(403))
        assertFalse(ua.retryOn(404))
        assertFalse(ua.retryOn(500))
    }

    @Test
    fun aHostThatAnsweredChromeHeadersIsAskedWithThemFirstFromThenOn() {
        val ua = PictureSources.PublisherUa()
        ua.worked("www.example-publisher.com", PictureSources.Ua.CHROME)
        assertEquals(listOf(PictureSources.Ua.CHROME, PictureSources.Ua.APP), ua.order("example-publisher.com"))
        assertEquals(listOf(PictureSources.Ua.APP, PictureSources.Ua.CHROME), ua.order("news.sky.com"))
        ua.worked("example-publisher.com", PictureSources.Ua.APP)
        assertEquals(PictureSources.Ua.APP, ua.known("www.example-publisher.com"))
        assertEquals(listOf(PictureSources.Ua.APP, PictureSources.Ua.CHROME), ua.order("www.example-publisher.com"))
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

    // Bing items shaped like the answers to Google News top-story headlines (made-up stories).
    private fun item(title: String, source: String, article: String, picture: Boolean = true) =
        PictureSources.Bing.Item(title, source, if (picture) "https://www.bing.com/th?id=OVFT.x&pid=News&w=800" else null, article)

    @Test
    fun googleHeadlinesAreSearchedWithoutThePublisherEnding() {
        assertEquals(
            "Storm Ellis brings snow and strong wind warnings for parts of UK",
            PictureSources.Bing.query("Storm Ellis brings snow and strong wind warnings for parts of UK - BBC", "BBC"),
        )
        // A publisher's own " | Outlet" before Google's ending goes too.
        assertEquals(
            "Pair arrested after man dies in triple stabbing",
            PictureSources.Bing.query("Pair arrested after man dies in triple stabbing | Example News - ExampleTV", "ExampleTV"),
        )
        // A dash inside the headline stays.
        assertEquals(
            "New Year latest: UK rings in 2027 - as New York joins the party",
            PictureSources.Bing.query("New Year latest: UK rings in 2027 - as New York joins the party - Sky News", "Sky News"),
        )
        assertEquals(
            "Doctors battle to save hand of fire survivor site:example-paper.co.uk",
            PictureSources.Bing.siteQuery("Doctors battle to save hand of fire survivor - The Example", "The Example", "www.example-paper.co.uk"),
        )
        assertNull(PictureSources.Bing.siteQuery("Anything at all here - X", "X", null))
    }

    @Test
    fun wordsIgnoreQuotesPunctuationPossessivesAndSmallWords() {
        assertEquals(
            setOf("second", "teen", "arrested", "murder", "archie", "cruxton", "death", "eltham"),
            PictureSources.Bing.words("Second teen arrested for murder over Archie Cruxton\u2019s death in Eltham"),
        )
        assertEquals(PictureSources.Bing.words("\u2018Key focus\u2019 \u2013 Burnham"), PictureSources.Bing.words("'Key focus' - Burnham"))
        assertTrue(PictureSources.Bing.words("Tariffs raised to 35%").contains("35"))
    }

    @Test
    fun aShorterBingHeadlineOfTheSameStoryMatchesAtSixtyPercent() {
        // Bing often carries the syndicated copy's shorter headline (11 story words, 8 shared = 73%).
        val items = listOf(item("US war in Iran to blame for falling visitor numbers to Stonehenge", "The Independent on MSN", "https://www.msn.com/en-gb/news/x"))
        val hit = PictureSources.Bing.best(items, "US war in Iran to blame for falling visitor numbers to Stonehenge, says English Heritage - The Independent", "The Independent", "www.independent.co.uk")
        assertNotNull(hit)
        // A story sharing only a topic word is not the same story (1 of 8).
        assertNull(PictureSources.Bing.best(
            listOf(item("Stonehenge opening hours for the solstice announced", "Example Post", "https://www.example-post.com/a")),
            "US war in Iran to blame for falling visitor numbers to Stonehenge - The Independent", "The Independent", "www.independent.co.uk",
        ))
    }

    @Test
    fun theStorysOwnPublisherIsPreferredOverABetterWordedCopy() {
        val items = listOf(
            item("Pair arrested on suspicion of murder after man dies in triple stabbing", "Press Association on MSN", "https://www.msn.com/en-gb/news/uk/pair"),
            item("Pair arrested on suspicion of murder after man dies in stabbing", "ExampleTV", "https://www.exampletv.com/news/2027-01-01/pair"),
            item("Police appeal after stabbing", "ExampleTV", "https://www.exampletv.com/news/other"),
        )
        val hit = PictureSources.Bing.best(
            items, "Pair arrested on suspicion of murder after man dies in triple stabbing | ExampleTV News - ExampleTV", "ExampleTV", "www.exampletv.com",
        )
        assertEquals("https://www.exampletv.com/news/2027-01-01/pair", hit?.article)
    }

    @Test
    fun anotherSiteOfTheSamePublisherAndAnMsnCopyCountAsTheSamePublisher() {
        val bbc = item("Storm brings snow and ice warnings for parts of UK", "BBC", "https://www.bbc.co.uk/news/articles/c1")
        assertTrue(PictureSources.Bing.sameOutlet(bbc, "BBC", "www.bbc.com"))
        val msn = item("Storm latest: heavy snow and rain batter UK", "The Independent on MSN", "https://www.msn.com/en-gb/x")
        assertTrue(PictureSources.Bing.sameOutlet(msn, "The Independent", "www.independent.co.uk"))
        assertFalse(PictureSources.Bing.sameOutlet(msn, "The Guardian", "www.theguardian.com"))
        assertEquals("bbc", PictureSources.Bing.siteName("www.bbc.co.uk"))
        assertEquals("bbc", PictureSources.Bing.siteName("bbc.com"))
        assertEquals("sky", PictureSources.Bing.siteName("news.sky.com"))
        assertEquals("yahoo", PictureSources.Bing.siteName("uk.news.yahoo.com"))
        assertNull(PictureSources.Bing.siteName(null))
    }

    @Test
    fun onlyItemsWithAPictureAndEnoughSharedWordsCount() {
        val noPicture = item("Storm brings snow and strong wind warnings for parts of UK", "BBC", "https://www.bbc.co.uk/news/a", picture = false)
        assertNull(PictureSources.Bing.best(listOf(noPicture), "Storm brings snow and strong wind warnings for parts of UK - BBC", "BBC", "www.bbc.co.uk"))
        // Too few words to tell stories apart.
        assertNull(PictureSources.Bing.best(listOf(item("Live updates", "BBC", "https://www.bbc.co.uk/news/b")), "Live updates - BBC", "BBC", "www.bbc.co.uk"))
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
        // The removed Google News page path has no row.
        assertFalse(lines.any { it.contains("(b) ") || it.contains(" b:") })
        assertTrue(lines.any { it.contains("(g) ") && it.contains("1/1 ok") })
        assertTrue(lines.any { it.trim().startsWith("P2 news.sky.com") && it.contains("a:-") && it.contains("c:no(HTTP 403)") && it.contains("d:ok(250ms)") })
    }
}
