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

/** The kinds of pill in the top strip, in the order Settings > Top strip lists them by default. */
enum class StripKind(val key: String) {
    FOOTBALL("football"),
    F1("f1"),
    WEATHER("weather"),
    ;

    companion object {
        fun of(item: StripItem): StripKind = when (item) {
            is StripItem.Football -> FOOTBALL
            is StripItem.F1 -> F1
            is StripItem.Weather -> WEATHER
        }
    }
}

/**
 * The top strip's pill order (Settings > Top strip > Order, pref "strip_order"). Pure Kotlin, unit
 * tested on the JVM.
 *
 * Unset (null) keeps the strip's original order: sport live first, then whatever starts soonest,
 * football and F1 interleaved, weather last. Once the user orders the kinds, a live match or race
 * still comes first, then the kinds in their order, soonest first within a kind.
 */
object StripOrder {
    val DEFAULT: List<StripKind> = StripKind.entries.toList()

    /** The saved order, every kind once (unknown keys dropped, missing kinds appended); null when unset. */
    fun decode(text: String?): List<StripKind>? {
        if (text.isNullOrBlank()) return null
        val known = text.split(',').mapNotNull { key -> StripKind.entries.firstOrNull { it.key == key.trim() } }.distinct()
        if (known.isEmpty()) return null
        return known + DEFAULT.filterNot { it in known }
    }

    fun encode(order: List<StripKind>): String = order.distinct().joinToString(",") { it.key }

    /** [order] (or the default) with [kind] moved [by] places, clamped to the ends. */
    fun move(order: List<StripKind>?, kind: StripKind, by: Int): List<StripKind> {
        val list = (order ?: DEFAULT).toMutableList()
        val from = list.indexOf(kind)
        if (from < 0) return list
        val to = (from + by).coerceIn(0, list.lastIndex)
        list.removeAt(from)
        list.add(to, kind)
        return list
    }

    /**
     * Sorts the strip: [live] items first; then, with an [order], by kind in that order, else sport
     * before weather; then by [distance] (how far from now it starts, smaller first).
     */
    fun <T> sort(
        items: List<T>,
        order: List<StripKind>?,
        kindOf: (T) -> StripKind,
        live: (T) -> Boolean,
        distance: (T) -> Long,
    ): List<T> {
        val rank: (T) -> Int = if (order == null) {
            { if (kindOf(it) == StripKind.WEATHER) 1 else 0 }
        } else {
            { order.indexOf(kindOf(it)).let { i -> if (i < 0) order.size else i } }
        }
        return items.sortedWith(
            compareByDescending<T> { live(it) && kindOf(it) != StripKind.WEATHER }
                .thenBy(rank)
                .thenBy(distance),
        )
    }
}
