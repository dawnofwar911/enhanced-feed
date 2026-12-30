/*
 * Copyright (c) 2026 dawnofwar911 (Enhanced Feed)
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

package dev.dawnofwar911.enhancedfeed.manifest

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Origami (and the system's App info) open Enhanced Feed's settings with
 * Intent(ACTION_APPLICATION_PREFERENCES).setPackage(...): the manifest must keep an exported entry
 * for that action that lands on the normal settings, not the translucent -1 page variant.
 */
class SettingsEntryManifestTest {
    private val ns = "http://schemas.android.com/apk/res/android"

    private fun manifest(): File =
        listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }

    private fun Element.children(tag: String): List<Element> {
        val list = getElementsByTagName(tag)
        return (0 until list.length).map { list.item(it) as Element }
    }

    @Test
    fun applicationPreferencesOpensTheNormalSettings() {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(manifest())
        val app = doc.documentElement.children("application").single()
        val candidates = app.children("activity-alias") + app.children("activity")
        val entry = candidates.firstOrNull { el ->
            el.children("intent-filter").any { f ->
                f.children("action").any { it.getAttributeNS(ns, "name") == "android.intent.action.APPLICATION_PREFERENCES" } &&
                    f.children("category").any { it.getAttributeNS(ns, "name") == "android.intent.category.DEFAULT" }
            }
        }
        assertNotNull("no activity handles APPLICATION_PREFERENCES with category DEFAULT", entry)
        entry!!
        assertEquals("true", entry.getAttributeNS(ns, "exported"))
        val target = if (entry.tagName == "activity-alias") entry.getAttributeNS(ns, "targetActivity") else entry.getAttributeNS(ns, "name")
        assertEquals(".FeedSettingsActivity", target)
        // The target must not be the translucent overlay variant, and must exist in the manifest.
        assertTrue(app.children("activity").any { it.getAttributeNS(ns, "name") == ".FeedSettingsActivity" })
        val targetEl = app.children("activity").first { it.getAttributeNS(ns, "name") == ".FeedSettingsActivity" }
        // Opaque: the app theme, or its settings variant (only the page-coloured window background).
        assertTrue(targetEl.getAttributeNS(ns, "theme") in setOf("", "@style/Theme.App.Settings"))
        val themes = listOf("src/main/res/values/themes.xml", "app/src/main/res/values/themes.xml").map(::File).first { it.exists() }.readText()
        val settingsTheme = themes.substringAfter("<style name=\"Theme.App.Settings\">").substringBefore("</style>")
        assertTrue("Theme.App.Settings must stay opaque", "windowIsTranslucent" !in settingsTheme)
    }
}
