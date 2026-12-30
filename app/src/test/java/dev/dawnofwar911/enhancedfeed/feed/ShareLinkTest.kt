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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLinkTest {
    @Test
    fun findsTheLinkInSharedText() {
        assertEquals("https://example.com/a/b?x=1", ShareLink.extractUrl("Look at this https://example.com/a/b?x=1."))
        assertEquals("https://en.wikipedia.org/wiki/Heat_(film)", ShareLink.extractUrl("(https://en.wikipedia.org/wiki/Heat_(film))"))
        assertEquals("http://example.org", ShareLink.extractUrl("http://example.org"))
        assertNull(ShareLink.extractUrl("no link here"))
        assertNull(ShareLink.extractUrl(null))
        assertNull(ShareLink.extractUrl("ftp://example.com/file"))
    }

    @Test
    fun titleFromSubjectTextOrHost() {
        val url = "https://www.example.com/story"
        assertEquals("Big news", ShareLink.title("Big news", "$url", url))
        assertEquals("Headline here", ShareLink.title(null, "Headline here $url", url))
        assertEquals("Headline here", ShareLink.title(url, "Headline here - $url", url))
        assertEquals("example.com", ShareLink.title(null, url, url))
        assertEquals("example.com", ShareLink.title("", "", url))
    }

    @Test
    fun tellsFeedsFromPages() {
        assertTrue(ShareLink.looksLikeFeed("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel>"))
        assertTrue(ShareLink.looksLikeFeed("\uFEFF<feed xmlns=\"http://www.w3.org/2005/Atom\">"))
        assertFalse(ShareLink.looksLikeFeed("<!DOCTYPE html><html><head><title>x</title>"))
    }

    @Test
    fun discoversAnnouncedFeeds() {
        val html = """
            <html><head>
            <link rel="stylesheet" href="/s.css">
            <link rel="alternate" type="application/feed+json" href="/feed.json">
            <link type='application/atom+xml' rel='alternate' href='https://example.com/atom.xml'>
            <link rel="alternate" type="application/rss+xml" title="RSS" href="/rss.xml?a=1&amp;b=2" />
            <link rel="alternate" hreflang="fr" href="/fr/">
            </head></html>
        """.trimIndent()
        assertEquals(
            listOf("https://example.com/atom.xml", "https://example.com/rss.xml?a=1&b=2", "https://example.com/feed.json"),
            ShareLink.discoverFeeds(html, "https://example.com/some/page"),
        )
        assertEquals(emptyList<String>(), ShareLink.discoverFeeds("<html></html>", "https://example.com"))
    }
}
