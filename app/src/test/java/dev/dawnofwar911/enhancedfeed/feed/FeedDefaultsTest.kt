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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The neutral starter set, and that an update doesn't switch new built-ins on for an existing feed. */
class FeedDefaultsTest {
    @Test
    fun starterSetHasNoDuplicatesAndAddedIdsAreInIt() {
        val ids = FeedDefaults.sources().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.containsAll(FeedDefaults.ADDED_DEC_2026))
    }

    @Test
    fun addedBuiltInsArriveOffOnAnExistingInstall() {
        FeedDefaults.sources().filter { it.id in FeedDefaults.ADDED_DEC_2026 }.forEach {
            assertTrue(it.enabled)
            assertFalse(FeedDefaults.forExistingInstall(it).enabled)
        }
        val other = FeedDefaults.sources().first { it.id !in FeedDefaults.ADDED_DEC_2026 }
        assertEquals(other, FeedDefaults.forExistingInstall(other))
    }
}
