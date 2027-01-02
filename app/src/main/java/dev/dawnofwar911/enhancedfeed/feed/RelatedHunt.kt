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

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.dawnofwar911.enhancedfeed.glance.GlanceNet
import dev.dawnofwar911.enhancedfeed.learning.RelatedTopics

/**
 * Enhanced Feed: the related-topic hunt and interest searches on a refresh (docs/LEARNING.md,
 * "Related topics"; the planning is [RelatedTopics], pure and unit tested). Free public Google News
 * RSS searches only, in the edition's language:
 * - at most [RelatedTopics.MAX_RELATED] searches for subjects related to your strongest interests
 *   (their stories only fill adjacent exploration slots) and [RelatedTopics.MAX_VOLUME] for
 *   interests the feed is short of (their stories rank as ordinary cards);
 * - a new plan at most every 6 hours; each search is read from the cache for 6 hours, so it reaches
 *   the network at most that often;
 * - none with Lighter feed on, half on a metered network ([RelatedTopics.budget]).
 */
object RelatedHunt {
    /** The budget for now: Lighter feed and the network type ([RelatedTopics.budget]). */
    fun budget(context: Context, store: FeedStore): RelatedTopics.Budget =
        RelatedTopics.budget(store.lighterFeed.value, metered(context))

    private fun metered(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return true) ?: return true
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(true)

    /** Lowercase names of what you already follow: the topics and searches of sources that are on. */
    private fun followed(store: FeedStore): Set<String> =
        store.sources.value.filter { it.enabled }.flatMapTo(HashSet()) { s -> listOfNotNull(s.query, s.topic, s.title).map { it.trim().lowercase() } }

    /** Whether [item] is about [label]: its headline names it, or it came from that topic. */
    private fun mentions(item: FeedItem, label: String): Boolean =
        item.title.contains(label, ignoreCase = true) || item.topic.equals(label, ignoreCase = true)

    /**
     * The searches for this refresh, planned anew when due ([RelatedTopics.State.due]), cut to
     * [budget], without anything you have since started following. [recent]: the stories the feed
     * has now, for the interest searches (none are planned before the feed has stories).
     */
    fun plan(store: FeedStore, recent: List<FeedItem>, budget: RelatedTopics.Budget, now: Long): RelatedTopics.State {
        val followed = followed(store)
        val old = store.relatedHunt()
        val state = if (!old.due(now)) {
            old
        } else {
            val model = store.interests.value
            val related = RelatedTopics.plan(store.relatedGraph(), model, followed, now, RelatedTopics.MAX_RELATED)
            val volume = if (recent.isEmpty()) {
                emptyList()
            } else {
                RelatedTopics.volume(model, followed, { a -> recent.count { mentions(it, a.label) } }, now, RelatedTopics.MAX_VOLUME)
            }
            old.copy(queries = related + volume, plannedAt = now)
        }
        val kept = state.queries.filter { it.query.trim().lowercase() !in followed }
        val cut = kept.filter { it.kind == RelatedTopics.Kind.RELATED }.take(budget.related) +
            kept.filter { it.kind == RelatedTopics.Kind.VOLUME }.take(budget.volume)
        return state.copy(queries = cut)
    }

    /** The Google News search feed for one query, in [edition]. */
    fun source(query: RelatedTopics.Query, edition: Edition): FeedSource = FeedSource(
        id = query.sourceId,
        kind = FeedSource.Kind.GOOGLE_NEWS,
        title = query.query,
        url = FeedSource.googleNewsUrl(query.query, edition),
        topic = query.query,
        enabled = true,
        builtIn = true,
        siteUrl = "https://news.google.com",
        query = query.query,
    )

    /** How many of [sources] will go to the network (no answer cached in the last [RelatedTopics.CACHE_MS]). */
    fun networkCount(context: Context, sources: List<FeedSource>, now: Long): Int = sources.count { s ->
        val at = runCatching { GlanceNet.fetchedAt(context, s.url) }.getOrNull()
        at == null || now - at !in 0L until RelatedTopics.CACHE_MS
    }
}
