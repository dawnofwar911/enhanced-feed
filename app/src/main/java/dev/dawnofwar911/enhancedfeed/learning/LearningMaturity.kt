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

import kotlin.math.min

/**
 * Enhanced Feed: how well the feed knows you yet (docs/LEARNING.md, "Maturity"), from 0 (knows
 * nothing) to 1. It decides how much generic news the feed carries: the Top stories card is full
 * while the feed is cold, then shorter and lower, and hidden once it is [MATURE]; top stories in
 * the feed count for less as it grows (unless they match what you read); exploration spreads out a
 * little ([Exploration.slots]). Pure Kotlin, unit tested (LearningMaturityTest).
 *
 * score = [INTEREST_SHARE] × min(1, strong interests ÷ [STRONG_FULL])
 *       + [HISTORY_SHARE] × min(1, days of history ÷ [HISTORY_FULL_DAYS])
 *
 * - a strong interest: a topic, a name (entity tokens sharing a label, their long-term scores
 *   added) or an outlet whose long-term layer is at least [STRONG_LONG], or one you follow;
 *   "Top stories" itself and anything muted never count;
 * - days of history: days since the learning started (a new install or Reset all learning) or
 *   the days you really read something ([ReadingDays]), whichever is more; an install whose
 *   learning predates cold start (no start recorded) has learned for longer than the window.
 */
object LearningMaturity {
    /** A long-term score this strong is an interest the feed really knows. */
    const val STRONG_LONG = 0.15

    /** This many strong interests fill the interest part. */
    const val STRONG_FULL = 10

    /** This many days of history fill the history part. */
    const val HISTORY_FULL_DAYS = 21

    const val INTEREST_SHARE = 0.6
    const val HISTORY_SHARE = 0.4

    /** From here the feed knows you: the automatic Top stories card hides, generic news is at its floor. */
    const val MATURE = 0.7

    /** Below this the feed is still cold. */
    const val GROWING = 0.3

    enum class Stage { COLD, GROWING, MATURE }

    data class Reading(val score: Double, val strongInterests: Int, val historyDays: Int) {
        val stage: Stage get() = stageOf(score)

        /** How far from cold to mature, 0..1 (what the Top stories card and exploration scale with). */
        val progress: Double get() = progressOf(score)
    }

    fun stageOf(score: Double): Stage = when {
        score >= MATURE -> Stage.MATURE
        score >= GROWING -> Stage.GROWING
        else -> Stage.COLD
    }

    fun progressOf(score: Double): Double = (score / MATURE).coerceIn(0.0, 1.0)

    private const val TOP_STORIES_TOPIC = "t:top stories"

    /** How many interests the feed knows well ([STRONG_LONG] long-term, or followed). */
    fun strongInterests(model: InterestModel, now: Long): Int {
        val groups = HashMap<String, Pair<Double, Boolean>>()
        val muted = HashSet<String>()
        for ((key, i) in model.interests) {
            val kind = InterestKeys.kind(key)
            if (kind != InterestKeys.Kind.TOPIC && kind != InterestKeys.Kind.ENTITY && kind != InterestKeys.Kind.PUBLISHER) continue
            if (key == TOP_STORIES_TOPIC) continue
            // A name's tokens share its label ("Ada Lovelace"): one interest, their long layers added.
            val group = if (kind == InterestKeys.Kind.ENTITY) "e|" + i.label.ifBlank { key }.lowercase() else key
            if (i.muted) {
                muted.add(group)
                continue
            }
            val (long, pinned) = groups[group] ?: (0.0 to false)
            groups[group] = (long + i.longAt(now)) to (pinned || i.pinned)
        }
        return groups.count { (group, v) -> group !in muted && (v.second || v.first >= STRONG_LONG) }
    }

    /** Days of history: see the class comment. [learningSince] 0 is an install from before cold start. */
    fun historyDays(learningSince: Long, readingDays: Int, now: Long): Int {
        if (learningSince <= 0L) return HISTORY_FULL_DAYS
        val since = ((now - learningSince).coerceAtLeast(0L) / InterestModel.DAY_MS).toInt()
        return maxOf(since, readingDays)
    }

    fun of(model: InterestModel, readingDays: Int, learningSince: Long, now: Long): Reading {
        val strong = strongInterests(model, now)
        val history = historyDays(learningSince, readingDays, now)
        val score = INTEREST_SHARE * min(1.0, strong.toDouble() / STRONG_FULL) +
            HISTORY_SHARE * min(1.0, history.toDouble() / HISTORY_FULL_DAYS)
        return Reading(score.coerceIn(0.0, 1.0), strong, history)
    }
}
