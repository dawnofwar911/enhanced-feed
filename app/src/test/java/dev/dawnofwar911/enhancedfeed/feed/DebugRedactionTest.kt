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

import dev.dawnofwar911.enhancedfeed.learning.ReadingDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugRedactionTest {
    @Test
    fun secretsNeverShow() {
        for (key in listOf("octopus_api_key", "auth_token", "pref_password", "session_cookie", "apiKey", "github_token")) {
            assertEquals(key, DebugRedaction.SECRET, DebugRedaction.value(key, "sk_live_abc"))
        }
    }

    @Test
    fun locationsNeverShow() {
        for (key in listOf("weather_lat", "lon", "last_location", "home_address", "postcode", "work.place", "geo", "homeLatitude", "lastLocation")) {
            assertEquals(key, DebugRedaction.LOCATION, DebugRedaction.value(key, "51.501"))
        }
        assertEquals("near ${DebugRedaction.LOCATION} now", DebugRedaction.text("near 51.5014, -0.1419 now"))
        val url = DebugRedaction.text("GET https://api.open-meteo.com/v1/forecast?latitude=51.50&longitude=-0.14&current=x")
        assertFalse(url, url.contains("51.50") || url.contains("-0.14"))
        assertTrue(url.contains("current=x"))
    }

    @Test
    fun ordinaryKeysAndValuesShow() {
        assertFalse(DebugRedaction.isLocationKey("pref_glassLiveWallpaperCapture"))
        assertFalse(DebugRedaction.isLocationKey("last_launcher"))
        assertFalse(DebugRedaction.isLocationKey("strip_football"))
        assertFalse(DebugRedaction.isSecretKey("text_size"))
        assertEquals("true", DebugRedaction.value("strip_f1", true))
        assertEquals("42", DebugRedaction.value("background_opacity", 42))
        assertEquals("nightly", DebugRedaction.value("update_channel", "nightly"))
    }

    @Test
    fun emailsAndLongValuesAreLeftOut() {
        assertEquals("by ${DebugRedaction.EMAIL_MASK}", DebugRedaction.value("note", "by someone@example.com"))
        val long = "x".repeat(DebugRedaction.MAX_VALUE_CHARS + 1)
        assertEquals("(${long.length} chars, not included)", DebugRedaction.value("saved_stories", long))
        assertEquals("(set of 3)", DebugRedaction.value("known_defaults", setOf("a", "b", "c")))
    }

    @Test
    fun dumpIsSortedByFileAndKey() {
        val text = DebugRedaction.dump(
            mapOf(
                "fold_feed" to mapOf("text_size" to "large", "haptics" to false),
                "app_updates" to mapOf("update_channel" to "stable"),
                "empty" to emptyMap(),
            ),
        )
        assertEquals(
            "[app_updates]\n  update_channel = stable\n[empty]\n  (empty)\n[fold_feed]\n  haptics = false\n  text_size = large\n",
            text,
        )
        assertEquals("(no stored settings)\n", DebugRedaction.dump(emptyMap()))
    }

    @Test fun theDebugReportNeverShowsWhatYouRead() {
        val days = ReadingDays().record(listOf(ReadingDays.Mark("t:science", "Science")), 1_767_225_600_000L).encode()
        assertEquals("(" + days.length + " chars, not included)", DebugRedaction.value("reading_days", days))
        assertFalse(DebugRedaction.value("reading_adds", "{}").contains("{"))
    }

    @Test fun coverageMatchesBySiteOrName() {
        val sources = listOf(FeedSource.rss("https://feeds.example.org/all.xml", "Example Daily · World", "World news", "https://www.example.org"))
        assertTrue(ReadingAdds.publicationCovered("Example Daily", null, sources))
        assertTrue(ReadingAdds.publicationCovered("Other name", "https://example.org/", sources))
        assertFalse(ReadingAdds.publicationCovered("Other name", "https://other.example", sources))
        assertTrue(ReadingAdds.topicCovered("world news", sources))
        assertFalse(ReadingAdds.topicCovered("Health", sources))
    }
}
}
