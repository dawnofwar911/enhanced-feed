/*
 * Copyright (C) 2026 dawnofwar911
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

/** Big pictures only when big ([PictureSize]): the og:image upgrade and the thumbnail layout. */
class PictureSizeTest {
    private val feed = "https://site.example/thumb-300.jpg"
    private val page = "https://site.example/hero-1200.jpg"

    @Test fun onlySmallOrUnknownFeedPicturesAreLookedPast() {
        assertTrue(PictureSize.wantsUpgrade(null))
        assertTrue(PictureSize.wantsUpgrade(300))
        assertFalse(PictureSize.wantsUpgrade(976))
    }

    @Test fun aBiggerPagePictureReplacesASmallFeedOne() {
        val c = PictureSize.pick(feed, 300, PictureSize.Head(page, 1200, null))
        assertEquals(page, c.url)
        assertTrue(c.large)
    }

    @Test fun aPagePictureOfUnknownSizeReplacesASmallOneAndCountsAsLarge() {
        val c = PictureSize.pick(feed, 300, PictureSize.Head(page, null, "large"))
        assertEquals(page, c.url)
        assertTrue(c.large)
    }

    @Test fun aSmallerPagePictureIsIgnoredAndTheCardIsAThumbnail() {
        val c = PictureSize.pick(feed, 300, PictureSize.Head(page, 200, null))
        assertEquals(feed, c.url)
        assertFalse(c.large)
    }

    @Test fun noPagePictureKeepsTheFeedOneAtItsSize() {
        assertFalse(PictureSize.pick(feed, 300, PictureSize.Head(null, null, null)).large)
        assertTrue(PictureSize.pick(feed, null, PictureSize.Head(null, null, null)).large)
    }

    @Test fun maxImagePreviewIsRespected() {
        val none = PictureSize.pick(feed, 300, PictureSize.Head(page, 1200, "none"))
        assertEquals(feed, none.url)
        assertFalse(none.large)
        val standard = PictureSize.pick(feed, 300, PictureSize.Head(page, 1200, "standard"))
        assertEquals(page, standard.url)
        assertFalse(standard.large)
    }

    @Test fun storiesWithoutAFeedPictureUseThePage() {
        val c = PictureSize.pick(null, null, PictureSize.Head(page, 640, null))
        assertEquals(page, c.url)
        assertFalse(c.large)
        assertNull(PictureSize.pick(null, null, PictureSize.Head(null, null, null)).url)
    }

    @Test fun readsTheHead() {
        val html = """
            <head><meta name="robots" content="index, follow, max-image-preview:large, max-snippet:-1">
            <meta content="https://site.example/hero.jpg?a=1&amp;b=2" property="og:image" />
            <meta property="og:image:width" content="1600"><meta property="og:image:height" content="900"></head>
        """.trimIndent()
        val head = PictureSize.parseHead(html)
        assertEquals("https://site.example/hero.jpg?a=1&b=2", head.image)
        assertEquals(1600, head.width)
        assertEquals("large", head.maxPreview)
        val bare = PictureSize.parseHead("<head><meta name=\"twitter:image\" content=\"/img/x.png\"></head>")
        assertEquals("/img/x.png", bare.image)
        assertNull(bare.width)
        assertNull(bare.maxPreview)
    }

    @Test fun largeFromFeedTreatsUnknownAsLarge() {
        assertTrue(PictureSize.largeFromFeed(null))
        assertTrue(PictureSize.largeFromFeed(976))
        assertFalse(PictureSize.largeFromFeed(300))
    }
}
