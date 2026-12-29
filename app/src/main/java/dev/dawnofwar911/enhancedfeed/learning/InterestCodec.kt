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

package dev.dawnofwar911.enhancedfeed.learning

import kotlin.math.abs
import kotlin.math.ln

/**
 * The model as text, stored under "learning_v2" in FeedStore's "fold_feed" file. One line each:
 * ```
 * v2
 * fresh <freshStartAt>
 * i <key> TAB <short> TAB <long> TAB <at> TAB <flags: p pinned, m muted> TAB <touches> TAB <label>
 * s <storyId> TAB <times seen>
 * ```
 * Unreadable lines are skipped, so a damaged file loses a line, not the learning.
 */
object InterestCodec {
    private const val HEADER = "v2"
    private val CONTROL = Regex("[\\t\\r\\n]+")

    private fun clean(s: String) = CONTROL.replace(s, " ")

    fun encode(model: InterestModel): String = buildString {
        append(HEADER).append('\n')
        append("fresh ").append(model.freshStartAt).append('\n')
        for ((key, i) in model.interests) {
            val flags = (if (i.pinned) "p" else "") + (if (i.muted) "m" else "")
            append("i ").append(clean(key)).append('\t')
                .append(i.short).append('\t')
                .append(i.long).append('\t')
                .append(i.at).append('\t')
                .append(flags.ifEmpty { "-" }).append('\t')
                .append(i.touches).append('\t')
                .append(clean(i.label)).append('\n')
        }
        for ((id, count) in model.seen) append("s ").append(clean(id)).append('\t').append(count).append('\n')
    }

    /** The model, or null when [text] isn't a v2 model at all. */
    fun decode(text: String): InterestModel? {
        val lines = text.split('\n')
        if (lines.firstOrNull()?.trim() != HEADER) return null
        val interests = LinkedHashMap<String, Interest>()
        val seen = LinkedHashMap<String, Int>()
        var fresh = 0L
        for (line in lines.drop(1)) {
            when {
                line.startsWith("fresh ") -> fresh = line.removePrefix("fresh ").trim().toLongOrNull() ?: 0L
                line.startsWith("i ") -> {
                    val f = line.removePrefix("i ").split('\t')
                    if (f.size < 6) continue
                    val short = f[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                    val long = f[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                    val at = f[3].toLongOrNull() ?: continue
                    interests[f[0]] = Interest(
                        short = short.coerceIn(-InterestModel.SHORT_MAX_LOG, InterestModel.SHORT_MAX_LOG),
                        long = long.coerceIn(-InterestModel.MAX_LOG, InterestModel.MAX_LOG),
                        at = at,
                        label = f.getOrNull(6).orEmpty(),
                        pinned = 'p' in f[4],
                        muted = 'm' in f[4],
                        touches = f[5].toIntOrNull() ?: 0,
                    )
                }
                line.startsWith("s ") -> {
                    val f = line.removePrefix("s ").split('\t')
                    val count = f.getOrNull(1)?.toIntOrNull() ?: continue
                    seen[f[0]] = count
                }
            }
        }
        return InterestModel(interests, seen, fresh)
    }
}

/**
 * v1 (Origami's and Enhanced Feed's FeedLearning before v2): one multiplicative weight per key,
 * 0.25–4.0, 0 = muted, no decay. v2 keeps every v1 weight as the long layer (ln weight), so nothing
 * learned is lost and it now fades unless reinforced; a 0 stays a mute.
 */
object InterestMigration {

    /** The v2 interest for one v1 weight, or null for a neutral (1.0) or invalid one. */
    fun fromWeight(weight: Double, now: Long): Interest? = when {
        weight.isNaN() || weight.isInfinite() || weight < 0.0 -> null
        weight == 0.0 -> Interest(at = now, muted = true)
        abs(weight - 1.0) < 1e-12 -> null
        else -> Interest(long = ln(weight).coerceIn(-InterestModel.MAX_LOG, InterestModel.MAX_LOG), at = now)
    }

    /** A whole v1 weights map (FeedStore's "weights") as a v2 model. */
    fun fromV1(weights: Map<String, Double>, now: Long): InterestModel {
        val map = LinkedHashMap<String, Interest>()
        for ((key, w) in weights) fromWeight(w, now)?.let { map[key] = it }
        return InterestModel(map).pruned(now)
    }

    /** What [merge] did. */
    class Merge(val model: InterestModel, val applied: Int, val kept: Int)

    /**
     * Origami's v1 weights (the import_settings handover) into a v2 model. Enhanced Feed's own
     * interests win, as v1's planWeights: a key Enhanced Feed has learned (any score, a pin or a mute)
     * keeps its value unless [overwrite]; a key it hasn't takes Origami's weight as its long layer.
     * The same import twice changes nothing the second time.
     */
    fun merge(model: InterestModel, incoming: Map<String, Double>, overwrite: Boolean, now: Long): Merge {
        val map = LinkedHashMap(model.interests)
        var applied = 0
        var kept = 0
        for ((key, w) in incoming) {
            if (w.isNaN() || w.isInfinite() || w < 0.0) continue
            val target = fromWeight(w, now)
            val have = map[key]
            val same = when {
                target == null -> have == null || have.isNeutral()
                have == null -> false
                else -> have.muted == target.muted && have.short == 0.0 && abs(have.long - target.long) < 1e-9 && !have.pinned
            }
            if (same) continue
            val learned = have != null && !have.isNeutral()
            if (learned && !overwrite) {
                kept++
                continue
            }
            if (target == null) map.remove(key) else map[key] = target.copy(label = have?.label.orEmpty())
            applied++
        }
        return Merge(if (applied > 0) model.copy(interests = map).pruned(now) else model, applied, kept)
    }

    private fun Interest.isNeutral() = !pinned && !muted && short == 0.0 && long == 0.0
}
