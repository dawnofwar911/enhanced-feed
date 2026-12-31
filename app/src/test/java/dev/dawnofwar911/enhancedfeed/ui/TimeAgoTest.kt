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

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeAgoTest {
    private val now = 1_767_225_600_000L
    private val minute = 60_000L

    @Test fun unitsAndCounts() {
        assertEquals(TimeAgo.Ago(TimeAgo.Unit.NOW, 0), TimeAgo.of(now - 30_000L, now))
        assertEquals(TimeAgo.Ago(TimeAgo.Unit.NOW, 0), TimeAgo.of(now + 5 * minute, now))
        assertEquals(TimeAgo.Ago(TimeAgo.Unit.MINUTES, 5), TimeAgo.of(now - 5 * minute, now))
        assertEquals(TimeAgo.Ago(TimeAgo.Unit.HOURS, 3), TimeAgo.of(now - 200 * minute, now))
        assertEquals(TimeAgo.Ago(TimeAgo.Unit.DAYS, 2), TimeAgo.of(now - 49 * 60 * minute, now))
    }
}
