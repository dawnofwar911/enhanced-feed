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

package dev.dawnofwar911.enhancedfeed.ui

/**
 * A story's age on its card ("now", "5m", "3h", "2d" in English), split into a unit and a count so
 * the feed words it in the app's language (feed_time_* strings). Pure Kotlin, unit tested.
 */
object TimeAgo {
    enum class Unit { NOW, MINUTES, HOURS, DAYS }

    data class Ago(val unit: Unit, val count: Long)

    fun of(at: Long, now: Long): Ago {
        val minutes = ((now - at) / 60_000L).coerceAtLeast(0)
        return when {
            minutes < 1 -> Ago(Unit.NOW, 0)
            minutes < 60 -> Ago(Unit.MINUTES, minutes)
            minutes < 24 * 60 -> Ago(Unit.HOURS, minutes / 60)
            else -> Ago(Unit.DAYS, minutes / (24 * 60))
        }
    }
}
