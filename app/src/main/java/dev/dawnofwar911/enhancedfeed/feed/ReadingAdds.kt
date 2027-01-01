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

import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.ReadingDays
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

/**
 * Enhanced Feed: "From your reading" (docs/LEARNING.md). A topic, a name or an outlet you keep
 * reading, that you don't follow yet, is added to your topics or publications for you, or
 * suggested instead. Pure Kotlin, unit tested (ReadingAddsTest); [FeedStore] keeps the [State],
 * FeedRepository runs it after a refresh ([ReadingAddsRunner]).
 *
 * A candidate needs both:
 * - strength: its long-term score (the 60-day layer of [InterestModel]) at least [TOPIC_MIN_LONG]
 *   ([OUTLET_MIN_LONG] for an outlet), so one click never adds anything;
 * - habit: read on [MIN_DAYS] or more separate days of the last 14 ([ReadingDays]).
 * And it must not be a topic or publication already (on or off), followed (pinned), muted,
 * "Top stories" itself, or declined: Not now ([NOT_NOW_MS]), removed after being added
 * ([REMOVED_MS]), no feed found for an outlet ([NO_FEED_MS]) or Never.
 *
 * What happens to the strongest one of each kind ([next]): with "Add from your reading" on, at most
 * one topic and one publication a day are added, with a one-time notice and Undo, until
 * [MAX_AUTO] have been added that way; after that, or with the setting off, it is suggested (a card
 * in the feed, at most one a day, and in Settings).
 */
object ReadingAdds {
    const val MIN_DAYS = 3
    const val TOPIC_MIN_LONG = 0.15
    const val OUTLET_MIN_LONG = 0.08
    const val MAX_AUTO = 10
    const val NOT_NOW_MS = 30 * InterestModel.DAY_MS
    const val REMOVED_MS = 90 * InterestModel.DAY_MS
    const val NO_FEED_MS = 30 * InterestModel.DAY_MS
    const val NEVER = Long.MAX_VALUE

    enum class Kind { TOPIC, PUBLICATION }

    /**
     * Something you read a lot. [key] is its [ReadingDays] key; [site] an outlet's homepage;
     * [feedUrl] the outlet's feed once found ([FeedDiscovery]); [topic] the topic you read it for.
     */
    data class Candidate(
        val kind: Kind,
        val key: String,
        val label: String,
        val strength: Double,
        val site: String? = null,
        val feedUrl: String? = null,
        val topic: String? = null,
    )

    /** One addition from your reading: [auto] when added for you (counts towards [MAX_AUTO]). */
    data class Added(val kind: Kind, val key: String, val label: String, val sourceId: String, val at: Long, val auto: Boolean)

    data class State(
        val added: List<Added> = emptyList(),
        /** Reading key to until when it isn't offered ([NEVER] for good). */
        val declined: Map<String, Long> = emptyMap(),
        /** The suggestion showing (feed card and Settings), or null. */
        val suggestion: Candidate? = null,
        /** The day ([ReadingDays.day]) the last suggestion was made, so at most one a day. */
        val lastSuggestedDay: Int = -1,
        /** An automatic addition the feed hasn't told you about yet ("Added X to your topics"). */
        val notice: Added? = null,
    ) {
        val autoCount: Int get() = added.count { it.auto }

        fun isDeclined(key: String, now: Long): Boolean = (declined[key] ?: return false) > now

        fun addedToday(kind: Kind, now: Long): Boolean =
            added.any { it.auto && it.kind == kind && ReadingDays.day(it.at) == ReadingDays.day(now) }

        fun decline(key: String, until: Long, now: Long): State = copy(
            declined = (declined.filterValues { it > now } + (key to until)),
            suggestion = suggestion?.takeIf { it.key != key },
        )

        fun encode(): String = JSONObject()
            .put("added", JSONArray().apply {
                added.forEach { put(JSONObject().put("k", it.kind.name).put("key", it.key).put("l", it.label).put("id", it.sourceId).put("at", it.at).put("auto", it.auto)) }
            })
            .put("declined", JSONObject().apply { declined.forEach { (k, v) -> put(k, v) } })
            .put("day", lastSuggestedDay)
            .apply { suggestion?.let { put("suggestion", encode(it)) } }
            .apply { notice?.let { n -> put("notice", n.sourceId) } }
            .toString()

        companion object {
            fun decode(text: String?): State = runCatching {
                val o = JSONObject(text ?: return State())
                val added = ArrayList<Added>()
                o.optJSONArray("added")?.let { a ->
                    for (i in 0 until a.length()) {
                        val e = a.optJSONObject(i) ?: continue
                        val kind = runCatching { Kind.valueOf(e.optString("k")) }.getOrNull() ?: continue
                        added += Added(kind, e.optString("key"), e.optString("l"), e.optString("id"), e.optLong("at"), e.optBoolean("auto"))
                    }
                }
                val declined = HashMap<String, Long>()
                o.optJSONObject("declined")?.let { d -> for (k in d.keys()) declined[k] = d.optLong(k) }
                val noticeId = o.optString("notice").takeIf { it.isNotBlank() }
                State(
                    added = added,
                    declined = declined,
                    suggestion = o.optJSONObject("suggestion")?.let(::decodeCandidate),
                    lastSuggestedDay = o.optInt("day", -1),
                    notice = noticeId?.let { id -> added.lastOrNull { it.sourceId == id } },
                )
            }.getOrDefault(State())

            private fun encode(c: Candidate) = JSONObject().put("k", c.kind.name).put("key", c.key).put("l", c.label).put("s", c.strength)
                .apply {
                    c.site?.let { put("site", it) }
                    c.feedUrl?.let { put("feed", it) }
                    c.topic?.let { put("topic", it) }
                }

            private fun decodeCandidate(o: JSONObject): Candidate? {
                val kind = runCatching { Kind.valueOf(o.optString("k")) }.getOrNull() ?: return null
                val key = o.optString("key").ifBlank { return null }
                return Candidate(
                    kind, key, o.optString("l").ifBlank { return null }, o.optDouble("s", 0.0),
                    o.optString("site").takeIf { it.isNotBlank() },
                    o.optString("feed").takeIf { it.isNotBlank() },
                    o.optString("topic").takeIf { it.isNotBlank() },
                )
            }
        }
    }

    /** The interest keys behind a reading key: what Add pins and removing it unpins. */
    fun interestKeys(key: String): List<String> = when {
        key.startsWith(ReadingDays.PHRASE) -> ReadingDays.tokensOf(key).map { InterestKeys.entity(it) }
        else -> listOf(key)
    }

    /** Host without "www.", lowercase, or null. */
    fun host(url: String?): String? = runCatching { URI(url?.trim() ?: return null).host?.lowercase()?.removePrefix("www.") }.getOrNull()

    private fun sameName(a: String?, b: String?) = a != null && b != null && a.trim().equals(b.trim(), ignoreCase = true)

    /** Whether [label] is a topic already: a Google News topic by that name (on or off), or the topic of a source that's on. */
    fun topicCovered(label: String, sources: List<FeedSource>): Boolean =
        sources.any { (it.kind == FeedSource.Kind.GOOGLE_NEWS && (sameName(it.query, label) || sameName(it.title, label))) || (it.enabled && sameName(it.topic, label)) }

    /** Whether an outlet is a publication already: same site, or same name. */
    fun publicationCovered(label: String, site: String?, sources: List<FeedSource>): Boolean {
        val h = host(site)
        return sources.any { s ->
            s.kind == FeedSource.Kind.RSS &&
                (sameName(s.title.substringBefore(" · "), label) || (h != null && (host(s.siteUrl) == h || host(s.url) == h)))
        }
    }

    /** Every candidate now, strongest first. */
    fun candidates(days: ReadingDays, model: InterestModel, sources: List<FeedSource>, state: State, now: Long): List<Candidate> {
        val out = ArrayList<Candidate>()
        for ((key, entry) in days.entries) {
            val n = days.daysIn(key, now)
            if (n < MIN_DAYS || state.isDeclined(key, now)) continue
            val label = entry.label
            when {
                key.startsWith(ReadingDays.TOPIC) -> {
                    if (sameName(label, TopStories.TOPIC)) continue
                    val i = model[key]
                    if (i == null || i.muted || i.pinned) continue
                    val long = i.longAt(now)
                    if (long < TOPIC_MIN_LONG || topicCovered(label, sources)) continue
                    out += Candidate(Kind.TOPIC, key, label, long * n)
                }
                key.startsWith(ReadingDays.PHRASE) -> {
                    val keys = interestKeys(key)
                    if (keys.isEmpty()) continue
                    val members = keys.map { model[it] }
                    if (members.any { it == null || it.muted || it.pinned }) continue
                    val long = members.sumOf { it!!.longAt(now) }
                    if (long < TOPIC_MIN_LONG || topicCovered(label, sources)) continue
                    out += Candidate(Kind.TOPIC, key, label, long * n)
                }
                key.startsWith(ReadingDays.OUTLET) -> {
                    val site = entry.site ?: continue
                    val i = model[key]
                    if (i == null || i.muted) continue
                    val long = i.longAt(now)
                    if (long < OUTLET_MIN_LONG || publicationCovered(label, site, sources)) continue
                    out += Candidate(Kind.PUBLICATION, key, label, long * n, site = site, topic = entry.topic)
                }
            }
        }
        return out.sortedByDescending { it.strength }
    }

    sealed interface Action {
        /** Add it for you now (a publication only once its feed is found). */
        data class Add(val candidate: Candidate) : Action

        /** Suggest it (a publication only once its feed is found). */
        data class Suggest(val candidate: Candidate) : Action

        data object None : Action
    }

    /** Whether automatic adding may add one of [kind] now: on, under [MAX_AUTO], none of it today. */
    fun mayAutoAdd(kind: Kind, state: State, autoAdd: Boolean, now: Long): Boolean =
        autoAdd && state.autoCount < MAX_AUTO && !state.addedToday(kind, now)

    /** Whether a suggestion may be made now: none showing, none made today. */
    fun maySuggest(state: State, now: Long): Boolean = state.suggestion == null && state.lastSuggestedDay != ReadingDays.day(now)

    /**
     * What to do with the strongest candidate of [kind]. Past [MAX_AUTO], or with adding off, it is
     * suggested instead; already added one of [kind] today, it waits.
     */
    fun next(kind: Kind, candidates: List<Candidate>, state: State, autoAdd: Boolean, now: Long): Action {
        val c = candidates.firstOrNull { it.kind == kind && it.key != state.suggestion?.key } ?: return Action.None
        val asks = !autoAdd || state.autoCount >= MAX_AUTO
        return when {
            !asks && mayAutoAdd(kind, state, autoAdd, now) -> Action.Add(c)
            asks && maySuggest(state, now) -> Action.Suggest(c)
            else -> Action.None
        }
    }

    /** The source Add creates: a Google News topic, or the outlet's feed as a publication. */
    fun sourceFor(c: Candidate, edition: Edition, feedSite: String? = null): FeedSource? = when (c.kind) {
        Kind.TOPIC -> FeedSource.googleNews(c.label, edition = edition).copy(fromReading = c.key)
        Kind.PUBLICATION -> c.feedUrl?.let { url ->
            FeedSource.rss(url = url, title = c.label, topic = c.topic?.takeIf { it.isNotBlank() } ?: c.label, siteUrl = feedSite ?: c.site ?: url)
                .copy(fromReading = c.key)
        }
    }
}
