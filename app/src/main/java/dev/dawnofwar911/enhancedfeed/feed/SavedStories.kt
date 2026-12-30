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

import org.json.JSONArray
import org.json.JSONObject

/**
 * A story kept with "Save story" (the card's menu, or the story tab's menu): enough to list it and
 * open it again with no network (title, source, picture URL, link) and when it was saved. Kept in
 * FeedStore's "fold_feed" file under "saved_stories", newest first.
 */
data class SavedStory(
    val id: String,
    val title: String,
    val source: String,
    val imageUrl: String?,
    val link: String,
    val savedAt: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("source", source)
        .put("imageUrl", imageUrl ?: JSONObject.NULL)
        .put("link", link)
        .put("savedAt", savedAt)

    companion object {
        fun fromJson(o: JSONObject): SavedStory? {
            val link = o.optString("link").trim().ifEmpty { return null }
            val title = o.optString("title").trim().ifEmpty { return null }
            return SavedStory(
                id = o.optString("id").trim().ifEmpty { link },
                title = title,
                source = o.optString("source").trim(),
                imageUrl = o.optString("imageUrl").trim().takeIf { it.isNotEmpty() && it != "null" },
                link = link,
                savedAt = o.optLong("savedAt"),
            )
        }

        /** The saved copy of a feed story. */
        fun of(item: FeedItem, now: Long): SavedStory = SavedStory(
            id = item.id,
            title = item.title.trim(),
            source = item.publisher.trim(),
            imageUrl = item.imageUrl,
            link = item.link,
            savedAt = now,
        )
    }
}

/**
 * The saved-stories list as pure functions (SavedStoriesTest): newest first, one entry per story
 * (same id or same link), at most [MAX] (the oldest drop off).
 */
object SavedStories {
    const val MAX = 500

    private fun same(a: SavedStory, id: String, link: String) = a.id == id || a.link == link

    /** Whether [id] or [link] is saved. */
    fun contains(list: List<SavedStory>, id: String, link: String): Boolean = list.any { same(it, id, link) }

    /** [story] at the top; an earlier save of the same story is replaced. */
    fun add(list: List<SavedStory>, story: SavedStory): List<SavedStory> =
        (listOf(story) + list.filterNot { same(it, story.id, story.link) }).take(MAX)

    /** Puts [story] back where its [SavedStory.savedAt] places it (Undo of a removal). */
    fun restore(list: List<SavedStory>, story: SavedStory): List<SavedStory> =
        (list.filterNot { same(it, story.id, story.link) } + story).sortedByDescending { it.savedAt }.take(MAX)

    /** Without the story saved as [id] (or under [link]). */
    fun remove(list: List<SavedStory>, id: String, link: String = id): List<SavedStory> = list.filterNot { same(it, id, link) }

    fun encode(list: List<SavedStory>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    /** The stored list; bad entries are skipped, duplicates collapse to the newest. */
    fun decode(text: String?): List<SavedStory> {
        if (text.isNullOrBlank()) return emptyList()
        val parsed = runCatching {
            val a = JSONArray(text)
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(SavedStory::fromJson) }
        }.getOrDefault(emptyList())
        val out = ArrayList<SavedStory>()
        parsed.sortedByDescending { it.savedAt }.forEach { s -> if (out.none { same(it, s.id, s.link) }) out += s }
        return out.take(MAX)
    }
}
