/*
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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
import org.junit.Assert.assertTrue
import org.junit.Test

class OpmlTest {
    private val verge = FeedSource.rss("https://www.theverge.com/rss/index.xml", "The Verge", "Technology", "https://www.theverge.com")
    private val ars = FeedSource.rss("https://feeds.arstechnica.com/arstechnica/index", "Ars & Technica", "Technology", "https://arstechnica.com")
    private val topic = FeedSource.googleNews("Formula 1")
    private val off = FeedSource.rss("https://example.com/off.xml", "Off", "X", null, enabled = false)

    @Test
    fun exportRoundTripsPublicationsOnly() {
        val xml = Opml.export(listOf(verge, ars, topic, off), "Enhanced Feed publications", "Wed, 30 Dec 2026 20:00:00 GMT")
        assertTrue(xml.contains("Ars &amp; Technica"))
        assertTrue(!xml.contains("news.google.com"))
        val (entries, invalid) = Opml.parse(xml)
        assertEquals(0, invalid)
        assertEquals(listOf("The Verge", "Ars & Technica"), entries.map { it.title })
        assertEquals(listOf(verge.url, ars.url), entries.map { it.xmlUrl })
        assertEquals("https://arstechnica.com", entries[1].htmlUrl)
        assertEquals("Technology", entries[0].category)
    }

    @Test
    fun readsNestedOutlinesFromOtherReaders() {
        val xml = """
            <?xml version="1.0"?>
            <opml version="1.0"><head><title>Feeds</title></head><body>
              <outline text="Tech" title="Tech">
                <outline type="rss" text="Verge" xmlUrl="https://www.theverge.com/rss/index.xml/" htmlUrl="https://www.theverge.com"/>
                <outline type='rss' text='Blog &#8211; One' xmlUrl='http://blog.example.org/feed?x=1&amp;y=2'/>
              </outline>
              <outline type="rss" text="Broken" xmlUrl="javascript:alert(1)"/>
              <outline text="Folder only"></outline>
              <outline type="rss" text="Ars" xmlUrl="https://feeds.arstechnica.com/arstechnica/index"/>
              <outline type="rss" text="Ars again" xmlUrl="https://feeds.arstechnica.com/arstechnica/index"/>
            </body></opml>
        """.trimIndent()
        val (entries, invalid) = Opml.parse(xml)
        assertEquals(1, invalid)
        assertEquals(listOf("Verge", "Blog – One", "Ars", "Ars again"), entries.map { it.title })
        assertEquals("http://blog.example.org/feed?x=1&y=2", entries[1].xmlUrl)
        assertEquals("Tech", entries[0].category)
        assertEquals(null, entries[2].category)

        val p = Opml.preview(xml, listOf(verge))
        assertEquals(listOf("Blog – One", "Ars"), p.added.map { it.title })
        assertEquals(2, p.duplicates) // Verge (already there, trailing slash) and "Ars again"
        assertEquals(1, p.invalid)
    }

    @Test
    fun notOpml() {
        assertEquals(emptyList<Opml.Entry>(), Opml.parse("<rss></rss>").first)
        assertEquals(Opml.Preview(emptyList(), 0, 0), Opml.preview("hello", emptyList()))
    }

    @Test
    fun urlKeysIgnoreWwwSchemeAndSlash() {
        assertEquals(Opml.key("https://www.example.com/feed/"), Opml.key("http://example.com/feed"))
        assertTrue(Opml.key("https://example.com/feed?a=1") != Opml.key("https://example.com/feed?a=2"))
    }

    @Test
    fun importedFeedBecomesAPublication() {
        val s = Opml.toSource(Opml.Entry("Blog", "https://blog.example.org/feed", null, "Tech"))
        assertEquals(FeedSource.Kind.RSS, s.kind)
        assertEquals("Tech", s.topic)
        assertEquals("https://blog.example.org/feed", s.siteUrl)
        assertTrue(s.enabled)
    }
}
