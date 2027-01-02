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

import org.json.JSONArray
import org.json.JSONObject

/**
 * Enhanced Feed: the feed refreshes in the background, like Google Discover, so opening it shows
 * fresh stories at once with nothing loading. Pure Kotlin, unit tested (FeedPrefetchTest);
 * [FeedPrefetchJob] schedules and runs it, [FeedRepository.prefetch] does the fetch.
 *
 * - While the feed is on screen it only fetches on a pull to refresh. Opening it never fetches
 *   (unless there is no stored view at all: the first run, or the cache cleared) and nothing
 *   refreshes it on a timer; the strip (scores, weather) is separate and still updates.
 * - Out of sight, a periodic job fetches about every [PERIOD_MS] on any network, not while the
 *   battery is low or Battery saver is on, not under the system's Data Saver on a metered network,
 *   and never while the feed shows ([decide]). Unlocking the phone asks for one too when the last
 *   fetch is older than [UNLOCK_AFTER_MS], at most once per [UNLOCK_GAP_MS] ([unlockDue]).
 *   Changing your topics or publications asks for one straight away ([Trigger.SOURCES]); if the
 *   feed is on screen it waits until it isn't.
 * - The result is the next view, ranked and stored ([encodeView]), with the top cards' pictures
 *   ready, so even a process started fresh shows it instantly ([decodeView]). Prefetched cards are
 *   never counted as seen: only cards on screen are.
 */
object FeedPrefetch {
    /** About how often the periodic job runs. */
    const val PERIOD_MS = 2 * 60 * 60_000L

    /** How late Android may run it within the period. */
    const val FLEX_MS = 30 * 60_000L

    /** Unlocking asks for a fetch once the last one is older than this. */
    const val UNLOCK_AFTER_MS = 30 * 60_000L

    /** ...at most this often. */
    const val UNLOCK_GAP_MS = 30 * 60_000L

    /** A fetch (a pull, say) this recent makes the periodic job skip its turn. */
    const val PERIODIC_MIN_GAP_MS = 30 * 60_000L

    /** Pictures got ready for this many of the top cards (the first screen and the next few). */
    const val WARM_CARDS = 8

    /**
     * How long the background refresh waits for the Wikidata lookups its fetch started (follow
     * kinds, and the clubs in sport topics' headlines, [SportTeams]) before the job ends: they are
     * paced a request every 1.2 s, and a job that ends lets Android stop the process before they run.
     */
    const val LOOKUP_WAIT_MS = 4 * 60_000L

    enum class Trigger { PERIODIC, UNLOCK, SOURCES }

    enum class Decision(val label: String) {
        RUN("run"),
        NO_SOURCES("no sources switched on"),
        VISIBLE("feed on screen"),
        BATTERY("battery low or Battery saver on"),
        DATA_SAVER("Data Saver on a metered network"),
        FRESH("fetched recently"),
    }

    /** What the job knows when it starts; times are [System.currentTimeMillis], 0 for never. */
    data class Conditions(
        val now: Long,
        val lastFetchAt: Long,
        val lastUnlockAt: Long = 0L,
        val visible: Boolean = false,
        val batteryLow: Boolean = false,
        val powerSave: Boolean = false,
        val dataSaver: Boolean = false,
        val hasSources: Boolean = true,
    )

    /** Whether a background fetch for [trigger] runs under [c]. */
    fun decide(trigger: Trigger, c: Conditions): Decision {
        if (!c.hasSources) return Decision.NO_SOURCES
        if (c.visible) return Decision.VISIBLE
        if (c.batteryLow || c.powerSave) return Decision.BATTERY
        if (c.dataSaver) return Decision.DATA_SAVER
        val since = c.now - c.lastFetchAt
        return when (trigger) {
            Trigger.PERIODIC -> if (c.lastFetchAt > 0L && since in 0 until PERIODIC_MIN_GAP_MS) Decision.FRESH else Decision.RUN
            Trigger.UNLOCK -> if (unlockDue(c.now, c.lastFetchAt, c.lastUnlockAt)) Decision.RUN else Decision.FRESH
            Trigger.SOURCES -> Decision.RUN
        }
    }

    /** The phone was unlocked at [now]: whether that is worth a fetch (cheap; checked before any job is scheduled). */
    fun unlockDue(now: Long, lastFetchAt: Long, lastUnlockAt: Long): Boolean {
        if (lastUnlockAt > 0L && now - lastUnlockAt in 0 until UNLOCK_GAP_MS) return false
        return lastFetchAt <= 0L || now - lastFetchAt !in 0 until UNLOCK_AFTER_MS
    }

    /** A skipped job asks again later (with the job's backoff) only for a change of sources made while the feed showed. */
    fun retryLater(trigger: Trigger, decision: Decision): Boolean = trigger == Trigger.SOURCES && decision == Decision.VISIBLE

    /** A view restored from [decodeView]: the cards in order, those below "Seen earlier", and when it was stored. */
    data class StoredView(val items: List<FeedCluster>, val seenIds: Set<String>, val storedAt: Long)

    /** The view on screen next time, as story ids only (the stories themselves are in the offline cache). */
    fun encodeView(items: List<FeedCluster>, seenIds: Set<String>, storedAt: Long): String {
        val cards = JSONArray()
        for (c in items) {
            val o = JSONObject().put("l", c.lead.id)
            if (c.others.isNotEmpty()) o.put("o", JSONArray(c.others.map { it.id }))
            if (c.spares.isNotEmpty()) o.put("s", JSONArray(c.spares.map { it.id }))
            c.exploring?.let { o.put("e", it) }
            c.related?.let { o.put("r", it) }
            if (c.topStories) o.put("t", true)
            cards.put(o)
        }
        return JSONObject()
            .put("v", 1)
            .put("at", storedAt)
            .put("seen", JSONArray(seenIds.filter { id -> items.any { it.id == id } }))
            .put("cards", cards)
            .toString()
    }

    /**
     * The stored view rebuilt from [json] with the cached stories [byId]: a card whose lead story is
     * no longer cached goes, as do missing stories inside a card. Null when nothing is left (or the
     * file is unreadable), so the feed ranks the cache instead.
     */
    fun decodeView(json: String?, byId: Map<String, FeedItem>): StoredView? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            if (root.optInt("v") != 1) return null
            fun ids(o: JSONObject, key: String): List<FeedItem> {
                val a = o.optJSONArray(key) ?: return emptyList()
                return (0 until a.length()).mapNotNull { byId[a.optString(it)] }
            }
            val cards = root.getJSONArray("cards")
            val items = (0 until cards.length()).mapNotNull { i ->
                val o = cards.getJSONObject(i)
                val lead = byId[o.optString("l")] ?: return@mapNotNull null
                FeedCluster(
                    lead = lead,
                    others = ids(o, "o"),
                    exploring = o.optString("e").takeIf { o.has("e") },
                    topStories = o.optBoolean("t"),
                    related = o.optString("r").takeIf { o.has("r") },
                    spares = ids(o, "s"),
                )
            }.distinctBy { it.id }
            if (items.isEmpty()) return null
            val seenArr = root.optJSONArray("seen") ?: JSONArray()
            val present = items.mapTo(HashSet()) { it.id }
            val seen = (0 until seenArr.length()).map { seenArr.optString(it) }.filterTo(LinkedHashSet()) { it in present }
            StoredView(items, seen, root.optLong("at"))
        }.getOrNull()
    }
}
