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

class NewBuiltInsTest {
    private val uk = FeedDefaults.sources(Edition.UK)
    private val newIds = uk.filter { it.topic == FeedDefaults.FILM_TV || it.topic == FeedDefaults.GAMING }.mapTo(HashSet()) { it.id }

    @Test
    fun newOnesComeFirstInTheirOwnOrder() {
        val builtIn = uk.filter { it.kind == FeedSource.Kind.RSS }
        val ordered = NewBuiltIns.order(builtIn, newIds)
        assertEquals(builtIn.size, ordered.size)
        assertEquals("Collider", ordered.first().title)
        val firstOld = ordered.indexOfFirst { it.id !in newIds }
        assertTrue(ordered.drop(firstOld).none { it.id in newIds })
        assertEquals(builtIn.filterNot { it.id in newIds }, ordered.drop(firstOld))
        assertEquals(builtIn, NewBuiltIns.order(builtIn, emptySet()))
    }

    @Test
    fun countsAndTopicChips() {
        assertEquals(0, NewBuiltIns.count(uk, newIds, FeedSource.Kind.GOOGLE_NEWS))
        assertEquals(14, NewBuiltIns.count(uk, newIds, FeedSource.Kind.RSS))
        val topicIds = setOf("gnews:film & tv", "gnews:gaming")
        assertTrue(NewBuiltIns.isNewTopic(" Film & TV ", topicIds))
        assertTrue(NewBuiltIns.isNewTopic("gaming", topicIds))
        assertFalse(NewBuiltIns.isNewTopic("Science", topicIds))
        assertEquals(emptySet<String>(), NewBuiltIns.idsOf(uk, newIds, FeedSource.Kind.GOOGLE_NEWS))
        assertEquals(0, NewBuiltIns.count(uk, emptySet(), FeedSource.Kind.RSS))
    }
}
