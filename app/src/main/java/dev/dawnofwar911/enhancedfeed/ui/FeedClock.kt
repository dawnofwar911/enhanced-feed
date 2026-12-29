/*
 * Copyright (c) 2026 dawnofwar911 (Enhanced Feed)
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

import java.time.Duration
import java.time.LocalDateTime

/**
 * The header's wall clock (date and greeting). The panel stays composed across opens in the
 * overlay, and the activity across config changes, so a clock read once went stale across midnight.
 */
object FeedClock {
    /** Slack after the hour, so the tick lands on the new hour rather than just before it. */
    private const val SLACK_MS = 1_000L

    /** How long from [now] until just after the next full hour (midnight for the date, 5/12/18 for the greeting). */
    fun millisUntilNextHour(now: LocalDateTime): Long {
        val next = now.withMinute(0).withSecond(0).withNano(0).plusHours(1)
        return Duration.between(now, next).toMillis().coerceAtLeast(0L) + SLACK_MS
    }
}
