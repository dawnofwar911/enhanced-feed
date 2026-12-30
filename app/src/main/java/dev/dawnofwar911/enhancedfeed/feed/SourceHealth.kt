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

import org.json.JSONObject

/**
 * Which sources keep failing to fetch (pure, HealthRulesTest), for the settings health check.
 * Each refresh updates a count of failures in a row per source id; a refresh where every source
 * failed says nothing about any one of them (offline), so it changes nothing. A source is failing
 * after [FAILING_AFTER] refreshes in a row.
 */
object SourceHealth {
    const val FAILING_AFTER = 2

    fun update(previous: Map<String, Int>, tried: Collection<String>, failed: Collection<String>): Map<String, Int> {
        if (tried.isEmpty()) return previous
        val failedSet = failed.toSet()
        if (tried.all { it in failedSet }) return previous.filterKeys { it in tried }
        return tried.filter { it in failedSet }.associateWith { (previous[it] ?: 0) + 1 }
    }

    /** The [enabled] source ids that have failed [FAILING_AFTER] times in a row or more. */
    fun failing(counts: Map<String, Int>, enabled: Collection<String>): List<String> =
        enabled.filter { (counts[it] ?: 0) >= FAILING_AFTER }

    fun encode(counts: Map<String, Int>): String = JSONObject().apply { counts.forEach { (k, v) -> put(k, v) } }.toString()

    fun decode(text: String?): Map<String, Int> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        o.keys().asSequence().associateWith { o.optInt(it) }.filterValues { it > 0 }
    }.getOrDefault(emptyMap())
}
