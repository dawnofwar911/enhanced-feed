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
 * Enhanced Feed: which stories you have already seen or opened, for Discover-style refreshes
 * ([FeedFreshness]). Pure Kotlin, unit tested (FeedFreshnessTest).
 *
 * A story is *seen* once its card was on screen (mostly visible) for a second or more, at most once
 * per feed session ([dev.dawnofwar911.enhancedfeed.learning.ImpressionTracker]); [Entry.impressions]
 * counts those sessions. A story is *opened* when you read it. Every story of the card counts, so
 * the event stays seen when another outlet's story becomes its lead.
 *
 * Kept on the phone only (never backed up, exported or in a debug report): an entry is forgotten
 * [EXPIRY_MS] after it was last seen or opened, and at most [MAX_ENTRIES] are kept, the most recent.
 */
data class SeenStories(val entries: Map<String, Entry> = emptyMap()) {

    data class Entry(
        /** Feed sessions the story's card was on screen for a second or more. */
        val impressions: Int,
        /** When it was last on screen or opened ([System.currentTimeMillis]). */
        val lastSeenAt: Long,
        /** When it was opened, or 0. */
        val openedAt: Long = 0L,
    )

    operator fun get(id: String): Entry? = entries[id]

    /** One impression for each card of [cards] (each a card's story ids). */
    fun recordImpressions(cards: Collection<Collection<String>>, now: Long): SeenStories {
        if (cards.isEmpty()) return this
        val map = LinkedHashMap(entries)
        for (ids in cards) {
            for (id in ids.take(MAX_IDS_PER_CARD)) {
                val old = map.remove(id)
                map[id] = Entry((old?.impressions ?: 0) + 1, now, old?.openedAt ?: 0L)
            }
        }
        return SeenStories(map).pruned(now)
    }

    /** [ids] were opened (a story, or every story of its card). */
    fun recordOpened(ids: Collection<String>, now: Long): SeenStories {
        if (ids.isEmpty()) return this
        val map = LinkedHashMap(entries)
        for (id in ids.take(MAX_IDS_PER_CARD)) {
            val old = map.remove(id)
            map[id] = Entry(maxOf(old?.impressions ?: 0, 1), now, now)
        }
        return SeenStories(map).pruned(now)
    }

    /** Without entries older than [EXPIRY_MS], and at most [MAX_ENTRIES] (the most recent). */
    fun pruned(now: Long): SeenStories {
        val kept = entries.entries
            .filter { now - it.value.lastSeenAt in 0 until EXPIRY_MS }
            .sortedBy { it.value.lastSeenAt }
            .takeLast(MAX_ENTRIES)
        if (kept.size == entries.size && kept.map { it.key } == entries.keys.toList()) return this
        val map = LinkedHashMap<String, Entry>(kept.size * 2)
        kept.forEach { map[it.key] = it.value }
        return SeenStories(map)
    }

    /** One line per story: `id TAB impressions TAB lastSeenAt TAB openedAt`. */
    fun encode(): String = buildString {
        for ((id, e) in entries) {
            if (id.any { it == '\t' || it == '\n' }) continue
            append(id).append('\t').append(e.impressions).append('\t').append(e.lastSeenAt).append('\t').append(e.openedAt).append('\n')
        }
    }

    companion object {
        /** Seen state is forgotten this long after a story was last seen or opened. */
        const val EXPIRY_MS = 48 * 60 * 60_000L

        /** The most stories remembered (each card's stories count separately). */
        const val MAX_ENTRIES = 1500

        /** The most stories of one card remembered (big events have dozens). */
        const val MAX_IDS_PER_CARD = 12

        /** Reads [encode]'s text; bad lines are skipped, expired entries dropped. */
        fun decode(text: String?, now: Long): SeenStories {
            if (text.isNullOrBlank()) return SeenStories()
            val map = LinkedHashMap<String, Entry>()
            for (line in text.lineSequence()) {
                val f = line.split('\t')
                if (f.size < 4 || f[0].isEmpty()) continue
                val impressions = f[1].toIntOrNull() ?: continue
                val seenAt = f[2].toLongOrNull() ?: continue
                val openedAt = f[3].toLongOrNull() ?: continue
                map[f[0]] = Entry(impressions.coerceAtLeast(0), seenAt, openedAt.coerceAtLeast(0L))
            }
            return SeenStories(map).pruned(now)
        }
    }
}
