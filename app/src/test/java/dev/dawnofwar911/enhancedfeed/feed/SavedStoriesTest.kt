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
package dev.dawnofwar911.enhancedfeed.ui.settings
package dev.dawnofwar911.enhancedfeed.feed

import dev.dawnofwar911.enhancedfeed.learning.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedStoriesTest {
    private fun story(id: String, at: Long, link: String = "https://example.com/$id", image: String? = null) =
        SavedStory(id = id, title = "Title $id", source = "Example", imageUrl = image, link = link, savedAt = at)

    @Test
    fun addPutsNewestFirstAndReplacesTheSameStory() {
        var list = emptyList<SavedStory>()
        list = SavedStories.add(list, story("a", 1))
        list = SavedStories.add(list, story("b", 2))
        assertEquals(listOf("b", "a"), list.map { it.id })
        // Same id, or the same link under another id: one entry, moved to the top.
        list = SavedStories.add(list, story("a", 3))
        assertEquals(listOf("a", "b"), list.map { it.id })
        list = SavedStories.add(list, story("c", 4, link = "https://example.com/b"))
        assertEquals(listOf("c", "a"), list.map { it.id })
    }

    @Test
    fun addKeepsAtMostMax() {
        var list = emptyList<SavedStory>()
        repeat(SavedStories.MAX + 5) { list = SavedStories.add(list, story("s$it", it.toLong())) }
        assertEquals(SavedStories.MAX, list.size)
        assertEquals("s${SavedStories.MAX + 4}", list.first().id)
        assertFalse(SavedStories.contains(list, "s0", "https://example.com/s0"))
    }

    @Test
    fun removeAndRestore() {
        val list = listOf(story("c", 3), story("b", 2), story("a", 1))
        val removed = SavedStories.remove(list, "b", "https://example.com/b")
        assertEquals(listOf("c", "a"), removed.map { it.id })
        assertEquals(listOf("c", "a"), SavedStories.remove(list, "x", "https://example.com/b").map { it.id })
        // Undo puts it back where its saved time places it.
        assertEquals(listOf("c", "b", "a"), SavedStories.restore(removed, story("b", 2)).map { it.id })
    }

    @Test
    fun containsByIdOrLink() {
        val list = listOf(story("a", 1))
        assertTrue(SavedStories.contains(list, "a", "other"))
        assertTrue(SavedStories.contains(list, "other", "https://example.com/a"))
        assertFalse(SavedStories.contains(list, "b", "https://example.com/b"))
    }

    @Test
    fun encodeDecodeRoundTripKeepsEverythingOffline() {
        val list = listOf(story("b", 20, image = "https://img.example.com/b.jpg"), story("a", 10))
        val decoded = SavedStories.decode(SavedStories.encode(list))
        assertEquals(list, decoded)
        assertNull(decoded[1].imageUrl)
    }

    @Test
    fun decodeSkipsBadEntriesAndDuplicates() {
        val text = """[{"id":"a","title":"A","link":"https://e.com/a","savedAt":5},
            {"id":"x","title":"","link":"https://e.com/x"},
            {"id":"a2","title":"A again","link":"https://e.com/a","savedAt":9},
            "nonsense"]"""
        val decoded = SavedStories.decode(text)
        assertEquals(listOf("a2"), decoded.map { it.id })
        assertEquals(emptyList<SavedStory>(), SavedStories.decode("not json"))
        assertEquals(emptyList<SavedStory>(), SavedStories.decode(null))
    }

    @Test
    fun ofFeedItem() {
        val item = FeedItem("id1", "src", "Topic", " Headline ", "https://e.com/1", " Outlet ", null, 0L, "https://img/1.jpg", false)
        val s = SavedStory.of(item, 42L)
        assertEquals(SavedStory("id1", "Headline", "Outlet", "https://img/1.jpg", "https://e.com/1", 42L), s)
    }

    @Test
    fun saveIsTheStrongestPositiveSignal() {
        val save = Signal.SAVE
        for (other in Signal.entries.filter { it != Signal.SAVE }) {
            assertTrue("save topic > $other", save.topic > other.topic)
            assertTrue("save entity > $other", save.entity > other.entity)
            assertTrue("save outlet >= $other", save.publisher >= other.publisher)
        }
        assertFalse(save.shortOnly)
    }

    @Test
    fun textSizeKeys() {
        assertEquals(TextSize.DEFAULT, TextSize.fromKey(null))
        assertEquals(TextSize.DEFAULT, TextSize.fromKey("huge"))
        assertEquals(TextSize.LARGE, TextSize.fromKey("large"))
        assertTrue(TextSize.SMALL.scale < TextSize.DEFAULT.scale && TextSize.DEFAULT.scale < TextSize.LARGE.scale)
    }
}
