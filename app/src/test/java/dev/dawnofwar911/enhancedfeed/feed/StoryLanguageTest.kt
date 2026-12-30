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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryLanguageTest {
    @Test
    fun baseLanguage() {
        assertEquals("pt", StoryLanguage.base("pt-BR"))
        assertEquals("en", StoryLanguage.base("EN_gb"))
        assertNull(StoryLanguage.base("und"))
        assertNull(StoryLanguage.base(""))
        assertNull(StoryLanguage.base(null))
    }

    @Test
    fun offeredOnlyWhenLanguagesDiffer() {
        assertTrue(StoryLanguage.offer("fr", "en-GB"))
        assertFalse(StoryLanguage.offer("en", "en-GB"))
        assertFalse(StoryLanguage.offer("pt-PT", "pt-BR"))
        assertFalse(StoryLanguage.offer("und", "en"))
        assertFalse(StoryLanguage.offer(null, "en"))
        assertFalse(StoryLanguage.offer("de", null))
    }

    @Test
    fun sampleJoinsAndCaps() {
        assertEquals("Titre. Résumé", StoryLanguage.sample(" Titre ", " Résumé "))
        assertEquals("Titre", StoryLanguage.sample("Titre", "  "))
        assertEquals(StoryLanguage.SAMPLE_CHARS, StoryLanguage.sample("x".repeat(1000), null).length)
    }

    @Test
    fun shownFollowsState() {
        val t = StoryLanguage.Translated("Title", "Summary", "fr", "en")
        assertEquals("Titre" to "Résumé", StoryLanguage.shown("Titre", "Résumé", null))
        assertEquals("Titre" to "Résumé", StoryLanguage.shown("Titre", "Résumé", StoryLanguage.State.Working("fr")))
        assertEquals("Title" to "Summary", StoryLanguage.shown("Titre", "Résumé", StoryLanguage.State.Done(t)))
        assertEquals("Titre" to "Résumé", StoryLanguage.shown("Titre", "Résumé", StoryLanguage.State.Done(t, showingOriginal = true)))
        assertEquals("Title" to "Résumé", StoryLanguage.shown("Titre", "Résumé", StoryLanguage.State.Done(t.copy(summary = null))))
    }

    @Test
    fun mobileDataSettingIsBackedUp() {
        assertEquals(Backup.Type.BOOL, Backup.SETTINGS.first { it.key == "translate_mobile_data" }.type)
    }
}
