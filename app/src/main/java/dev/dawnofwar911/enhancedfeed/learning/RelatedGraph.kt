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
 * Enhanced Feed: which subjects turn up together in what you read (docs/LEARNING.md, "Related
 * topics"), the source of adjacent exploration. Nodes are a story's topic ("t:science", never "Top
 * stories") and its names (entity phrases, "ph:" + tokens, as [ReadingDays] keys them). Each story
 * you really engage with (read past a glance, heart, save, share) links every pair of its own
 * nodes by [STORY_WEIGHT], and each of its nodes to the names of the other stories about the same
 * event (its card's related coverage, Google News stories included) by [COVERAGE_WEIGHT]. Links
 * fade (half-life [HALF_LIFE_MS]); at most [MAX_EDGES] are kept (the weakest go). On the phone only:
 * not in backups, the debug report shows only its size, Reset all learning clears it. Immutable,
 * pure Kotlin, unit tested (RelatedTopicsTest).
 */
data class RelatedGraph(
    val labels: Map<String, String> = emptyMap(),
    val edges: Map<String, Edge> = emptyMap(),
) {
    data class Edge(val weight: Double, val at: Long) {
        fun weightAt(now: Long): Double = InterestModel.decay(weight, now - at, HALF_LIFE_MS)
    }

    /** One subject: its key ("t:…" or "ph:…") and how it was written. */
    data class Node(val key: String, val label: String)

    val size: Int get() = edges.size

    fun label(key: String): String = labels[key] ?: key.substringAfter(':')

    /** The link between [a] and [b] now (0 when none). */
    fun weight(a: String, b: String, now: Long): Double = edges[edgeKey(a, b)]?.weightAt(now) ?: 0.0

    /** Every subject linked to [key], strongest first. */
    fun neighbours(key: String, now: Long): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        for ((k, e) in edges) {
            val tab = k.indexOf(SEP)
            val a = k.substring(0, tab)
            val b = k.substring(tab + 1)
            val other = when (key) {
                a -> b
                b -> a
                else -> continue
            }
            out += other to e.weightAt(now)
        }
        return out.sortedByDescending { it.second }
    }

    /**
     * A story you engaged with: [story] its own subjects, [coverage] the names of other stories about
     * the same event. Returns the graph with the links added.
     */
    fun record(story: List<Node>, coverage: List<Node>, now: Long): RelatedGraph {
        val own = story.filter { it.key.isNotBlank() && it.label.isNotBlank() }.distinctBy { it.key }.take(MAX_NODES)
        if (own.isEmpty()) return this
        val ownKeys = own.mapTo(HashSet()) { it.key }
        val more = coverage.filter { it.key.isNotBlank() && it.label.isNotBlank() && it.key !in ownKeys }.distinctBy { it.key }.take(MAX_NODES)
        val map = LinkedHashMap(edges)
        val names = LinkedHashMap(labels)
        fun link(a: String, b: String, amount: Double) {
            val key = edgeKey(a, b)
            val old = map.remove(key)
            val w = (old?.weightAt(now) ?: 0.0) + amount
            map[key] = Edge(w.coerceAtMost(MAX_WEIGHT), now)
        }
        for (i in own.indices) for (j in i + 1 until own.size) link(own[i].key, own[j].key, STORY_WEIGHT)
        for (a in own) for (b in more) link(a.key, b.key, COVERAGE_WEIGHT)
        (own + more).forEach { names[it.key] = it.label.trim() }
        return RelatedGraph(names, map).pruned(now)
    }

    /** Faded links dropped, at most [MAX_EDGES] (down to [PRUNE_TO], the weakest first), labels of linked subjects only. */
    fun pruned(now: Long): RelatedGraph {
        var kept = edges.filterValues { it.weightAt(now) >= MIN_KEPT }
        if (kept.size > MAX_EDGES) {
            kept = kept.entries.sortedByDescending { it.value.weightAt(now) }.take(PRUNE_TO).associateTo(LinkedHashMap()) { it.key to it.value }
        }
        val used = HashSet<String>()
        kept.keys.forEach { k -> k.split(SEP).forEach { used += it } }
        val names = labels.filterKeys { it in used }
        return if (kept.size == edges.size && names.size == labels.size) this else RelatedGraph(names, kept)
    }

    fun encode(): String = JSONObject().apply {
        put("l", JSONObject().apply { labels.forEach { (k, v) -> put(k, v) } })
        put(
            "e",
            JSONArray().apply {
                edges.forEach { (k, e) ->
                    val (a, b) = k.split(SEP)
                    put(JSONArray().put(a).put(b).put(Math.round(e.weight * 1000) / 1000.0).put(e.at))
                }
            },
        )
    }.toString()

    companion object {
        const val STORY_WEIGHT = 1.0
        const val COVERAGE_WEIGHT = 0.5
        const val MAX_WEIGHT = 20.0
        const val HALF_LIFE_MS = 30 * InterestModel.DAY_MS
        const val MAX_NODES = 6
        const val MAX_EDGES = 1_500
        const val PRUNE_TO = 1_300
        const val MIN_KEPT = 0.05
        private const val SEP = '\t'
        private const val TOP_STORIES_KEY = "t:top stories"

        fun edgeKey(a: String, b: String): String = if (a <= b) "$a$SEP$b" else "$b$SEP$a"

        /** A story's subjects: its topic (unless [skipTopic], and never "Top stories") and its names. */
        fun nodes(story: StoryKeys, skipTopic: Boolean = false): List<Node> {
            val out = ArrayList<Node>()
            if (!skipTopic && story.topic.isNotBlank() && story.topicKey != TOP_STORIES_KEY) out += Node(story.topicKey, story.topic.trim())
            story.entities.forEach { e -> if (e.tokens.isNotEmpty()) out += Node(ReadingDays.phrase(e.tokens), e.label) }
            return out
        }

        /** Only a story's names (for related coverage: another outlet's topic says nothing). */
        fun names(story: StoryKeys): List<Node> = nodes(story, skipTopic = true)

        fun decode(text: String?): RelatedGraph = runCatching {
            val o = JSONObject(text ?: return RelatedGraph())
            val names = LinkedHashMap<String, String>()
            o.optJSONObject("l")?.let { l -> for (k in l.keys()) names[k] = l.optString(k) }
            val map = LinkedHashMap<String, Edge>()
            val e = o.optJSONArray("e") ?: JSONArray()
            for (i in 0 until e.length()) {
                val row = e.optJSONArray(i) ?: continue
                val a = row.optString(0)
                val b = row.optString(1)
                if (a.isBlank() || b.isBlank() || a == b) continue
                map[edgeKey(a, b)] = Edge(row.optDouble(2, 0.0), row.optLong(3, 0L))
            }
            RelatedGraph(names, map)
        }.getOrDefault(RelatedGraph())
    }
}
