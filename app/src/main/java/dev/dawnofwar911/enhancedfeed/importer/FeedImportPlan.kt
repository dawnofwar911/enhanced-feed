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

package dev.dawnofwar911.enhancedfeed.importer

import dev.dawnofwar911.enhancedfeed.learning.InterestMigration
import dev.dawnofwar911.enhancedfeed.learning.InterestModel

/**
 * import_settings (docs/LAUNCHER_INTEGRATION.md, section 6): what an import of Origami's built-in
 * feed state changes. Pure logic (no Android types), unit tested; [FeedImporter] applies it.
 *
 * Enhanced Feed's own state wins: an imported value is written only where Enhanced Feed still has
 * the key unset or at its default, unless the call says overwrite. The learning weights merge per
 * key into feed learning v2 ([planInterests]: a topic, source or publisher Enhanced Feed has not
 * learned yet takes Origami's weight as its long-term interest, a 0 becomes a mute); the
 * hidden and liked stories are unions. The same import twice changes nothing the second time.
 */
object FeedImportPlan {

    enum class Outcome { APPLIED, UNCHANGED, KEPT, UNKNOWN, INVALID }

    /** FeedStore.weight's answer for a key it has not learned. */
    const val DEFAULT_WEIGHT = 1.0

    /** The outcome per name, in the order seen. */
    class Report {
        val outcomes = LinkedHashMap<String, Outcome>()

        /** Counts for the merged collections, e.g. "weights.applied" to 12. */
        val counts = LinkedHashMap<String, Int>()

        fun names(outcome: Outcome): List<String> = outcomes.filterValues { it == outcome }.keys.toList()

        fun record(name: String, outcome: Outcome) {
            outcomes[name] = outcome
        }
    }

    /**
     * One plain value: [stored] is Enhanced Feed's (null when the key is unset), [default] what it
     * uses then. Returns the value to write, or null to leave it.
     */
    fun <T : Any> planValue(name: String, stored: T?, default: T, incoming: T, overwrite: Boolean, report: Report): T? {
        val effective = stored ?: default
        val outcome = when {
            effective == incoming -> Outcome.UNCHANGED
            overwrite || stored == null || stored == default -> Outcome.APPLIED
            else -> Outcome.KEPT
        }
        report.record(name, outcome)
        return incoming.takeIf { outcome == Outcome.APPLIED }
    }

    /**
     * The learning weights (key "t:topic" / "s:source" / "p:publisher" to weight, 0 = muted):
     * Origami's weight for every key Enhanced Feed has not learned (absent or still 1.0); Enhanced
     * Feed's own weight kept for every key it has moved, a mute included, unless [overwrite]. Returns the merged map, or null when nothing changes.
     */
    fun planWeights(
        current: Map<String, Double>,
        incoming: Map<String, Double>,
        overwrite: Boolean,
        report: Report,
        name: String = "weights",
    ): Map<String, Double>? {
        val merged = LinkedHashMap(current)
        var applied = 0
        var kept = 0
        for ((key, value) in incoming) {
            if (value.isNaN() || value.isInfinite() || value < 0.0) continue
            val have = current[key]
            when {
                have == value -> Unit
                // 1.0 is the weight of a key never nudged, so it counts as unset
                have == null || have == DEFAULT_WEIGHT || overwrite -> {
                    merged[key] = value
                    applied++
                }
                else -> kept++
            }
        }
        report.counts["$name.applied"] = applied
        report.counts["$name.kept"] = kept
        report.record(
            name,
            when {
                applied > 0 -> Outcome.APPLIED
                kept > 0 -> Outcome.KEPT
                else -> Outcome.UNCHANGED
            },
        )
        return merged.takeIf { applied > 0 }
    }

    /**
     * Origami's v1 weights into Enhanced Feed's v2 interest model ([InterestMigration.merge]), with
     * the same rules and report as [planWeights]: a key Enhanced Feed has learned (any score, a pin
     * or a mute) keeps its value unless [overwrite]. Returns the new model, or null when nothing changes.
     */
    fun planInterests(
        current: InterestModel,
        incoming: Map<String, Double>,
        overwrite: Boolean,
        report: Report,
        name: String = "weights",
        now: Long,
    ): InterestModel? {
        val merge = InterestMigration.merge(current, incoming, overwrite, now)
        report.counts["$name.applied"] = merge.applied
        report.counts["$name.kept"] = merge.kept
        report.record(
            name,
            when {
                merge.applied > 0 -> Outcome.APPLIED
                merge.kept > 0 -> Outcome.KEPT
                else -> Outcome.UNCHANGED
            },
        )
        return merge.model.takeIf { merge.applied > 0 }
    }

    /**
     * Story ids (hidden, liked): Enhanced Feed's, then Origami's it doesn't have, newest last,
     * capped at [max] by dropping the oldest. Returns the union, or null when nothing is new.
     */
    fun planUnion(name: String, current: List<String>, incoming: List<String>, max: Int, report: Report): List<String>? {
        val have = current.toHashSet()
        val added = incoming.filter { it.isNotBlank() && have.add(it) }
        report.counts["$name.applied"] = added.size
        report.record(name, if (added.isEmpty()) Outcome.UNCHANGED else Outcome.APPLIED)
        if (added.isEmpty()) return null
        return (current + added).takeLast(max)
    }

    /**
     * A Bundle or JSON value as the type of [default] (Boolean, Int, Long, Float, String, or a
     * Set of String), or null when it can't be without losing information.
     */
    fun coerce(value: Any?, default: Any): Any? = when (default) {
        is Boolean -> value as? Boolean
        is String -> value as? String
        is Int -> integral(value)?.takeIf { it >= Int.MIN_VALUE && it <= Int.MAX_VALUE }?.toInt()
        is Long -> integral(value)
        is Float -> (value as? Number)?.toFloat()?.takeIf { !it.isNaN() && !it.isInfinite() }
        is Set<*> -> when (value) {
            is Collection<*> -> value.takeIf { c -> c.all { it is String } }?.map { it as String }?.toSet()
            is Array<*> -> value.takeIf { a -> a.all { it is String } }?.map { it as String }?.toSet()
            else -> null
        }
        else -> null
    }

    private fun integral(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        is Short -> value.toLong()
        is Byte -> value.toLong()
        is Double -> value.takeIf { it == Math.floor(it) && !it.isInfinite() }?.toLong()
        is Float -> value.takeIf { it == Math.floor(it.toDouble()).toFloat() && !it.isInfinite() }?.toLong()
        else -> null
    }

    /**
     * Settings by name ([schema]: name to default), against [stored] (name to value; absent =
     * unset). Returns name to value for every setting to write.
     */
    fun planSettings(
        incoming: Map<String, Any?>,
        schema: Map<String, Any>,
        stored: Map<String, Any?>,
        overwrite: Boolean,
        report: Report,
        prefix: String = "",
    ): Map<String, Any> {
        val writes = LinkedHashMap<String, Any>()
        for ((name, raw) in incoming) {
            val default = schema[name]
            if (default == null) {
                report.record(prefix + name, Outcome.UNKNOWN)
                continue
            }
            val value = coerce(raw, default)
            if (value == null) {
                report.record(prefix + name, Outcome.INVALID)
                continue
            }
            val have = stored[name]?.let { coerce(it, default) }
            planValue(prefix + name, have, default, value, overwrite, report)?.let { writes[name] = it }
        }
        return writes
    }
}
