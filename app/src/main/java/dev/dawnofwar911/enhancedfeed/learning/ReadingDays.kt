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

package dev.dawnofwar911.enhancedfeed.learning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Enhanced Feed: on which days you really read something about a topic, a name (an entity phrase)
 * or an outlet, over the last [WINDOW_DAYS] days (docs/LEARNING.md, "From your reading"). A day
 * counts when you opened a story and stayed with it ([counts]: past a glance), or hearted, saved or
 * shared it. One busy evening is one day, so "read on 3+ separate days" means a habit, not a burst.
 * On the phone only (never in a backup or a debug report). Pure Kotlin, unit tested (ReadingAddsTest).
 *
 * Keys: [topic] "t:science", [phrase] "ph:lunar mission" (its tokens sorted), [outlet] "p:the example
 * times"; each entry keeps a label for display and, for an outlet, its site.
 */
data class ReadingDays(val entries: Map<String, Entry> = emptyMap()) {

    /** [topic]: for an outlet, the topic you last read it for (to prefer a section feed). */
    data class Entry(val label: String, val days: Set<Int>, val site: String? = null, val topic: String? = null)

    /** One thing a story was about, as [record] takes it. */
    data class Mark(val key: String, val label: String, val site: String? = null, val topic: String? = null)

    /** [marks] were read today ([now]); older days beyond the window are dropped. */
    fun record(marks: Collection<Mark>, now: Long): ReadingDays {
        if (marks.isEmpty()) return this
        val today = day(now)
        val map = LinkedHashMap(entries)
        for (m in marks) {
            if (m.key.isBlank() || m.label.isBlank()) continue
            val old = map.remove(m.key)
            map[m.key] = Entry(
                label = m.label.trim(),
                days = (old?.days.orEmpty() + today),
                site = m.site?.takeIf { it.isNotBlank() } ?: old?.site,
                topic = m.topic?.takeIf { it.isNotBlank() } ?: old?.topic,
            )
        }
        return ReadingDays(map).pruned(now)
    }

    /** On how many separate days of the last [window] days [key] was read. */
    fun daysIn(key: String, now: Long, window: Int = WINDOW_DAYS): Int {
        val today = day(now)
        return entries[key]?.days?.count { today - it in 0 until window } ?: 0
    }

    /** On how many separate days of the last [WINDOW_DAYS] days you read anything at all. */
    fun distinctDays(now: Long): Int {
        val today = day(now)
        return entries.values.flatMapTo(HashSet()) { e -> e.days.filter { today - it in 0 until WINDOW_DAYS } }.size
    }

    /** Days older than the window dropped, empty entries gone, at most [MAX_ENTRIES] (the most recent kept). */
    fun pruned(now: Long): ReadingDays {
        val today = day(now)
        val map = LinkedHashMap<String, Entry>()
        for ((key, e) in entries) {
            val days = e.days.filterTo(HashSet()) { today - it in 0 until WINDOW_DAYS }
            if (days.isNotEmpty()) map[key] = e.copy(days = days)
        }
        // Insertion order is last read first out: drop the entries read longest ago.
        while (map.size > MAX_ENTRIES) map.remove(map.keys.first())
        return if (map == entries) this else ReadingDays(map)
    }

    fun encode(): String = JSONObject().apply {
        for ((key, e) in entries) {
            put(key, JSONObject().put("l", e.label).put("d", JSONArray(e.days.sorted())).apply {
                if (e.site != null) put("s", e.site)
                if (e.topic != null) put("t", e.topic)
            })
        }
    }.toString()

    companion object {
        const val WINDOW_DAYS = 14
        const val MAX_ENTRIES = 400

        const val TOPIC = "t:"
        const val PHRASE = "ph:"
        const val OUTLET = "p:"

        fun day(now: Long): Int = Math.floorDiv(now, InterestModel.DAY_MS).toInt()

        fun topic(topic: String) = InterestKeys.topic(topic)
        fun phrase(tokens: Set<String>) = PHRASE + tokens.map { it.lowercase() }.sorted().joinToString(" ")
        fun outlet(publisher: String) = InterestKeys.publisher(publisher)

        /** The entity tokens of a [phrase] key. */
        fun tokensOf(key: String): List<String> = key.removePrefix(PHRASE).split(' ').filter { it.isNotBlank() }

        /**
         * Whether a visit of [dwellMs] counts as reading: past a bounce and past a glance at a story
         * of unknown length ([Dwell.scale] above 0).
         */
        fun counts(dwellMs: Long): Boolean = Dwell.scale(dwellMs, Dwell.DEFAULT_EXPECTED_MS) > 0.0

        /**
         * What a story you read was about: its topic (not "Top stories", which is a source), its
         * names, and, for a Google News story ([outletSite] set), its outlet.
         */
        fun marks(story: StoryKeys, outletSite: String?, skipTopic: Boolean): List<Mark> {
            val out = ArrayList<Mark>()
            if (!skipTopic && story.topic.isNotBlank()) out += Mark(topic(story.topic), story.topic.trim())
            story.entities.forEach { e -> if (e.tokens.isNotEmpty()) out += Mark(phrase(e.tokens), e.label) }
            if (outletSite != null && story.publisher.isNotBlank()) {
                out += Mark(outlet(story.publisher), story.publisher.trim(), outletSite, topic = story.topic.trim().takeUnless { skipTopic })
            }
            return out
        }

        fun decode(text: String?): ReadingDays = runCatching {
            val o = JSONObject(text ?: return ReadingDays())
            val map = LinkedHashMap<String, Entry>()
            for (key in o.keys()) {
                val e = o.optJSONObject(key) ?: continue
                val d = e.optJSONArray("d") ?: continue
                val days = (0 until d.length()).mapTo(HashSet()) { d.optInt(it) }
                val label = e.optString("l")
                if (label.isBlank()) continue
                map[key] = Entry(label, days, e.optString("s").takeIf { it.isNotBlank() }, e.optString("t").takeIf { it.isNotBlank() })
            }
            ReadingDays(map)
        }.getOrDefault(ReadingDays())
    }
}
