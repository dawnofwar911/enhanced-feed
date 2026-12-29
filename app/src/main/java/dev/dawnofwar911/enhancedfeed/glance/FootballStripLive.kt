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

package dev.dawnofwar911.enhancedfeed.glance

import org.json.JSONObject

/**
 * Enhanced Feed: which match each followed team's strip pill shows, with Enhanced Glance's live
 * rules (FootballProvider.pass in dawnofwar911/enhanced-glance, PR #5, commit 7740068, merged to
 * main as 20e2c9f). Pure, so it is unit tested; FeedStrip does the fetching.
 *
 * Why: the strip used to read only the team page, whose nextEvent jumps to the NEXT fixture the
 * moment a match kicks off and is edge-cached for 2-4 minutes (29 Dec 2026, Spurs v Brighton
 * live while the pill said "Man City v Spurs · Sun 4:30pm"). Now:
 *
 * - Every match the strip has seen is kept ([Seen], on disk), with its last score and when it
 *   went to full time, so a match that has dropped off the team page and fixtures list is still
 *   known, and a fetch that drops the score mid-match keeps the last one
 *   ([GlanceFootball.keepScores]).
 * - A match in its live window ([GlanceFootball.isLiveWindow]: 5 min before kick-off to 5 min
 *   after full time) is read from the league scoreboard, then the summary ([liveCandidates]).
 * - A team whose schedule shows only its next fixture, with no match known from the last
 *   [PREVIOUS_FIXTURE_MS], has its results checked for a match that kicked off since
 *   ([needsResultsCheck]), and that match then goes to the scoreboard too.
 * - The pill: a live match, else a result for [GlanceFootball.FULL_TIME_SHOWN_MS] after full time,
 *   else the next kick-off within [UPCOMING_SHOWN_MS] ([phaseFor]).
 */
class FootballStripLive(seen: Map<String, Seen>, private val now: Long) {

    /** A match as last seen, and when it went to full time (0 if it hasn't). */
    data class Seen(val match: GlanceFootball.Match, val fullTimeAt: Long)

    private val matches = LinkedHashMap<String, GlanceFootball.Match>()
    private val fullTimeAt = HashMap<String, Long>()

    init {
        seen.values.forEach { s ->
            matches[s.match.id] = s.match
            if (s.fullTimeAt > 0) fullTimeAt[s.match.id] = s.fullTimeAt
        }
    }

    val all: Collection<GlanceFootball.Match> get() = matches.values

    fun match(id: String): GlanceFootball.Match? = matches[id]

    fun fullTimeAt(match: GlanceFootball.Match): Long = fullTimeAt[match.id] ?: (match.kickOff + ASSUMED_LENGTH_MS)

    /**
     * Takes a match from any source. A cached list never turns a match back to an earlier state
     * (a 3 h old fixtures list says PRE for a match the scoreboard has LIVE), a score the feed
     * dropped is kept, and full time is stamped when first seen.
     */
    fun merge(incoming: GlanceFootball.Match) {
        if (incoming.id.isBlank()) return
        val before = matches[incoming.id]
        if (before != null && before.state.ordinal > incoming.state.ordinal) return
        val match = GlanceFootball.keepScores(before, incoming)
        if (match.state == GlanceFootball.State.POST && before?.state != GlanceFootball.State.POST) {
            // Seen going to full time: now. Already finished when first seen: about 115 min after kick-off.
            fullTimeAt[match.id] = if (before != null) now else match.kickOff + ASSUMED_LENGTH_MS
        }
        matches[match.id] = match
    }

    private fun involves(match: GlanceFootball.Match, teamId: String) =
        match.home.teamId == teamId || match.away.teamId == teamId

    /** The team's matches to read live now (scoreboard, then summary). */
    fun liveCandidates(teamId: String): List<GlanceFootball.Match> =
        matches.values.filter { involves(it, teamId) && GlanceFootball.isLiveWindow(it, now, fullTimeAt[it.id]) }

    /**
     * True when nothing is known about a match of the team's that kicked off in the last
     * [PREVIOUS_FIXTURE_MS]: its schedule may already show the next fixture while the previous
     * one is being played or has just finished, so the results list is worth a look.
     */
    fun needsResultsCheck(teamId: String): Boolean =
        matches.values.none { involves(it, teamId) && it.kickOff <= now + LIVE_LEAD_MS && now - it.kickOff < PREVIOUS_FIXTURE_MS }

    /** What the team's pill shows now, or null. */
    fun phaseFor(teamId: String): GlanceFootball.Phase? {
        val own = matches.values.filter { involves(it, teamId) }
        own.firstOrNull { it.state == GlanceFootball.State.LIVE && now - it.kickOff < GlanceFootball.MAX_MATCH_MS }
            ?.let { return GlanceFootball.Phase.Live(it) }
        own.filter { it.state == GlanceFootball.State.POST && now - fullTimeAt(it) in 0L until GlanceFootball.FULL_TIME_SHOWN_MS }
            .maxByOrNull { it.kickOff }?.let { return GlanceFootball.Phase.FullTime(it) }
        val next = own.filter {
            it.state == GlanceFootball.State.PRE && it.kickOff - now <= UPCOMING_SHOWN_MS && now - it.kickOff < GlanceFootball.MAX_MATCH_MS
        }.minByOrNull { it.kickOff } ?: return null
        val minutes = ((next.kickOff - now + MINUTE - 1) / MINUTE).coerceAtLeast(0)
        return GlanceFootball.Phase.Upcoming(next, minutes)
    }

    /** A followed match is in its live window: the strip refreshes every [GlanceFootball.LIVE_POLL_MS]. */
    fun liveWindow(teamIds: Collection<String>): Boolean =
        teamIds.any { liveCandidates(it).isNotEmpty() }

    /** When the next followed match's live window opens (5 min before kick-off), or null. */
    fun nextWindowAt(teamIds: Collection<String>): Long? =
        matches.values.filter { m ->
            m.state == GlanceFootball.State.PRE && m.kickOff - LIVE_LEAD_MS > now && teamIds.any { involves(m, it) }
        }.minOfOrNull { it.kickOff - LIVE_LEAD_MS }

    /** What to keep for next time: matches from the last day and the next fortnight. */
    fun toSeen(): Map<String, Seen> = matches.values
        .filter { now - it.kickOff <= DAY && it.kickOff - now <= KEEP_AHEAD_MS }
        .associate { it.id to Seen(it, fullTimeAt[it.id] ?: 0L) }

    companion object {
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val DAY = 24 * HOUR
        /** Enhanced Glance's estimate of when a match first seen finished went to full time. */
        const val ASSUMED_LENGTH_MS = 115 * MINUTE
        /** How far back a previous fixture still counts as possibly live or just finished. */
        const val PREVIOUS_FIXTURE_MS = 3 * HOUR
        /** The live window opens this long before kick-off (as [GlanceFootball.isMatchTime]). */
        const val LIVE_LEAD_MS = 5 * MINUTE
        /** The strip shows a fixture from a week before kick-off (Enhanced Feed's own lead; Glance uses 24 h). */
        const val UPCOMING_SHOWN_MS = 7 * DAY
        private const val KEEP_AHEAD_MS = 14 * DAY

        // ---- On disk ----

        fun encode(seen: Map<String, Seen>): String = JSONObject().apply {
            seen.values.forEach { s -> put(s.match.id, encode(s)) }
        }.toString()

        fun decode(json: String?): Map<String, Seen> {
            if (json.isNullOrBlank()) return emptyMap()
            return runCatching {
                val o = JSONObject(json)
                o.keys().asSequence().mapNotNull { id -> o.optJSONObject(id)?.let { decodeOne(it) } }.associateBy { it.match.id }
            }.getOrDefault(emptyMap())
        }

        private fun encode(s: Seen): JSONObject {
            val m = s.match
            return JSONObject()
                .put("id", m.id)
                .put("kickOff", m.kickOff)
                .put("league", m.leagueSlug ?: JSONObject.NULL)
                .put("competition", m.competition ?: JSONObject.NULL)
                .put("home", side(m.home))
                .put("away", side(m.away))
                .put("state", m.state.name)
                .put("clock", m.clock ?: JSONObject.NULL)
                .put("clockSeconds", m.clockSeconds ?: JSONObject.NULL)
                .put("period", m.period)
                .put("statusName", m.statusName ?: JSONObject.NULL)
                .put("fullTimeAt", s.fullTimeAt)
        }

        private fun side(s: GlanceFootball.Side) = JSONObject()
            .put("id", s.teamId)
            .put("name", s.name)
            .put("score", s.score ?: JSONObject.NULL)

        private fun decodeOne(o: JSONObject): Seen? {
            val id = o.optString("id").ifBlank { return null }
            val home = o.optJSONObject("home")?.let { readSide(it) } ?: return null
            val away = o.optJSONObject("away")?.let { readSide(it) } ?: return null
            val state = runCatching { GlanceFootball.State.valueOf(o.optString("state")) }.getOrNull() ?: return null
            val match = GlanceFootball.Match(
                id = id,
                kickOff = o.optLong("kickOff").takeIf { it > 0 } ?: return null,
                leagueSlug = o.str("league"),
                competition = o.str("competition"),
                home = home,
                away = away,
                state = state,
                clock = o.str("clock"),
                clockSeconds = if (o.has("clockSeconds") && !o.isNull("clockSeconds")) o.optDouble("clockSeconds").takeIf { !it.isNaN() } else null,
                period = o.optInt("period", 0),
                statusName = o.str("statusName"),
            )
            return Seen(match, o.optLong("fullTimeAt", 0L))
        }

        private fun readSide(o: JSONObject) = GlanceFootball.Side(
            teamId = o.optString("id"),
            name = o.optString("name"),
            score = o.str("score"),
        )

        private fun JSONObject.str(name: String): String? =
            if (has(name) && !isNull(name)) optString(name).takeIf { it.isNotEmpty() } else null
    }
}
