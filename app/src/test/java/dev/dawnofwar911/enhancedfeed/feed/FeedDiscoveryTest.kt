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
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding an outlet's feed from its homepage ([FeedDiscovery]). */
class FeedDiscoveryTest {
    private val home = "https://www.example-times.com/"

    private val page = """
        <html><head>
        <title>The Example Times</title>
        <link rel="stylesheet" href="/main.css">
        <link rel="alternate" type="application/rss+xml" title="The Example Times" href="/rss/all.xml">
        <LINK REL='alternate' TYPE='application/atom+xml' title='Science &amp; Space' href='https://www.example-times.com/science/atom.xml'>
        <link rel="alternate" type="application/rss+xml" title="Comments" href="/comments/feed">
        <link rel="alternate" hreflang="de" href="/de/">
        </head><body><link rel="alternate" type="application/rss+xml" href="/ignored-in-body.xml"></body></html>
    """.trimIndent()

    @Test fun homepageIsTheSiteRoot() {
        assertEquals("https://www.example-times.com/", FeedDiscovery.homepage("https://www.example-times.com/section/story?x=1"))
        assertEquals("https://example.org/", FeedDiscovery.homepage("example.org"))
        assertNull(FeedDiscovery.homepage(null))
        assertNull(FeedDiscovery.homepage(" "))
    }

    @Test fun alternatesAreReadFromTheHead() {
        val links = FeedDiscovery.alternates(page, home)
        assertEquals(
            listOf("https://www.example-times.com/rss/all.xml", "https://www.example-times.com/science/atom.xml"),
            links.map { it.url },
        )
        assertEquals("Science & Space", links[1].title)
    }

    @Test fun aSectionFeedForTheTopicComesFirstThenTheRestThenCommonPaths() {
        val science = FeedDiscovery.candidates(page, home, "Science")
        assertEquals("https://www.example-times.com/science/atom.xml", science[0])
        assertEquals("https://www.example-times.com/rss/all.xml", science[1])
        assertEquals("https://www.example-times.com/feed", science[2])
        assertEquals(FeedDiscovery.MAX_TRIES, science.size)
        // No topic: page order.
        assertEquals("https://www.example-times.com/rss/all.xml", FeedDiscovery.candidates(page, home, null)[0])
        // A page we couldn't read: the common paths.
        val blind = FeedDiscovery.candidates(null, home, "Science")
        assertEquals(FeedDiscovery.COMMON_PATHS.take(FeedDiscovery.MAX_TRIES).map { "https://www.example-times.com" + it }, blind)
        assertTrue(blind.none { it.contains("comments") })
    }
}
