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
import android.os.SystemClock
import android.util.Log
import dev.dawnofwar911.enhancedfeed.glance.GlanceNet
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Enhanced Feed: looks up on Wikidata what kind each topic you follow is ([FollowKinds.Lookup]),
 * after a refresh and when Topics, people & teams opens. Free and keyless (Wikidata's public API,
 * with the app's user agent); each name is looked up once and the answer kept for good, so once your
 * topics are known nothing more is fetched. Gentle: one request every [REQUEST_GAP_MS], at most
 * [WIFI_NAMES] names a run on an unmetered network and [METERED_NAMES] on mobile data (none with
 * Lighter feed on and no Wi-Fi), and an hour's pause after Wikidata refuses (429/403).
 */
object FollowKindsRunner {
    private const val TAG = FeedDiagnostics.FEED_TAG

    const val REQUEST_GAP_MS = 1_200L
    const val WIFI_NAMES = 8
    const val METERED_NAMES = 1

    /** One name's lookup gives up after this (and is tried again next run). */
    const val NAME_TIMEOUT_MS = 60_000L

    const val REFUSED_PAUSE_MS = 60 * 60_000L

    private val running = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var pausedUntil = 0L

    /** Looks up what isn't known yet, in the background. */
    fun kick(context: Context) {
        val app = context.applicationContext
        scope.launch { run(app, FeedStore.get(app)) }
    }

    suspend fun run(context: Context, store: FeedStore) {
        if (!running.compareAndSet(false, true)) return
        try {
            lookUp(context, store)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "follow kinds: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
        } finally {
            running.set(false)
        }
    }

    private fun namesAllowed(context: Context, store: FeedStore): Int {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return 0
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return 0
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return 0
        return when {
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> WIFI_NAMES
            store.lighterFeed.value -> 0
            else -> METERED_NAMES
        }
    }

    private suspend fun lookUp(context: Context, store: FeedStore) {
        if (System.currentTimeMillis() < pausedUntil) return
        val cache = store.followKindCache.value
        val waiting = store.topicKinds().map { it.name }.filter { FollowKinds.needsLookup(it, cache) }.distinctBy { FollowKinds.key(it) }
        if (waiting.isEmpty()) {
            // Nothing to ask: make sure what is known is followed by name (after a restore, say).
            store.syncFollowEntities()
            return
        }
        val allowed = namesAllowed(context, store)
        if (allowed == 0) return
        val languages = listOf("en", store.edition.value.language)
        var last = 0L
        val fetch: suspend (String) -> String = { url ->
            val wait = last + REQUEST_GAP_MS - SystemClock.elapsedRealtime()
            if (wait > 0) delay(wait)
            last = SystemClock.elapsedRealtime()
            GlanceNet.get(context, url, maxAgeMs = 0L, diskCache = false, staleOk = false)
        }
        var classes = store.followKindCache.value.classes
        var done = 0
        for (name in waiting.take(allowed)) {
            val lookup = FollowKinds.Lookup(fetch, classes)
            val result = try {
                withTimeoutOrNull(NAME_TIMEOUT_MS) { lookup.classify(name, languages, System.currentTimeMillis()) }
            } catch (e: GlanceNet.HttpException) {
                if (e.code == 429 || e.code == 403) pausedUntil = System.currentTimeMillis() + REFUSED_PAUSE_MS
                Log.i(TAG, "follow kinds: Wikidata answered HTTP ${e.code}; trying again later")
                store.recordFollowKinds(emptyMap(), lookup.classes)
                return
            } catch (e: IOException) {
                store.recordFollowKinds(emptyMap(), lookup.classes)
                return
            }
            classes = lookup.classes
            val verdicts = if (result?.complete == true) mapOf(FollowKinds.key(name) to result.verdict) else emptyMap()
            store.recordFollowKinds(verdicts, classes)
            if (verdicts.isNotEmpty()) done++
        }
        Log.i(TAG, "follow kinds: looked up $done of ${waiting.size} waiting")
    }
}
