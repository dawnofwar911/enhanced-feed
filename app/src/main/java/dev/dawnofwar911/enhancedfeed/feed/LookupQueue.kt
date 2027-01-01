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

/**
 * Enhanced Feed: the stories waiting for a Google News lookup ([FeedImages]), nearest the screen
 * first. Pure Kotlin, not thread safe (the caller locks), unit tested (LookupQueueTest).
 *
 * Each waiting story ([add]) has one or more holders: the feed's look-ahead asks with the card's
 * position, a card on screen asks with [ON_SCREEN]. A story's distance from the screen is its
 * nearest holder's: 0 on screen (or inside the visible range from [viewport]), n cards below the
 * last visible one, or [BEHIND] plus how far above the first visible one (already scrolled past).
 *
 * - [next] takes the nearest story and drops any that are scrolled past ([dropped]): a Google
 *   lookup is spent on what the reader is about to see, not on what they already passed.
 * - When [maxPending] stories wait, a nearer one pushes the farthest out ([Added.evicted]) and a
 *   farther one is turned away ([add] returns null). Neither is lost: [FeedImages] keeps them as
 *   "queued for later" and asks again once the lane has room.
 */
class LookupQueue(private val maxPending: Int) {

    private class Entry(val key: String, val since: Long) {
        val holders = HashMap<Long, Int>()
    }

    /** A story added ([token] releases this holder) and any farther stories it pushed out. */
    data class Added(val token: Long, val evicted: List<String>)

    /** The story to look up now (null when none) and the stories dropped as scrolled past. */
    data class Next(val key: String?, val dropped: List<String>)

    private val entries = LinkedHashMap<String, Entry>()
    private var first = 0
    private var last = -1
    private var tokens = 0L
    private var order = 0L

    /** The cards on screen now, by position (first and last visible). */
    fun viewport(firstVisible: Int, lastVisible: Int) {
        first = firstVisible
        last = lastVisible
    }

    fun distance(index: Int): Int = when {
        index == ON_SCREEN -> 0
        index < first -> BEHIND + (first - index)
        index <= last -> 0
        else -> index - last
    }

    private fun distanceOf(e: Entry): Int = e.holders.values.minOfOrNull(::distance) ?: Int.MAX_VALUE

    /** Whether [key] is waiting. */
    operator fun contains(key: String): Boolean = key in entries

    val size: Int get() = entries.size

    /**
     * [key] waits for a lookup, held at [index] (a card position or [ON_SCREEN]). A story already
     * waiting gains a holder. Null when the queue is full of nearer stories.
     */
    fun add(key: String, index: Int): Added? {
        val token = ++tokens
        entries[key]?.let {
            it.holders[token] = index
            return Added(token, emptyList())
        }
        val evicted = ArrayList<String>()
        if (entries.size >= maxPending) {
            val worst = entries.values.maxWith(compareBy<Entry>({ distanceOf(it) }, { it.since }))
            if (distanceOf(worst) <= distance(index)) return null
            entries.remove(worst.key)
            evicted += worst.key
        }
        entries[key] = Entry(key, ++order).also { it.holders[token] = index }
        return Added(token, evicted)
    }

    /** A holder stops waiting (its card went away). True when nobody waits for [key] any more. */
    fun release(key: String, token: Long): Boolean {
        val e = entries[key] ?: return true
        e.holders.remove(token)
        if (e.holders.isNotEmpty()) return false
        entries.remove(key)
        return true
    }

    /** Takes the nearest story (oldest first on a tie), dropping those scrolled past. */
    fun next(): Next {
        val dropped = entries.values.filter { distanceOf(it) >= BEHIND }.map { it.key }
        dropped.forEach(entries::remove)
        val best = entries.values.minWithOrNull(compareBy<Entry>({ distanceOf(it) }, { it.since })) ?: return Next(null, dropped)
        entries.remove(best.key)
        return Next(best.key, dropped)
    }

    /** Empties the queue (Google paused, hourly cap) and says which stories were waiting. */
    fun clear(): List<String> = entries.keys.toList().also { entries.clear() }

    companion object {
        /** A card on screen now (its own picture request), nearest of all. */
        const val ON_SCREEN = -1

        /** Added to the distance of a card above the screen, so it always sorts (and drops) last. */
        const val BEHIND = 1_000_000
    }
}
