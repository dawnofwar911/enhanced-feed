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
        assertNull(StoryLanguage.base("english"))
    }

    @Test
    fun offeredOnlyForAnotherLanguage() {
        assertTrue(StoryLanguage.offer("fr", "en-GB"))
        assertFalse(StoryLanguage.offer("en", "en-GB"))
        assertFalse(StoryLanguage.offer("pt-PT", "pt-BR"))
        assertFalse(StoryLanguage.offer("und", "en"))
        assertFalse(StoryLanguage.offer(null, "en"))
        assertFalse(StoryLanguage.offer("de", null))
    }

    @Test
    fun googleNewsFeedsUseTheirEdition() {
        // Regional editions: the language comes from hl, else ceid, whatever the feed declares.
        assertEquals("de", StoryLanguage.feedLanguage("https://news.google.com/rss?hl=de&gl=DE&ceid=DE:de", "en"))
        assertEquals("en", StoryLanguage.feedLanguage("https://news.google.com/rss/search?q=F1&hl=en-GB&gl=GB&ceid=GB:en", null))
        assertEquals("fr", StoryLanguage.feedLanguage("https://news.google.com/rss/headlines/section/topic/WORLD?gl=CH&ceid=CH:fr", null))
        assertEquals("pt", StoryLanguage.feedLanguage("https://news.google.com/rss?hl=pt-BR&gl=BR&ceid=BR:pt-419", null))
        // No edition in the link: what the feed declares.
        assertEquals("es", StoryLanguage.feedLanguage("https://news.google.com/rss", "es-ES"))
    }

    @Test
    fun otherFeedsUseTheirDeclaredLanguage() {
        assertEquals("fr", StoryLanguage.feedLanguage("https://www.lemonde.fr/rss/une.xml", "fr-FR"))
        assertEquals("en", StoryLanguage.feedLanguage("https://feeds.bbci.co.uk/news/rss.xml", "en-gb"))
        assertNull(StoryLanguage.feedLanguage("https://example.com/feed?hl=de", null))
        assertNull(StoryLanguage.feedLanguage("https://example.com/feed", "  "))
        assertNull(StoryLanguage.feedLanguage(null, null))
    }

    @Test
    fun handOffTextIsHeadlineThenSummary() {
        assertEquals("Titre\n\nRésumé", StoryLanguage.handOffText(" Titre ", " Résumé "))
        assertEquals("Titre", StoryLanguage.handOffText("Titre", "  "))
        assertEquals("Titre", StoryLanguage.handOffText("Titre", null))
    }

    @Test
    fun webTranslateGoesIntoTheAppLanguage() {
        assertEquals("pt", StoryLanguage.translateTarget("pt-BR"))
        assertEquals("zh-TW", StoryLanguage.translateTarget("zh-Hant-TW"))
        assertEquals("zh-CN", StoryLanguage.translateTarget("zh-CN"))
        assertEquals("en", StoryLanguage.translateTarget(null))
        assertEquals(
            "https://translate.google.com/translate?sl=auto&tl=en&u=https%3A%2F%2Fwww.lemonde.fr%2Fa%3Fx%3D1%26y%3D2",
            StoryLanguage.webTranslateUrl("https://www.lemonde.fr/a?x=1&y=2", "en-GB"),
        )
    }

    @Test
    fun onlyMlKitFilesAreCleanedUp() {
        assertTrue(LegacyTranslateCleanup.isMlKitLeftover("com.google.mlkit.translate.models"))
        assertTrue(LegacyTranslateCleanup.isMlKitLeftover("com.google.mlkit.InstallationId"))
        assertFalse(LegacyTranslateCleanup.isMlKitLeftover("fold_feed.xml"))
        assertFalse(LegacyTranslateCleanup.isMlKitLeftover("com.google.android.gms"))
    }

    @Test
    fun translateSettingIsGone() {
        assertTrue(Backup.SETTINGS.none { it.key == "translate_mobile_data" })
    }
}
