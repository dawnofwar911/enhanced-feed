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
import kotlin.math.abs

/**
 * Enhanced Feed: related-topic hunting and adjacency (docs/LEARNING.md, "Related topics"). Pure
 * Kotlin, unit tested (RelatedTopicsTest); the fetching is feed/RelatedHunt.
 *
 * - [anchors]: your strongest learned interests (topics and names, long-term at least
 *   [LearningMaturity.STRONG_LONG] or followed), strongest first.
 * - [plan]: for the top [ANCHORS] of them, the subjects most often seen with them in what you read
 *   ([RelatedGraph], linked at least [MIN_EDGE]) that you don't follow or know yet, taking turns
 *   between anchors, at most [Budget.related] ([MAX_RELATED]) Google News searches; their stories
 *   only ever fill adjacent exploration slots, labelled "Because you read about X".
 * - [volume]: followed or strong interests that no source covers and that the fetched stories barely
 *   mention (fewer than [MIN_COVER]), at most [Budget.volume] ([MAX_VOLUME]) Google News searches;
 *   their stories rank as ordinary cards, so the feed isn't starved to generic news.
 * - [Adjacency]: whether a story is adjacent to what you read (a name linked to an anchor that you
 *   have no opinion on yet, or a story the hunt fetched), and to which anchor.
 *
 * Rate limits: a new plan at most every [REPLAN_MS]; between plans the same searches are read from
 * the cache ([CACHE_MS]), so each search reaches the network at most every 6 hours. Lighter feed:
 * nothing; a metered network: half.
 */
object RelatedTopics {
    const val RELATED_PREFIX = "rel:"
    const val VOLUME_PREFIX = "int:"

    const val ANCHORS = 5
    const val MAX_RELATED = 6
    const val MAX_VOLUME = 3
    const val MIN_EDGE = 1.5
    const val MIN_COVER = 3

    /** A search's answer is reused this long (GlanceNet's cache). */
    const val CACHE_MS = 6 * 60 * 60_000L

    /** A new set of searches is planned at most this often. */
    const val REPLAN_MS = 6 * 60 * 60_000L

    private const val TOP_STORIES = "top stories"

    fun isRelated(sourceId: String) = sourceId.startsWith(RELATED_PREFIX)
    fun isVolume(sourceId: String) = sourceId.startsWith(VOLUME_PREFIX)
    fun isHunt(sourceId: String) = isRelated(sourceId) || isVolume(sourceId)

    enum class Kind(val prefix: String) { RELATED(RELATED_PREFIX), VOLUME(VOLUME_PREFIX) }

    /** One Google News search: [query], the [anchor] interest it is for. */
    data class Query(val kind: Kind, val query: String, val anchor: String) {
        val sourceId: String get() = kind.prefix + query.trim().lowercase()
    }

    data class Anchor(val key: String, val label: String, val score: Double)

    /** How many searches a refresh may run. */
    data class Budget(val related: Int, val volume: Int) {
        val total: Int get() = related + volume
    }

    /** Lighter feed (data saver): none. Metered network: half. Otherwise [MAX_RELATED] and [MAX_VOLUME]. */
    fun budget(lighterFeed: Boolean, metered: Boolean): Budget = when {
        lighterFeed -> Budget(0, 0)
        metered -> Budget(MAX_RELATED / 2, (MAX_VOLUME + 1) / 2)
        else -> Budget(MAX_RELATED, MAX_VOLUME)
    }

    // ---- Subjects in graph terms ----

    /** [key]'s score now: a topic's own, a name's tokens added. */
    fun nodeScore(model: InterestModel, key: String, now: Long): Double = when {
        key.startsWith(ReadingDays.PHRASE) ->
            ReadingDays.tokensOf(key).sumOf { model.score(InterestKeys.entity(it), now) }.coerceIn(-InterestModel.MAX_LOG, InterestModel.MAX_LOG)
        else -> model.score(key, now)
    }

    private fun nodeKeys(key: String): List<String> =
        if (key.startsWith(ReadingDays.PHRASE)) ReadingDays.tokensOf(key).map { InterestKeys.entity(it) } else listOf(key)

    fun nodePinned(model: InterestModel, key: String): Boolean = nodeKeys(key).any { model[it]?.pinned == true }

    fun nodeMuted(model: InterestModel, key: String): Boolean = nodeKeys(key).any { model.isMuted(it) }

    /** Your strongest learned interests as graph subjects, strongest first. */
    fun anchors(model: InterestModel, now: Long, limit: Int = ANCHORS): List<Anchor> {
        val topics = ArrayList<Anchor>()
        val names = HashMap<String, MutableList<Pair<String, Interest>>>()
        for ((key, i) in model.interests) {
            when (InterestKeys.kind(key)) {
                InterestKeys.Kind.TOPIC -> {
                    if (i.muted || key.removePrefix(InterestKeys.TOPIC) == TOP_STORIES) continue
                    if (i.pinned || i.longAt(now) >= LearningMaturity.STRONG_LONG) {
                        topics += Anchor(key, i.label.ifBlank { InterestKeys.defaultLabel(key) }, i.score(now))
                    }
                }
                InterestKeys.Kind.ENTITY -> if (i.label.isNotBlank()) names.getOrPut(i.label.lowercase()) { ArrayList() } += key to i
                else -> Unit
            }
        }
        val people = names.values.mapNotNull { members ->
            if (members.any { it.second.muted }) return@mapNotNull null
            val long = members.sumOf { it.second.longAt(now) }
            val pinned = members.any { it.second.pinned }
            if (!pinned && long < LearningMaturity.STRONG_LONG) return@mapNotNull null
            val tokens = members.mapTo(HashSet()) { it.first.removePrefix(InterestKeys.ENTITY) }
            val score = members.sumOf { it.second.score(now) }.coerceIn(-InterestModel.MAX_LOG, InterestModel.MAX_LOG)
            Anchor(ReadingDays.phrase(tokens), members.first().second.label, if (pinned) maxOf(score, InterestModel.PIN_LOG) else score)
        }
        return (topics + people).sortedByDescending { it.score }.take(limit)
    }

    /**
     * Whether [key] is worth hunting for an anchor: linked, not yours yet (not followed, muted or
     * already known either way), not something you already follow as a topic ([followed], lowercase).
     */
    private fun huntable(model: InterestModel, graph: RelatedGraph, key: String, anchorKeys: Set<String>, followed: Set<String>, now: Long): Boolean {
        if (key in anchorKeys) return false
        val label = graph.label(key).trim()
        if (label.length < 3 || label.lowercase() == TOP_STORIES || label.lowercase() in followed) return false
        if (nodePinned(model, key) || nodeMuted(model, key)) return false
        return abs(nodeScore(model, key, now)) < LearningMaturity.STRONG_LONG
    }

    /** The related-topic searches for now; see the object comment. */
    fun plan(graph: RelatedGraph, model: InterestModel, followed: Set<String>, now: Long, max: Int = MAX_RELATED): List<Query> {
        if (max <= 0 || graph.size == 0) return emptyList()
        val anchors = anchors(model, now)
        val anchorKeys = anchors.mapTo(HashSet()) { it.key }
        val perAnchor = anchors.map { a ->
            a to graph.neighbours(a.key, now)
                .filter { (k, w) -> w >= MIN_EDGE && huntable(model, graph, k, anchorKeys, followed, now) }
                .map { it.first }
        }
        val out = ArrayList<Query>()
        val used = HashSet<String>()
        var round = 0
        while (out.size < max && perAnchor.any { it.second.size > round }) {
            for ((anchor, keys) in perAnchor) {
                if (out.size >= max) break
                val key = keys.getOrNull(round) ?: continue
                val label = graph.label(key).trim()
                if (used.add(label.lowercase())) out += Query(Kind.RELATED, label, anchor.label)
            }
            round++
        }
        return out
    }

    /**
     * Searches for interests the feed is short of: anchors that are names you follow or read a lot,
     * not a topic you follow ([followed]), that fewer than [MIN_COVER] fetched stories mention
     * ([storiesAbout]).
     */
    fun volume(model: InterestModel, followed: Set<String>, storiesAbout: (Anchor) -> Int, now: Long, max: Int = MAX_VOLUME): List<Query> {
        if (max <= 0) return emptyList()
        return anchors(model, now, limit = ANCHORS * 2)
            .filter { it.key.startsWith(ReadingDays.PHRASE) && it.label.trim().length >= 3 && it.label.trim().lowercase() !in followed }
            .filter { storiesAbout(it) < MIN_COVER }
            .take(max)
            .map { Query(Kind.VOLUME, it.label.trim(), it.label.trim()) }
    }

    /**
     * Which of your anchors a story is adjacent to: [hunts] (source id to anchor) for a story the
     * hunt fetched; otherwise a story none of whose names you follow or already know, with a name
     * (or its topic, when you have no opinion on it) linked at least [MIN_EDGE] to an anchor. Built
     * once per ranking.
     */
    class Adjacency(
        private val model: InterestModel,
        private val graph: RelatedGraph,
        private val hunts: Map<String, String>,
        private val now: Long,
    ) {
        private val anchors = if (graph.size == 0) emptyList() else anchors(model, now)
        private val links: List<Pair<Anchor, Map<String, Double>>> = anchors.map { a ->
            a to graph.neighbours(a.key, now).filter { it.second >= MIN_EDGE }.toMap()
        }.filter { it.second.isNotEmpty() }

        fun anchorFor(story: StoryKeys): String? {
            hunts[story.sourceId]?.let { return it }
            if (links.isEmpty()) return null
            val names = story.entities.map { ReadingDays.phrase(it.tokens) }
            // A story about something you already know is yours, not exploring.
            if (names.any { nodePinned(model, it) || nodeMuted(model, it) || abs(nodeScore(model, it, now)) >= InterestModel.NEUTRAL_LOG }) return null
            if (nodeMuted(model, story.topicKey)) return null
            val subjects = names + if (abs(model.score(story.topicKey, now)) < InterestModel.NEUTRAL_LOG && model[story.topicKey]?.pinned != true) listOf(story.topicKey) else emptyList()
            var best: Pair<String, Double>? = null
            for ((anchor, near) in links) {
                for (s in subjects) {
                    val w = near[s] ?: continue
                    val strength = w * anchor.score
                    if (best == null || strength > best.second) best = anchor.label to strength
                }
            }
            return best?.first
        }
    }

    // ---- What the hunt ran (on the phone only) ----

    /**
     * The searches in use ([queries]), when they were planned ([plannedAt]), and what the last
     * refresh did ([lastRun]: searches read, [lastNetwork]: of them, how many went to the network).
     */
    data class State(
        val queries: List<Query> = emptyList(),
        val plannedAt: Long = 0L,
        val lastRun: Int = 0,
        val lastNetwork: Int = 0,
        val lastRunAt: Long = 0L,
    ) {
        /** Source id to the anchor it is for, for the ranker and "Why this story?". */
        val anchors: Map<String, String> get() = queries.associate { it.sourceId to it.anchor }

        /** Whether a new plan is due: none yet, older than [REPLAN_MS], or from the future (a clock change). */
        fun due(now: Long): Boolean = queries.isEmpty() || now - plannedAt !in 0L until REPLAN_MS

        fun encode(): String = JSONObject()
            .put("at", plannedAt)
            .put("run", lastRun)
            .put("net", lastNetwork)
            .put("runAt", lastRunAt)
            .put("q", JSONArray().apply { queries.forEach { put(JSONArray().put(it.kind.name).put(it.query).put(it.anchor)) } })
            .toString()

        companion object {
            fun decode(text: String?): State = runCatching {
                val o = JSONObject(text ?: return State())
                val q = o.optJSONArray("q") ?: JSONArray()
                val list = (0 until q.length()).mapNotNull { i ->
                    val row = q.optJSONArray(i) ?: return@mapNotNull null
                    val kind = runCatching { Kind.valueOf(row.optString(0)) }.getOrNull() ?: return@mapNotNull null
                    val query = row.optString(1).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    Query(kind, query, row.optString(2).ifBlank { query })
                }
                State(list, o.optLong("at"), o.optInt("run"), o.optInt("net"), o.optLong("runAt"))
            }.getOrDefault(State())
        }
    }
}
