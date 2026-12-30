/*
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MuteWordsTest {
    private val now = 1_000_000_000L

    @Test
    fun matchesWholeWordsAnyCase() {
        val m = MuteWords.matcher(listOf(MutedWord("F1"), MutedWord("house of the dragon")), now)
        assertTrue(m("F1 qualifying: who's on pole"))
        assertTrue(m("Thoughts on the f1 season"))
        assertTrue(m("(F1) news"))
        assertFalse(m("PF1000 review"))
        assertFalse(m("F12 Berlinetta"))
        assertTrue(m("House of the  Dragon finale recap"))
        assertTrue(m("HOUSE OF THE DRAGON"))
        assertFalse(m("House of the Dragonfly"))
    }

    @Test
    fun specialCharactersAreLiteral() {
        val m = MuteWords.matcher(listOf(MutedWord("c++"), MutedWord("a.b")), now)
        assertTrue(m("Learning C++ in 2027"))
        assertFalse(m("axb"))
        assertTrue(m("about a.b"))
    }

    @Test
    fun expiredWordsStopMatching() {
        val words = listOf(MutedWord("spoiler", until = now + 10), MutedWord("old", until = now - 1))
        assertTrue(MuteWords.matcher(words, now)("big spoiler inside"))
        assertFalse(MuteWords.matcher(words, now)("old news"))
        assertFalse(MuteWords.matcher(words, now + 11)("big spoiler inside"))
        assertFalse(MuteWords.matcher(emptyList(), now)("anything"))
        assertEquals(listOf("spoiler"), MuteWords.active(words, now).map { it.phrase })
    }

    @Test
    fun titleOrSummary() {
        val m = MuteWords.matcher(listOf(MutedWord("finale")), now)
        assertTrue(MuteWords.mutes(m, "Episode 8", "The finale explained"))
        assertFalse(MuteWords.mutes(m, "Episode 8", null))
    }

    @Test
    fun addReplacesTheSamePhraseAndNormalizes() {
        var words = MuteWords.add(emptyList(), "  Spoiler   Alert ", MuteWords.Duration.DAY.until(now), now)
        assertEquals("Spoiler Alert", words.single().phrase)
        assertEquals(now + 24 * 60 * 60_000L, words.single().until)
        words = MuteWords.add(words, "spoiler alert", null, now + 5)
        assertEquals(1, words.size)
        assertNull(words.single().until)
        assertEquals(words, MuteWords.add(words, "   ", null, now))
        assertEquals(emptyList<MutedWord>(), MuteWords.remove(words, "SPOILER ALERT"))
    }

    @Test
    fun suggestsTheNamesInATitle() {
        assertEquals(
            listOf("House of the Dragon", "Season 3", "finale"),
            MuteWords.suggestions("House of the Dragon: Season 3 finale explained").take(3),
        )
        val f1 = MuteWords.suggestions("Max Verstappen wins in Abu Dhabi as McLaren take title")
        assertEquals(listOf("Max Verstappen", "Abu Dhabi", "McLaren"), f1.take(3))
        assertTrue(MuteWords.suggestions("The best phones of the year").none { it == "The" })
        assertEquals(emptyList<String>(), MuteWords.suggestions(""))
    }

    @Test
    fun encodesAndPrunes() {
        val words = listOf(MutedWord("a", null, 1), MutedWord("b", now + 5, 2), MutedWord("c", now - 2 * 24 * 60 * 60_000L, 3))
        assertEquals(words, MuteWords.decode(MuteWords.encode(words)))
        assertEquals(listOf("a", "b"), MuteWords.pruned(words, now).map { it.phrase })
        assertEquals(emptyList<MutedWord>(), MuteWords.decode("not json"))
    }
}
