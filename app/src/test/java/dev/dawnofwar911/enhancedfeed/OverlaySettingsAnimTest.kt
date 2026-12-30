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

package dev.dawnofwar911.enhancedfeed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The window animations of the settings over the launcher's -1 page (docs/SETTINGS.md, "Motion"):
 * on Android 15+ the edge a moving window uncovers is extended for the whole move, so the feed
 * never shows as a band beside the settings page, and the page is opaque quickly on the way in.
 */
class OverlaySettingsAnimTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val ns = "http://schemas.android.com/apk/res/android"

    private fun children(path: String): List<Element> {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File(res, path))
        val nodes = doc.documentElement.childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun Element.attr(name: String) = getAttributeNS(ns, name)

    private fun assertUncoveredEdgeExtended(path: String) {
        val parts = children(path)
        val moves = parts.filter { it.tagName == "translate" }
        val extend = parts.single { it.tagName == "extend" }
        for (move in moves) {
            // The window moves down (fromYDelta / toYDelta in %): the top edge is uncovered by that much.
            val gap = listOf(move.attr("fromYDelta"), move.attr("toYDelta")).maxOf { it.removeSuffix("%").toFloat() }
            assertEquals("$path: top edge extended by the move", gap, extend.attr("fromExtendTop").removeSuffix("%").toFloat(), 0f)
            assertEquals("$path: top edge extended by the move", gap, extend.attr("toExtendTop").removeSuffix("%").toFloat(), 0f)
            assertTrue("$path: the extension lasts as long as the move", extend.attr("duration").toInt() >= move.attr("duration").toInt())
        }
    }

    @Test
    fun enterAndExit_extendTheEdgeTheMoveUncovers() {
        assertUncoveredEdgeExtended("anim-v35/overlay_settings_enter.xml")
        assertUncoveredEdgeExtended("anim-v35/overlay_settings_exit.xml")
    }

    @Test
    fun enter_opaqueWithin100ms_onEveryVersion() {
        for (path in listOf("anim/overlay_settings_enter.xml", "anim-v35/overlay_settings_enter.xml")) {
            val alpha = children(path).single { it.tagName == "alpha" }
            assertTrue("$path: fades in within 100 ms", alpha.attr("duration").toInt() <= 100)
        }
    }
}
