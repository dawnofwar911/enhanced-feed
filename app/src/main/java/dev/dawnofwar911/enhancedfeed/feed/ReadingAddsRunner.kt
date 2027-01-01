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
import android.util.Log
import dev.dawnofwar911.enhancedfeed.glance.GlanceNet
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Enhanced Feed: runs "From your reading" ([ReadingAdds]) after a refresh, never at any other time.
 * A topic needs no network (it is a Google News search). An outlet's feed is looked for only on an
 * unmetered network (Wi-Fi) with Lighter feed off: its homepage, then at most
 * [FeedDiscovery.MAX_TRIES] feeds, each with GlanceNet's 15 s timeouts and the whole search cut off
 * after [DISCOVERY_TIMEOUT_MS]. Free, public pages only.
 */
object ReadingAddsRunner {
    private const val TAG = FeedDiagnostics.FEED_TAG

    /** The whole search for one outlet's feed gives up after this. */
    const val DISCOVERY_TIMEOUT_MS = 45_000L

    private val running = AtomicBoolean(false)

    suspend fun afterRefresh(context: Context, store: FeedStore) {
        if (!running.compareAndSet(false, true)) return
        try {
            run(context, store)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "reading: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
        } finally {
            running.set(false)
        }
    }

    private suspend fun run(context: Context, store: FeedStore) {
        val now = System.currentTimeMillis()
        var candidates = store.readingCandidates(now)
        // A suggestion that no longer applies (followed, muted, added another way) goes.
        store.readingAdds.value.suggestion?.let { s -> if (candidates.none { it.key == s.key }) store.clearReadingSuggestion() }

        when (val topic = ReadingAdds.next(ReadingAdds.Kind.TOPIC, candidates, store.readingAdds.value, store.autoAdd.value, now)) {
            is ReadingAdds.Action.Add -> if (store.addFromReading(topic.candidate, auto = true)) Log.i(TAG, "reading: added a topic from your reading")
            is ReadingAdds.Action.Suggest -> store.suggestFromReading(topic.candidate)
            ReadingAdds.Action.None -> Unit
        }

        candidates = store.readingCandidates(now)
        val action = ReadingAdds.next(ReadingAdds.Kind.PUBLICATION, candidates, store.readingAdds.value, store.autoAdd.value, now)
        val outlet = when (action) {
            is ReadingAdds.Action.Add -> action.candidate
            is ReadingAdds.Action.Suggest -> action.candidate
            ReadingAdds.Action.None -> return
        }
        if (!mayUseNetwork(context, store)) return
        val result = withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) { discover(context, outlet) } ?: return
        val (url, parsed) = result.found ?: run {
            // No feed: the learning keeps boosting the outlet; it isn't looked for again for a while.
            store.readingNoFeed(outlet.key)
            Log.i(TAG, "reading: no feed found for an outlet you read")
            return
        }
        val withFeed = outlet.copy(feedUrl = url)
        if (action is ReadingAdds.Action.Add) {
            if (store.addFromReading(withFeed, auto = true, feedSite = parsed.siteUrl)) Log.i(TAG, "reading: added a publication from your reading")
        } else {
            store.suggestFromReading(withFeed)
        }
    }

    /** Whether the outlet search may use the network now: unmetered, and Lighter feed (data saver) off. */
    fun mayUseNetwork(context: Context, store: FeedStore): Boolean {
        if (store.lighterFeed.value) return false
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** [found]: the feed and what it parsed as, or null when the outlet has none we can read. */
    private class Discovery(val found: Pair<String, FeedParser.Parsed>?)

    private suspend fun discover(context: Context, outlet: ReadingAdds.Candidate): Discovery {
        val home = FeedDiscovery.homepage(outlet.site) ?: return Discovery(null)
        val html = try {
            GlanceNet.get(context, home, maxAgeMs = 0L, diskCache = false, staleOk = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        for (url in FeedDiscovery.candidates(html, home, outlet.topic)) {
            val parsed = try {
                FeedRepository.validate(context, url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: continue
            return Discovery(url to parsed)
        }
        return Discovery(null)
    }
}
