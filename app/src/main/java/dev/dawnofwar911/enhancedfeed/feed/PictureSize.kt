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

/**
 * Enhanced Feed: big pictures only when the picture is big, as Discover does (it shows a large
 * image only from about 1200 px wide, and only when the site allows `max-image-preview:large`).
 *
 * RSS feeds often carry a small thumbnail (a `media:thumbnail` is 300 px by default). When the
 * feed's picture is under [LARGE_PX] wide, or its width is unknown, [FeedImages] reads the
 * article's `<head>` once ([parseHead]): its og:image / twitter:image, `og:image:width` and the
 * robots `max-image-preview`, and uses the page's picture when it is bigger ([pick]). A card whose
 * picture is still small, or whose site asks for `max-image-preview:standard` or `none`, gets the
 * small square thumbnail layout ([Layout.THUMB]) instead of a stretched 16:9 crop. Pure Kotlin,
 * unit tested (PictureSizeTest).
 */
object PictureSize {
    /** Below this width a picture is small: a thumbnail card, and worth looking for a bigger one. */
    const val LARGE_PX = 800

    /** A card's shape, decided the first time it shows ([FeedImages.layoutFor]). */
    enum class Layout { NONE, THUMB, LARGE }

    /** What an article's `<head>` says about its picture. */
    data class Head(val image: String?, val width: Int?, val maxPreview: String?)

    /** The picture a card shows, and whether it is big enough for the large layout. */
    data class Choice(val url: String?, val large: Boolean)

    /** Whether a feed picture [feedWidth] px wide (null: unknown) is worth looking past. */
    fun wantsUpgrade(feedWidth: Int?): Boolean = feedWidth == null || feedWidth < LARGE_PX

    /**
     * The feed's picture ([feedUrl], [feedWidth]) against the page's ([head], its image already a
     * full URL): the page's when it is bigger, or when its size is unknown and the feed's is small
     * or unknown; never when the site says `max-image-preview:none`. Large when the chosen
     * picture's width is at least [LARGE_PX] (or unknown) and the site doesn't limit previews to
     * standard size.
     */
    fun pick(feedUrl: String?, feedWidth: Int?, head: Head): Choice {
        val preview = head.maxPreview?.lowercase()
        val usePage = head.image != null && head.image != feedUrl && preview != "none" && when {
            feedUrl == null -> true
            head.width != null -> head.width > (feedWidth ?: 0)
            else -> wantsUpgrade(feedWidth)
        }
        val url = if (usePage) head.image else feedUrl
        val width = if (usePage) head.width else feedWidth
        val limited = preview == "none" || preview == "standard"
        return Choice(url, url != null && !limited && (width == null || width >= LARGE_PX))
    }

    /** Large for a feed picture whose page wasn't read (yet): its width when known, else true. */
    fun largeFromFeed(feedWidth: Int?): Boolean = feedWidth == null || feedWidth >= LARGE_PX

    private fun meta(attr: String, value: String) = listOf(
        Regex("""<meta[^>]+$attr=["']$value["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+$attr=["']$value["']""", RegexOption.IGNORE_CASE),
    )

    private val IMAGE = meta("property", "og:image(?::secure_url|:url)?") + meta("name", "twitter:image(?::src)?") +
        Regex("""<link[^>]+rel=["']image_src["'][^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val WIDTH = meta("property", "og:image:width") + meta("name", "twitter:image:width")
    private val ROBOTS = meta("name", "(?:robots|googlebot)")
    private val PREVIEW = Regex("""max-image-preview\s*:\s*(none|standard|large)""", RegexOption.IGNORE_CASE)

    /** Reads the picture, its width and `max-image-preview` from an article's `<head>`. */
    fun parseHead(html: String): Head {
        val image = IMAGE.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) }
            ?.replace("&amp;", "&")?.replace("&#038;", "&")?.trim()?.takeIf { it.isNotEmpty() }
        val width = WIDTH.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1)?.trim()?.toIntOrNull() }?.takeIf { it > 0 }
        val preview = ROBOTS.asSequence()
            .flatMap { r -> r.findAll(html).map { it.groupValues[1] } }
            .firstNotNullOfOrNull { PREVIEW.find(it)?.groupValues?.get(1)?.lowercase() }
        return Head(image, width, preview)
    }
}
