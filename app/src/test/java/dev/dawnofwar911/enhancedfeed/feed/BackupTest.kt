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

import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val meta = Backup.Meta("1.0.0-abc1234", 150, 1_767_119_400_000L)
    private val topic = FeedSource.googleNews("Formula 1")
    private val pub = FeedSource.rss("https://example.com/feed.xml", "Example", "Technology", "https://example.com")
    private val team = GlanceFootballTeams.Team(espnId = "367", name = "Club", shortName = "C", league = "eng.1")
    private val story = SavedStory("s1", "A story", "Example", "https://example.com/p.jpg", "https://example.com/a", 2_000L)

    private fun content(linksOnly: Boolean = false) = Backup.Content(
        settings = mapOf(
            Backup.FILE_FEED to mapOf("text_size" to "large", "haptics" to false, "background_opacity" to 55, "time_format" to "24"),
            Backup.FILE_PREFS to mapOf("pref_glassBlurEnabled" to true),
            Backup.FILE_UPDATES to mapOf("update_channel" to "nightly"),
        ),
        sources = listOf(topic, pub),
        footballTeams = listOf(team),
        saved = listOf(story),
        savedLinksOnly = linksOnly,
    )

    @Test
    fun roundTripsEverything() {
        val parsed = Backup.decode(Backup.encode(content(), meta)) as Backup.Parsed.Ok
        assertEquals(content().settings, parsed.content.settings)
        assertEquals(listOf(topic, pub), parsed.content.sources)
        assertEquals(listOf(team.espnId), parsed.content.footballTeams!!.map { it.espnId })
        assertEquals("C", parsed.content.footballTeams!!.single().shortName)
        assertEquals(listOf(story), parsed.content.saved)
        assertFalse(parsed.content.savedLinksOnly)
        assertEquals(meta, parsed.meta)
        assertEquals(Backup.VERSION, parsed.version)
        assertEquals(0, parsed.skippedSettings)
        val p = Backup.preview(parsed)
        assertEquals(6, p.settings)
        assertEquals(1, p.topics)
        assertEquals(1, p.publications)
        assertEquals(1, p.teams)
        assertEquals(1, p.saved)
    }

    @Test
    fun linksOnlyKeepsJustTheLink() {
        val text = Backup.encode(content(linksOnly = true), meta)
        assertFalse(text.contains("A story"))
        assertFalse(text.contains("p.jpg"))
        val parsed = Backup.decode(text) as Backup.Parsed.Ok
        assertTrue(parsed.content.savedLinksOnly)
        val s = parsed.content.saved.single()
        assertEquals("https://example.com/a", s.link)
        assertEquals("https://example.com/a", s.title)
        assertEquals(2_000L, s.savedAt)
    }

    @Test
    fun onlyWhitelistedSettingsOfTheRightTypeAreRead() {
        val o = JSONObject(Backup.encode(content(), meta))
        val feed = o.getJSONObject("settings").getJSONObject(Backup.FILE_FEED)
        feed.put("learning_v2", "{}") // not carried
        feed.put("haptics", "yes") // wrong type
        o.getJSONObject("settings").put("secrets", JSONObject().put("api_key", "x"))
        val parsed = Backup.decode(o.toString()) as Backup.Parsed.Ok
        assertFalse(parsed.content.settings[Backup.FILE_FEED]!!.containsKey("learning_v2"))
        assertFalse(parsed.content.settings[Backup.FILE_FEED]!!.containsKey("haptics"))
        assertFalse(parsed.content.settings.containsKey("secrets"))
        assertEquals(3, parsed.skippedSettings)
    }

    @Test
    fun noSecretOrLocationIsEverCarried() {
        for (k in Backup.SETTINGS) {
            assertFalse(k.key, DebugRedaction.isSecretKey(k.key))
            assertFalse(k.key, DebugRedaction.isLocationKey(k.key))
        }
        assertEquals(Backup.SETTINGS.size, Backup.SETTINGS.map { it.file to it.key }.toSet().size)
    }

    @Test
    fun refusesWhatItCantRead() {
        assertEquals(Backup.Parsed.Error(Backup.Reason.NOT_JSON), Backup.decode("not json"))
        assertEquals(Backup.Parsed.Error(Backup.Reason.NOT_A_BACKUP), Backup.decode("{\"format\":\"other\"}"))
        assertEquals(Backup.Parsed.Error(Backup.Reason.NOT_A_BACKUP), Backup.decode("{\"format\":\"enhanced-feed-backup\"}"))
        assertEquals(
            Backup.Parsed.Error(Backup.Reason.NEWER_VERSION),
            Backup.decode("{\"format\":\"enhanced-feed-backup\",\"version\":${Backup.VERSION + 1}}"),
        )
        // A minimal v1 file (nothing in it) reads as empty.
        val empty = Backup.decode("{\"format\":\"enhanced-feed-backup\",\"version\":1}") as Backup.Parsed.Ok
        assertTrue(empty.content.sources == null && empty.content.footballTeams == null)
        assertTrue(empty.content.saved.isEmpty() && empty.content.settings.isEmpty())
    }

    @Test
    fun mergesKeepNewBuiltInsAndAddSavedStories() {
        val builtIn = FeedSource.rss("https://example.org/rss", "Built in", "News", "https://example.org", builtIn = true)
        val merged = Backup.mergeSources(listOf(pub), listOf(builtIn, pub.copy(builtIn = true)), forExisting = { it.copy(enabled = false) })
        assertEquals(listOf(pub, builtIn.copy(enabled = false)), merged)

        val older = SavedStory("s0", "Older", "", null, "https://example.com/0", 1_000L)
        val same = story.copy(title = "A story (again)", savedAt = 3_000L)
        val result = Backup.mergeSaved(listOf(older, story), listOf(same))
        assertEquals(listOf("A story (again)", "Older"), result.map { it.title })
    }

    @Test
    fun readingSettingsAreBackedUp() {
        val keys = Backup.SETTINGS.filter { it.file == Backup.FILE_FEED }.associate { it.key to it.type }
        assertEquals(Backup.Type.STRING, keys["reading_font"])
        assertEquals(Backup.Type.STRING, keys["line_spacing"])
        assertEquals(Backup.Type.BOOL, keys["high_contrast"])
    }
}
