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

package dev.dawnofwar911.enhancedfeed.share

import android.content.Context
import dev.dawnofwar911.enhancedfeed.feed.FeedParser
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedSource
import dev.dawnofwar911.enhancedfeed.feed.ShareLink
import dev.dawnofwar911.enhancedfeed.glance.GlanceNet
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Share to Feed's "Add publication": the RSS/Atom feed behind a shared link, if there is one. The
 * link itself may be a feed; otherwise the page's announced feeds are tried, then the site's home
 * page's (a story's page often announces none). Every candidate is fetched and parsed like Settings ›
 * Publications › Add by link ([FeedRepository.validate]), so only a real feed is offered.
 */
object ShareFeeds {
    suspend fun find(context: Context, url: String): FeedSource? = withContext(Dispatchers.IO) {
        tryFeed(context, url)?.let { return@withContext it }
        val tried = hashSetOf(url)
        for (page in listOfNotNull(url, siteRoot(url)).distinct()) {
            val html = fetch(context, page) ?: continue
            if (ShareLink.looksLikeFeed(html)) continue
            for (candidate in ShareLink.discoverFeeds(html, page).take(MAX_CANDIDATES)) {
                if (!tried.add(candidate)) continue
                tryFeed(context, candidate)?.let { return@withContext it }
            }
        }
        null
    }

    private suspend fun tryFeed(context: Context, url: String): FeedSource? = try {
        val parsed = FeedRepository.validate(context, url)
        val title = parsed.title?.takeIf { it.isNotBlank() } ?: FeedParser.host(url) ?: url
        FeedSource.rss(url = url, title = title, topic = title, siteUrl = parsed.siteUrl ?: url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun fetch(context: Context, url: String): String? = try {
        GlanceNet.get(context, url, maxAgeMs = 0L, diskCache = false, staleOk = false)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** "https://example.com/news/story" → "https://example.com/"; null when the link is the root. */
    private fun siteRoot(url: String): String? = runCatching {
        val u = URI(url)
        val root = URI(u.scheme, u.authority, "/", null, null).toString()
        root.takeIf { it.trimEnd('/') != url.trimEnd('/') }
    }.getOrNull()

    private const val MAX_CANDIDATES = 3
}
