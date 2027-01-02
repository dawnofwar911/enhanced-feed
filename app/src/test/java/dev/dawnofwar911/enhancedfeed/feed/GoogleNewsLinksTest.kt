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

import java.net.URLDecoder
import java.util.Base64
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleNewsLinksTest {

    /** An id laid out as Google's: 0x08 0x13 0x22, a varint length, the payload. */
    private fun id(payload: String, type: Int = 0x13): String {
        val bytes = payload.toByteArray()
        val len = bytes.size
        val varint = if (len < 0x80) byteArrayOf(len.toByte()) else byteArrayOf(((len and 0x7F) or 0x80).toByte(), (len shr 7).toByte())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(0x08, type.toByte(), 0x22) + varint + bytes + byteArrayOf(0xD2.toByte(), 0x01, 0x00))
    }

    // A newer-style id as it appears in a Google News topic feed (an "AU_yqL…" token inside).
    private val newId = "CBMiW0FVX3lxTFB1RmtzX1h2TnA3QTVSYkpBZDVHTk9wS0F0OHhBYWUtZ0k1Q3BfbGZ6STY4RHlyVXM5T051UEduZlVINDJBNHYxNTZhMG1BWENDWGpmbGZRVXpZNUU"

    @Test
    fun articleIdsComeOnlyFromGoogleNewsArticleLinks() {
        assertEquals(newId, GoogleNewsLinks.articleId("https://news.google.com/rss/articles/$newId?oc=5"))
        assertEquals(newId, GoogleNewsLinks.articleId("https://news.google.com/articles/$newId?hl=en-GB&gl=GB&ceid=GB:en"))
        assertEquals(newId, GoogleNewsLinks.articleId("https://news.google.com/read/$newId"))
        assertNull(GoogleNewsLinks.articleId("https://news.google.com/rss/topics/CAAqKggKIiRDQkFT?hl=en-GB"))
        assertNull(GoogleNewsLinks.articleId("https://www.theguardian.com/articles/abcdefghijk"))
        assertNull(GoogleNewsLinks.articleId("https://news.google.com.evil.example/rss/articles/$newId"))
        assertNull(GoogleNewsLinks.articleId(null))
    }

    @Test
    fun anOldStyleIdDecodesToThePublisherUrl() {
        val url = "https://www.espn.co.uk/football/story/_/id/12345/some-match-report"
        val old = id(url)
        assertEquals(url, GoogleNewsLinks.oldStyleUrl(old))
        assertFalse(GoogleNewsLinks.needsLookup(old))
        assertEquals(old, GoogleNewsLinks.articleId("https://news.google.com/rss/articles/$old?oc=5"))
    }

    @Test
    fun aLongUrlWithATwoByteLengthDecodes() {
        val url = "https://www.theguardian.com/world/2027/jan/01/" + "a-very-long-slug-".repeat(10) + "end"
        assertTrue(url.length >= 0x80)
        assertEquals(url, GoogleNewsLinks.oldStyleUrl(id(url)))
    }

    @Test
    fun aNewStyleIdNeedsTheLookup() {
        assertNull(GoogleNewsLinks.oldStyleUrl(newId))
        assertTrue(GoogleNewsLinks.needsLookup(newId))
        assertNull(GoogleNewsLinks.oldStyleUrl(id("AU_yqLPuFks_XvNp7A5RbJAd5GNOpKAt8xAae")))
    }

    @Test
    fun junkIdsDecodeToNothing() {
        assertNull(GoogleNewsLinks.oldStyleUrl("!!!not base64!!!"))
        assertNull(GoogleNewsLinks.oldStyleUrl("AAAA"))
        assertNull(GoogleNewsLinks.oldStyleUrl(id("javascript:alert(1)")))
    }

    @Test
    fun theSignatureIsReadFromTheArticlePage() {
        val page = """<c-wiz><div jscontroller="x" data-n-a-id="$newId" data-n-a-ts="1798788193" data-n-a-sg="AcrgZTBIjnU-CIqlUG35u_lyekgN"></div>"""
        assertEquals("1798788193" to "AcrgZTBIjnU-CIqlUG35u_lyekgN", GoogleNewsLinks.signature(page))
        assertNull(GoogleNewsLinks.signature("<html>consent</html>"))
    }

    @Test
    fun theBatchRequestIsGoogleNewsOwn() {
        val req = JSONArray(GoogleNewsLinks.batchRequest(newId, "1798788193", "AcrgZ"))
        val call = req.getJSONArray(0).getJSONArray(0)
        assertEquals("Fbv4je", call.getString(0))
        assertEquals("generic", call.getString(3))
        val inner = JSONArray(call.getString(1))
        assertEquals("garturlreq", inner.getString(0))
        assertEquals(newId, inner.getString(2))
        assertEquals(1798788193L, inner.getLong(3))
        assertEquals("AcrgZ", inner.getString(4))
        assertTrue(GoogleNewsLinks.batchBody(newId, "1", "s").startsWith("f.req=%5B%5B%5B"))
    }

    @Test
    fun theBatchAnswerGivesThePublisherUrl() {
        val url = "https://www.theguardian.com/world/2027/jan/01/story?x=1&y=2"
        val response = ")]}'\n\n" + """[["wrb.fr","Fbv4je","[\"garturlres\",\"https://www.theguardian.com/world/2027/jan/01/story?x\u003d1\u0026y\u003d2\",1]",null,null,null,"generic"],["di",42],["af.httprm",41,"-123",7]]""" + "\n"
        assertEquals(url, GoogleNewsLinks.parseBatch(response))
    }

    @Test
    fun aBatchAnswerWithoutAUrlGivesNothing() {
        assertNull(GoogleNewsLinks.parseBatch(")]}'\n\n[[\"wrb.fr\",\"Fbv4je\",null,null,null,[3],\"generic\"]]"))
        assertNull(GoogleNewsLinks.parseBatch("<HTML>302 Moved</HTML>"))
        // Google pointing back at itself isn't an answer.
        assertNull(GoogleNewsLinks.parseBatch(")]}'\n\n[[\"wrb.fr\",\"Fbv4je\",\"[\\\"garturlres\\\",\\\"https://news.google.com/x\\\",1]\"]]"))
    }

    // ---- Headline matching ----

    private fun item(
        id: String,
        title: String,
        google: Boolean,
        image: String? = null,
        publisher: String = "The Guardian",
        link: String = if (google) "https://news.google.com/rss/articles/$newId$id" else "https://www.theguardian.com/$id",
        site: String? = if (google) "https://www.theguardian.com" else "https://www.theguardian.com",
    ) = FeedItem(
        id = id,
        sourceId = if (google) "top:world" else "guardian",
        topic = "World news",
        title = title,
        link = link,
        publisher = publisher,
        publisherSite = site,
        publishedAt = 1_800_000_000_000L,
        imageUrl = image,
        fromGoogleNews = google,
        imageWidth = image?.let { 1200 },
    )

    @Test
    fun headlinesMatchWhateverTheirPunctuationAndOutletSuffix() {
        val a = GoogleNewsLinks.headlineKey("Storm Éowyn: ‘Red’ warning issued for north-west England - The Guardian", "The Guardian")
        val b = GoogleNewsLinks.headlineKey("Storm Éowyn: 'red' warning issued for north‑west England")
        assertNotNull(a)
        assertEquals(a, b)
    }

    @Test
    fun shortHeadlinesNeverMatch() {
        assertNull(GoogleNewsLinks.headlineKey("Live updates"))
        assertNull(GoogleNewsLinks.headlineKey("Live updates - BBC", "BBC"))
    }

    @Test
    fun aGoogleStoryBorrowsThePublisherFeedsPictureAndLink() {
        val rss = item("r1", "Ceasefire talks resume in Cairo as envoys arrive", google = false, image = "https://i.guim.co.uk/a.jpg")
        val gn = item("g1", "Ceasefire talks resume in Cairo as envoys arrive - The Guardian", google = true)
        val out = GoogleNewsLinks.borrow(listOf(gn, rss))
        val borrowed = out.first()
        assertEquals("g1", borrowed.id)
        assertEquals("https://i.guim.co.uk/a.jpg", borrowed.imageUrl)
        assertEquals(1200, borrowed.imageWidth)
        assertEquals(rss.link, borrowed.link)
        assertTrue(borrowed.fromGoogleNews)
        assertEquals(rss, out[1])
    }

    @Test
    fun noMatchOrNoPictureLeavesTheGoogleStoryAlone() {
        val gn = item("g1", "Ceasefire talks resume in Cairo as envoys arrive", google = true)
        val other = item("r1", "Markets rally as inflation cools across Europe", google = false, image = "https://x/a.jpg")
        val noPicture = item("r2", "Ceasefire talks resume in Cairo as envoys arrive", google = false)
        assertEquals(listOf(gn, other, noPicture), GoogleNewsLinks.borrow(listOf(gn, other, noPicture)))
    }

    @Test
    fun aGoogleStoryWithAPictureKeepsItsOwn() {
        val gn = item("g1", "Ceasefire talks resume in Cairo as envoys arrive", google = true, image = "https://g/own.jpg")
        val rss = item("r1", "Ceasefire talks resume in Cairo as envoys arrive", google = false, image = "https://i.guim.co.uk/a.jpg")
        assertEquals(gn, GoogleNewsLinks.borrow(listOf(gn, rss)).first())
    }

    @Test
    fun theFaviconComesFromThePublisherOrTheResolvedArticle() {
        assertEquals("https://www.espn.co.uk", GoogleNewsLinks.faviconSite("https://www.espn.co.uk", "https://www.other.com/x"))
        assertEquals("https://www.espn.co.uk", GoogleNewsLinks.faviconSite("https://news.google.com", "https://www.espn.co.uk/football/story/1"))
        assertEquals("https://www.espn.co.uk", GoogleNewsLinks.faviconSite(null, "https://www.espn.co.uk/football/story/1"))
        assertNull(GoogleNewsLinks.faviconSite("https://news.google.com", null))
    }

    // ---- Cache and fallback ----

    @Test
    fun theCacheAnswersHitsAndHoldsFailuresForAWhile() {
        val cache = GoogleNewsLinks.LinkCache(maxEntries = 10, retryMs = 1_000L)
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Miss, cache.lookup("a", 0L))
        cache.put("a", "https://pub.example/a")
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Hit("https://pub.example/a"), cache.lookup("a", 0L))
        cache.fail("b", 100L)
        // A failed id falls back to the text card, and isn't asked again until the retry time.
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Failed, cache.lookup("b", 500L))
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Miss, cache.lookup("b", 1_100L))
        // A later success replaces the failure; a failure never replaces a known URL.
        cache.put("b", "https://pub.example/b")
        cache.fail("a", 2_000L)
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Hit("https://pub.example/b"), cache.lookup("b", 2_000L))
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Hit("https://pub.example/a"), cache.lookup("a", 2_000L))
    }

    @Test
    fun aFailureIsNeverFinalAndWaitsLongerEachTime() {
        val cache = GoogleNewsLinks.LinkCache(retryMs = 1_000L, maxRetryMs = 3_000L)
        assertEquals(1_000L, cache.fail("b", 0L))
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Miss, cache.lookup("b", 1_000L))
        assertEquals(2_000L, cache.fail("b", 1_000L))
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Failed, cache.lookup("b", 2_500L))
        assertEquals(3_000L, cache.fail("b", 3_000L))
        assertEquals(3_000L, cache.fail("b", 6_000L))
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Miss, cache.lookup("b", 9_000L))
        assertEquals(1, cache.backingOff())
    }

    @Test
    fun aVersionOneFileKeepsItsLinksButDropsItsFailures() {
        val v1 = """{"v":1,"urls":{"a":"https://p/a"},"failed":{"b":100}}"""
        val cache = GoogleNewsLinks.LinkCache(retryMs = 60_000L).apply { fromJson(v1) }
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Hit("https://p/a"), cache.lookup("a", 200L))
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Miss, cache.lookup("b", 200L))
    }

    @Test
    fun theCacheKeepsTheNewestEntries() {
        val cache = GoogleNewsLinks.LinkCache(maxEntries = 2)
        cache.put("a", "https://p/a")
        cache.put("b", "https://p/b")
        cache.put("c", "https://p/c")
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Miss, cache.lookup("a", 0L))
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Hit("https://p/c"), cache.lookup("c", 0L))
    }

    @Test
    fun theCacheSurvivesARestartAndIgnoresJunk() {
        val cache = GoogleNewsLinks.LinkCache(retryMs = 1_000L)
        cache.put("a", "https://p/a")
        cache.fail("b", 100L)
        val restored = GoogleNewsLinks.LinkCache(retryMs = 1_000L).apply { fromJson(cache.toJson()) }
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Hit("https://p/a"), restored.lookup("a", 200L))
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Failed, restored.lookup("b", 200L))
        val empty = GoogleNewsLinks.LinkCache().apply { fromJson("not json {") }
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Miss, empty.lookup("a", 0L))
        val wrongVersion = GoogleNewsLinks.LinkCache().apply { fromJson("""{"v":9,"urls":{"a":"https://p/a"}}""") }
        assertEquals(GoogleNewsLinks.LinkCache.Answer.Miss, wrongVersion.lookup("a", 0L))
    }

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
}
