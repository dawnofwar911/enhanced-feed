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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How well the feed knows you ([LearningMaturity]). */
class LearningMaturityTest {
    private val now = 1_767_225_600_000L
    private val day = InterestModel.DAY_MS

    private fun withTopics(n: Int, amount: Double = 1.0): InterestModel {
        var m = InterestModel()
        // 1.0 to the long layer is 0.3 long-term: strong.
        repeat(n) { m = m.nudge(mapOf(InterestKeys.topic("Topic $it") to amount), mapOf(InterestKeys.topic("Topic $it") to "Topic $it"), now) }
        return m
    }

    @Test fun aNewInstallIsColdAndGrowsWithInterestsAndDays() {
        val cold = LearningMaturity.of(InterestModel(), readingDays = 0, learningSince = now, now = now)
        assertEquals(0.0, cold.score, 1e-9)
        assertEquals(LearningMaturity.Stage.COLD, cold.stage)
        // The curve only goes up with more strong interests and more days.
        var last = -1.0
        for (n in 0..12) {
            val r = LearningMaturity.of(withTopics(n), readingDays = 0, learningSince = now - n * 2 * day, now = now)
            assertTrue("n=$n ${r.score}", r.score >= last)
            last = r.score
        }
        val full = LearningMaturity.of(withTopics(10), readingDays = 14, learningSince = now - 30 * day, now = now)
        assertEquals(1.0, full.score, 1e-9)
        assertEquals(LearningMaturity.Stage.MATURE, full.stage)
        assertEquals(1.0, full.progress, 1e-9)
    }

    @Test fun weakOneOffReadsDoNotCount() {
        // One open is far below the strong line.
        val m = withTopics(8, amount = 0.06)
        assertEquals(0, LearningMaturity.strongInterests(m, now))
    }

    @Test fun aNameCountsOnceFollowedCountsAndMutedAndTopStoriesNever() {
        var m = InterestModel()
        val ada = StoryKeys("Science", "s", "Outlet", listOf(StoryKeys.Entity(setOf("ada", "lovelace"), "Ada Lovelace")))
        repeat(5) { m = m.apply(Signal.SAVE, ada, now) }
        m = m.pin(InterestKeys.topic("Climate"), true, now, "Climate")
        m = m.nudge(mapOf(InterestKeys.topic("Top stories") to 2.0), emptyMap(), now)
        m = m.nudge(mapOf(InterestKeys.topic("Crime") to 2.0), emptyMap(), now).mute(InterestKeys.topic("Crime"), true, now)
        // Science (topic), Ada Lovelace (one name, two tokens), Outlet, Climate (followed).
        assertEquals(4, LearningMaturity.strongInterests(m, now))
    }

    @Test fun anInstallFromBeforeColdStartHasFullHistory() {
        assertEquals(LearningMaturity.HISTORY_FULL_DAYS, LearningMaturity.historyDays(0L, 0, now))
        assertEquals(3, LearningMaturity.historyDays(now - 3 * day, 1, now))
        assertEquals(5, LearningMaturity.historyDays(now - 3 * day, 5, now))
        // An established install with a handful of strong interests is mature.
        val r = LearningMaturity.of(withTopics(6), readingDays = 2, learningSince = 0L, now = now)
        assertEquals(LearningMaturity.Stage.MATURE, r.stage)
        // Reset all learning starts the history again.
        assertEquals(LearningMaturity.Stage.COLD, LearningMaturity.of(InterestModel(), 0, now, now).stage)
    }
}
