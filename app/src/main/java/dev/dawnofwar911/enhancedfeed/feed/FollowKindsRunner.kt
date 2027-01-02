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
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Network
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Trigger
import dev.dawnofwar911.enhancedfeed.glance.GlanceNet
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Enhanced Feed: looks up on Wikidata what kind each topic you follow is ([FollowKinds.Lookup]),
 * ahead of time and never because Topics, people & teams opened, so the page shows each chip in its
 * section from the start:
 * - the one-off background job after an update or the first launch ([FollowKindsJob], up to
 *   [FollowKinds.BATCH_NAMES] names; Wi-Fi first, mobile data allowed after a wait);
 * - after each feed refresh, for any name not looked up yet ([Trigger.REFRESH]);
 * - straight away when you follow a topic ([lookUpNow]: one name, usually well under a second's
 *   work; the Add field waits up to [FollowKinds.ADD_WAIT_MS] for it).
 * Free and keyless (Wikidata's public API, with the app's user agent); each name is looked up once
 * and the answer kept for good. Gentle: batch requests one every [REQUEST_GAP_MS] (a topic you just
 * followed goes first, [ADDED_GAP_MS] apart), limits per run from [FollowKinds.namesAllowed], and
 * an hour's pause after Wikidata refuses (429/403). Nothing on screen waits for a lookup: a name
 * not answered yet is placed by the local guess ([FollowKinds.placement]) and moves if the answer differs.
 */
object FollowKindsRunner {
    private const val TAG = FeedDiagnostics.FEED_TAG

    const val REQUEST_GAP_MS = 1_200L
    const val ADDED_GAP_MS = 300L

    /** One name's lookup gives up after this (and is tried again next run). */
    const val NAME_TIMEOUT_MS = 60_000L

    const val REFUSED_PAUSE_MS = 60 * 60_000L

    private const val YIELD_MS = 100L

    /** How a batch run ended. */
    enum class Outcome {
        /** Nothing is waiting any more. */
        DONE,

        /** Names are still waiting and another run now could look them up (cut short, or more than one run's worth). */
        MORE,

        /** Names are waiting but can't be looked up now (no network allowed, Wikidata's pause, another run busy). */
        WAIT,
    }

    private val running = AtomicBoolean(false)
    private val teamsRunning = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var pausedUntil = 0L

    /** Spaces requests out across every run; a topic you just followed doesn't wait behind a batch. */
    private val gate = Mutex()
    private var lastRequestAt = 0L
    private val added = AtomicInteger(0)
    private val single = HashMap<String, Deferred<Boolean>>()

    /** Looks up what isn't known yet, in the background (Developer options). */
    fun kick(context: Context) {
        val app = context.applicationContext
        scope.launch { run(app, FeedStore.get(app), Trigger.REFRESH) }
    }

    /**
     * Looks up the followed names not known yet, then (after a refresh) up to
     * [SportTeams.namesAllowed] of [teamNames], the names read in sport topics' headlines
     * ([SportTeams.candidates]), with the same pacing and pause. The team names don't wait on the
     * follow kinds: a batch already running elsewhere (the job after an update) no longer drops them.
     */
    suspend fun run(context: Context, store: FeedStore, trigger: Trigger = Trigger.REFRESH, teamNames: List<String> = emptyList()): Outcome {
        val outcome = if (!running.compareAndSet(false, true)) {
            Outcome.WAIT
        } else {
            try {
                lookUp(context, store, trigger)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "follow kinds: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
                Outcome.MORE
            } finally {
                running.set(false)
            }
        }
        if (teamNames.isNotEmpty() && teamsRunning.compareAndSet(false, true)) {
            try {
                lookUpTeams(context, store, teamNames)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "sport teams: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
            } finally {
                teamsRunning.set(false)
            }
        }
        return outcome
    }

    private fun network(context: Context): Network {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return Network.NONE
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return Network.NONE
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return Network.NONE
        return if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) Network.UNMETERED else Network.METERED
    }

    private fun waiting(store: FeedStore): List<String> {
        val cache = store.followKindCache.value
        return store.topicKinds().map { it.name.trim() }.filter { FollowKinds.needsLookup(it, cache) }.distinctBy { FollowKinds.key(it) }
    }

    private suspend fun lookUp(context: Context, store: FeedStore, trigger: Trigger): Outcome {
        val waiting = waiting(store)
        if (waiting.isEmpty()) {
            // Nothing to ask: make sure what is known is followed by name (after a restore, say).
            store.syncFollowEntities()
            return Outcome.DONE
        }
        if (System.currentTimeMillis() < pausedUntil) return Outcome.WAIT
        val allowed = FollowKinds.namesAllowed(trigger, network(context), store.lighterFeed.value)
        if (allowed == 0) {
            // A refresh on mobile data with Lighter feed on (or offline): the rest wait for Wi-Fi.
            if (trigger == Trigger.REFRESH) FollowKindsJob.schedule(context, Trigger.REFRESH)
            return Outcome.WAIT
        }
        val batch = waiting.take(allowed)
        var done = 0
        for (name in batch) {
            val key = FollowKinds.key(name)
            val mine = synchronized(single) { key !in single }
            if (mine && FollowKinds.needsLookup(name, store.followKindCache.value)) {
                when (lookUpOne(context, store, name, REQUEST_GAP_MS, yieldToAdded = true)) {
                    true -> done++
                    false -> Unit
                    null -> break
                }
            }
        }
        Log.i(TAG, "follow kinds: looked up $done of ${waiting.size} waiting ($trigger)")
        val left = waiting(store).size
        if (left > 0 && trigger == Trigger.REFRESH) FollowKindsJob.schedule(context, Trigger.REFRESH)
        return when {
            left == 0 -> Outcome.DONE
            System.currentTimeMillis() < pausedUntil -> Outcome.WAIT
            else -> Outcome.MORE
        }
    }

    /** Whether each of [names] is a sports team ([SportTeams]), each answer kept; how many were answered. */
    private suspend fun lookUpTeams(context: Context, store: FeedStore, names: List<String>): Int {
        if (System.currentTimeMillis() < pausedUntil) return 0
        val allowed = SportTeams.namesAllowed(network(context), store.lighterFeed.value)
        val batch = names.filter { SportTeams.key(it) !in SportTeams.withSeed(store.sportTeams.value).names }.take(allowed)
        if (batch.isEmpty()) return 0
        val languages = listOf("en", store.edition.value.language)
        val fetch: suspend (String) -> String = { url -> paced(context, url, REQUEST_GAP_MS, yieldToAdded = true) }
        var done = 0
        for (name in batch) {
            val lookup = FollowKinds.Lookup(fetch, store.followKindCache.value.classes, maxFetches = SportTeams.MAX_FETCHES)
            val answer = try {
                withTimeoutOrNull(NAME_TIMEOUT_MS) { lookup.team(name, languages) }
            } catch (e: GlanceNet.HttpException) {
                if (e.code == 429 || e.code == 403) pausedUntil = System.currentTimeMillis() + REFUSED_PAUSE_MS
                Log.i(TAG, "sport teams: Wikidata answered HTTP ${e.code}; trying again later")
                store.recordFollowKinds(emptyMap(), lookup.classes)
                break
            } catch (e: IOException) {
                store.recordFollowKinds(emptyMap(), lookup.classes)
                break
            }
            store.recordFollowKinds(emptyMap(), lookup.classes)
            if (answer?.complete == true) {
                store.recordSportTeams(mapOf(SportTeams.key(name) to SportTeams.entry(answer, System.currentTimeMillis())))
                done++
            }
        }
        Log.i(TAG, "sport teams: looked up $done of ${names.size} names in sport topics")
        return done
    }

    /**
     * Looks [name] up now, as you follow it: one name, at the front of the queue. Returns at once
     * (false) when it's known already, when offline or while Wikidata asked us to pause; a second
     * call for the same name while it runs gets the same lookup. True once its answer is kept.
     */
    fun lookUpNow(context: Context, name: String): Deferred<Boolean> {
        val app = context.applicationContext
        val store = FeedStore.get(app)
        val q = name.trim()
        val key = FollowKinds.key(q)
        if (!FollowKinds.needsLookup(q, store.followKindCache.value) || System.currentTimeMillis() < pausedUntil ||
            FollowKinds.namesAllowed(Trigger.ADDED, network(app), store.lighterFeed.value) == 0
        ) {
            return CompletableDeferred(false)
        }
        synchronized(single) {
            single[key]?.let { return it }
            val job = scope.async(start = CoroutineStart.LAZY) {
                try {
                    lookUpOne(app, store, q, ADDED_GAP_MS, yieldToAdded = false) == true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "follow kinds: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
                    false
                } finally {
                    added.decrementAndGet()
                    synchronized(single) { single.remove(key) }
                }
            }
            single[key] = job
            added.incrementAndGet()
            job.start()
            return job
        }
    }

    /** [lookUpNow], waiting at most [timeoutMs] for the answer; true when it is kept by then. */
    suspend fun awaitLookup(context: Context, name: String, timeoutMs: Long = FollowKinds.ADD_WAIT_MS): Boolean =
        withTimeoutOrNull(timeoutMs) { lookUpNow(context, name).await() } ?: false

    /** One name's lookup: true when its answer is kept, false when cut short, null when Wikidata or the network stopped it. */
    private suspend fun lookUpOne(context: Context, store: FeedStore, name: String, gapMs: Long, yieldToAdded: Boolean): Boolean? {
        val languages = listOf("en", store.edition.value.language)
        val fetch: suspend (String) -> String = { url -> paced(context, url, gapMs, yieldToAdded) }
        val lookup = FollowKinds.Lookup(fetch, store.followKindCache.value.classes)
        val result = try {
            withTimeoutOrNull(NAME_TIMEOUT_MS) { lookup.classify(name, languages, System.currentTimeMillis()) }
        } catch (e: GlanceNet.HttpException) {
            if (e.code == 429 || e.code == 403) pausedUntil = System.currentTimeMillis() + REFUSED_PAUSE_MS
            Log.i(TAG, "follow kinds: Wikidata answered HTTP ${e.code}; trying again later")
            store.recordFollowKinds(emptyMap(), lookup.classes)
            return null
        } catch (e: IOException) {
            store.recordFollowKinds(emptyMap(), lookup.classes)
            return null
        }
        val verdicts = if (result?.complete == true) mapOf(FollowKinds.key(name) to result.verdict) else emptyMap()
        store.recordFollowKinds(verdicts, lookup.classes)
        return verdicts.isNotEmpty()
    }

    /** GETs [url] at least [gapMs] after the last request of any run; a batch ([yieldToAdded]) lets a just-followed topic go first. */
    private suspend fun paced(context: Context, url: String, gapMs: Long, yieldToAdded: Boolean): String {
        while (true) {
            if (yieldToAdded && added.get() > 0) {
                delay(YIELD_MS)
                continue
            }
            val wait = gate.withLock {
                val w = lastRequestAt + gapMs - SystemClock.elapsedRealtime()
                if (w <= 0) lastRequestAt = SystemClock.elapsedRealtime()
                w
            }
            if (wait <= 0) break
            delay(wait.coerceAtMost(YIELD_MS))
        }
        return GlanceNet.get(context, url, maxAgeMs = 0L, diskCache = false, staleOk = false)
    }
}
