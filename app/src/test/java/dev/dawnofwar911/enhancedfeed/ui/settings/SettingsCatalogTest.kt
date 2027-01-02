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

import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.ABOUT
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.ADD_TEAM
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.BACKUP
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.DEVELOPER
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.FOOTBALL
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.GLASS
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.HOME
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.INTERESTS
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.LAUNCHER
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.LOOK
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.MUTED
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.MUTED_WORDS
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.OTHER_LAUNCHERS
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.PUBLICATIONS
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.SAVED
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.SEARCH
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.TOPICS
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.TOP_STORIES
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.TOP_STRIP
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.UPDATES
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.YOUR_FEED
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.YOUR_INTERESTS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reorganised settings (docs/SETTINGS.md, "Structure"): the page tree as approved, search
 * covering every option and every stored preference, and where each way in from outside lands.
 */
class SettingsCatalogTest {

    @Test
    fun navigationTreeIsTheApprovedOne() {
        val tree = mapOf(
            HOME to listOf(YOUR_FEED, INTERESTS, TOP_STRIP, LOOK, LAUNCHER, ABOUT),
            YOUR_FEED to listOf(TOPICS, PUBLICATIONS, TOP_STORIES, MUTED, SAVED),
            MUTED to listOf(MUTED_WORDS),
            INTERESTS to listOf(YOUR_INTERESTS),
            TOP_STRIP to listOf(FOOTBALL),
            FOOTBALL to listOf(ADD_TEAM),
            LOOK to listOf(GLASS),
            LAUNCHER to listOf(OTHER_LAUNCHERS),
            ABOUT to listOf(UPDATES, BACKUP, DEVELOPER),
        )
        for ((page, children) in tree) assertEquals("children of $page", children, page.children)
        // Every other page is a leaf, and every page is in the tree (search hangs off home).
        val inTree = tree.keys + tree.values.flatten()
        assertEquals(SettingsRoute.entries.toSet() - SEARCH, inTree)
        for (page in SettingsRoute.entries - tree.keys) assertEquals("$page is a leaf", emptyList<SettingsRoute>(), page.children)
        assertEquals(SettingsRoute.CATEGORIES, HOME.children)
        assertEquals(HOME, SEARCH.parent)
    }

    @Test
    fun noPageIsDeeperThanThreeBelowHome() {
        for (page in SettingsRoute.entries) assertTrue("$page", page.trail.size <= 3)
    }

    @Test
    fun breadcrumbsRunFromTheCategoryDown() {
        assertEquals(listOf(LOOK, GLASS), GLASS.trail)
        assertEquals(listOf(TOP_STRIP, FOOTBALL, ADD_TEAM), ADD_TEAM.trail)
        assertEquals(listOf(YOUR_FEED, SAVED), SAVED.trail)
        assertEquals(listOf(ABOUT, UPDATES), UPDATES.trail)
        assertEquals(listOf(LAUNCHER), LAUNCHER.trail)
        assertEquals(emptyList<SettingsRoute>(), HOME.trail)
        assertEquals(emptyList<SettingsRoute>(), SEARCH.trail)
        assertEquals(LOOK, GLASS.category)
        assertEquals(TOP_STRIP, ADD_TEAM.category)
        assertEquals(ABOUT, UPDATES.category)
        assertEquals(listOf(ABOUT, DEVELOPER), DEVELOPER.trail)
        assertEquals(listOf(YOUR_FEED, MUTED, MUTED_WORDS), MUTED_WORDS.trail)
        assertEquals(listOf(YOUR_FEED, TOP_STORIES), TOP_STORIES.trail)
        assertEquals(YOUR_FEED, MUTED_WORDS.category)
    }

    @Test
    fun followsAndMutesHaveOneHomeInYourFeed() {
        // Your feed = what you chose; Interests & learning = what the feed worked out.
        assertEquals(TOP_STORIES, SettingsOption.TOP_STORIES.route)
        assertEquals(TOP_STORIES, SettingsOption.TOP_STORIES_CARD.route)
        assertEquals(TOP_STORIES, SettingsOption.TOP_STORIES_FEED.route)
        assertEquals(INTERESTS, SettingsOption.READING_AUTO_ADD.route)
        assertEquals(MUTED, SettingsOption.MUTED.route)
        assertEquals(PUBLICATIONS, SettingsOption.PUBLICATIONS_MUTED.route)
        assertEquals(TOPICS, SettingsOption.FOLLOWED_PEOPLE.route)
        assertEquals(INTERESTS, SettingsOption.FOLLOWS_AND_MUTES.route)
        val entries = SettingsOption.entries.map { SettingsSearch.Entry(it.name, "", it.route, it.keywords, it) }
        assertTrue(SettingsOption.MUTED in SettingsSearch.filter(entries, "muted").mapNotNull { it.option })
        assertTrue(SettingsOption.PUBLICATIONS_MUTED in SettingsSearch.filter(entries, "muted publications").mapNotNull { it.option })
        assertTrue(SettingsOption.READING_AUTO_ADD in SettingsSearch.filter(entries, "from your reading").mapNotNull { it.option })
    }

    @Test
    fun searchCoversEveryPageWithSettings() {
        // Hubs only open other pages; every other page has at least one option search lands on.
        val hubs = setOf(HOME, SEARCH, YOUR_FEED)
        val covered = SettingsOption.entries.map { it.route }.toSet()
        for (page in SettingsRoute.entries - hubs) assertTrue("no search entry on $page", page in covered)
        for (option in SettingsOption.entries) {
            assertTrue("$option is on a real page", option.route != HOME && option.route != SEARCH)
            assertTrue("$option has search words", option.keywords.isNotBlank())
        }
    }

    @Test
    fun searchCoversEveryStoredPreference() {
        // Every preference a user can change in the settings, by its stored key (keys never change).
        val stored = setOf(
            "sources", "edition", "saved_stories", "learning_v2", "muted_words", "match_reports_followed_only", "top_stories", "top_stories_card",
            "top_stories_feed", "reading_auto_add", "follow_kind_overrides",
            "strip_football", "strip_f1", "strip_weather", "strip_saved", "strip_order", "smartspace_football_teams",
            "pref_colourSource", "text_size", "reading_font", "line_spacing", "high_contrast", "lighter_feed", "haptics", "time_format", "temperature_unit",
            "pref_glassBlurEnabled", "pref_glassBlurStyle", "background_opacity",
            "pref_glassLiveWallpaperCapture", "pref_glassLiveWallpaperFps",
            "health_card", "settings_motion_debug", "whats_new_enabled", "auto_check", "update_channel",
            "backup_saved_content",
        )
        val catalogued = SettingsOption.entries.flatMap { it.prefKeys }.toSet()
        assertEquals(stored, catalogued)
    }

    @Test
    fun everyOptionIsFoundByItsOwnWords() {
        val entries = SettingsOption.entries.map { SettingsSearch.Entry(it.name, "", it.route, it.keywords, it) }
        for (option in SettingsOption.entries) {
            val word = option.keywords.split(' ').first()
            val found = SettingsSearch.filter(entries, word).mapNotNull { it.option }
            assertTrue("'$word' doesn't find $option", option in found)
        }
        // The examples from the mockups.
        val glass = SettingsSearch.filter(entries, "glass").mapNotNull { it.option }
        assertTrue(SettingsOption.GLASS_BACKGROUND in glass && SettingsOption.GLASS_STYLE in glass)
        assertTrue(SettingsOption.HAPTICS in SettingsSearch.filter(entries, "vibrate").mapNotNull { it.option })
        assertTrue(SettingsOption.COLOURS in SettingsSearch.filter(entries, "origami").mapNotNull { it.option })
    }

    @Test
    fun deepLinksLandOnTheNewPages() {
        assertEquals(HOME, SettingsDeepLinks.MENU)
        assertEquals(YOUR_FEED, SettingsDeepLinks.CUSTOMISE)
        assertEquals(YOUR_INTERESTS, SettingsDeepLinks.WHY_THIS_STORY)
        assertEquals(SAVED, SettingsDeepLinks.SAVED_PILL)
        assertEquals(UPDATES, SettingsDeepLinks.UPDATE_NOTIFICATION)
        // A story's "Mute words…" still opens Muted words on its own (back returns to the feed).
        assertEquals(MUTED_WORDS, SettingsDeepLinks.MUTE_WORDS)
        assertEquals(listOf(MUTED_WORDS), SettingsStack.opening(SettingsDeepLinks.MUTE_WORDS))
        assertNull(SettingsStack.pop(SettingsStack.opening(SettingsDeepLinks.MUTE_WORDS), twoPane = false))
        // From the Muted page it stacks on Muted, so back returns there.
        assertEquals(listOf(HOME, YOUR_FEED, MUTED, MUTED_WORDS), SettingsStack.push(listOf(HOME, YOUR_FEED, MUTED), MUTED_WORDS))
        // Back from a deep-linked page returns straight to the feed (one pane and two).
        for (start in listOf(SettingsDeepLinks.CUSTOMISE, SettingsDeepLinks.WHY_THIS_STORY, SettingsDeepLinks.SAVED_PILL, SettingsDeepLinks.UPDATE_NOTIFICATION)) {
            val stack = SettingsStack.opening(start)
            assertEquals(listOf(start), stack)
            assertNull(SettingsStack.pop(stack, twoPane = false))
            assertNull(SettingsStack.pop(stack, twoPane = true))
        }
        // Customise opens Your feed; its pages walk back to it, then back returns to the feed.
        val topics = SettingsStack.push(SettingsStack.opening(SettingsDeepLinks.CUSTOMISE), TOPICS)
        assertEquals(listOf(YOUR_FEED, TOPICS), topics)
        assertEquals(listOf(YOUR_FEED), SettingsStack.pop(topics, twoPane = false))
    }

    @Test
    fun healthFixesOpenTheirPageWithThePagesAboveIt() {
        val home = SettingsStack.opening(HOME)
        assertEquals(LAUNCHER, SettingsDeepLinks.FIX_LAUNCHER)
        assertEquals(GLASS, SettingsDeepLinks.FIX_LIVE_CAPTURE)
        assertEquals(ADD_TEAM, SettingsDeepLinks.FIX_FOOTBALL_TEAMS)
        assertEquals(listOf(HOME, LAUNCHER), SettingsStack.push(home, SettingsDeepLinks.FIX_LAUNCHER))
        assertEquals(listOf(HOME, LOOK, GLASS), SettingsStack.push(home, SettingsDeepLinks.FIX_LIVE_CAPTURE))
        val teams = SettingsStack.push(home, SettingsDeepLinks.FIX_FOOTBALL_TEAMS)
        assertEquals(listOf(HOME, TOP_STRIP, FOOTBALL, ADD_TEAM), teams)
        assertEquals(listOf(HOME, TOP_STRIP, FOOTBALL), SettingsStack.pop(teams, twoPane = false))
        // Two panes: back walks up to the category, then leaves.
        assertEquals(listOf(HOME, TOP_STRIP, FOOTBALL), SettingsStack.pop(teams, twoPane = true))
        assertNull(SettingsStack.pop(listOf(HOME, TOP_STRIP), twoPane = true))
    }

    @Test
    fun searchResultsOpenOnTopOfSearch() {
        val search = SettingsStack.push(SettingsStack.opening(HOME), SEARCH)
        assertEquals(listOf(HOME, SEARCH), search)
        val glass = SettingsStack.push(search, GLASS)
        assertEquals(listOf(HOME, SEARCH, GLASS), glass)
        assertEquals(search, SettingsStack.pop(glass, twoPane = false))
        assertEquals(search, SettingsStack.pop(glass, twoPane = true))
        // A category result too, so back returns to the results.
        assertEquals(listOf(HOME, SEARCH, LOOK), SettingsStack.push(search, LOOK))
        // In two panes the left pane highlights the result's category.
        assertEquals(GLASS, SettingsStack.detail(glass))
        assertEquals(LOOK, SettingsStack.detail(glass).category)
    }

    @Test
    fun subPagesStackOnTheirParent() {
        val look = SettingsStack.push(SettingsStack.opening(HOME), LOOK)
        assertEquals(listOf(HOME, LOOK, GLASS), SettingsStack.push(look, GLASS))
        val about = SettingsStack.push(look, ABOUT)
        assertEquals(listOf(HOME, ABOUT), about)
        assertEquals(listOf(HOME, ABOUT, UPDATES), SettingsStack.push(about, UPDATES))
        val strip = SettingsStack.push(SettingsStack.push(SettingsStack.opening(HOME), TOP_STRIP), FOOTBALL)
        assertEquals(listOf(HOME, TOP_STRIP, FOOTBALL, ADD_TEAM), SettingsStack.push(strip, ADD_TEAM))
        // Opening the parent's other child from a sibling replaces the sibling.
        val topics = listOf(HOME, YOUR_FEED, TOPICS)
        assertEquals(listOf(HOME, YOUR_FEED, PUBLICATIONS), SettingsStack.push(topics, PUBLICATIONS))
        // The previous page predictive back draws.
        assertEquals(LOOK, SettingsStack.previous(listOf(HOME, LOOK, GLASS), twoPane = false))
        assertEquals(LOOK, SettingsStack.previous(listOf(HOME, LOOK, GLASS), twoPane = true))
    }

    @Test
    fun hidingDeveloperOptionsReturnsToAbout() {
        // Opened from About & troubleshooting: back down to it.
        assertEquals(listOf(HOME, ABOUT), SettingsStack.upTo(listOf(HOME, ABOUT, DEVELOPER), ABOUT))
        // Opened from a search result: About with the pages above it.
        assertEquals(listOf(HOME, ABOUT), SettingsStack.upTo(listOf(HOME, SEARCH, DEVELOPER), ABOUT))
    }

    @Test
    fun troubleshootingToolsLiveInDeveloperOptions() {
        assertEquals(DEVELOPER, SettingsOption.MOTION_LOG.route)
        assertEquals(DEVELOPER, SettingsOption.COPY_DIAGNOSTICS.route)
        assertEquals(ABOUT, SettingsOption.DEBUG_LOGS.route)
    }

    @Test
    fun rowsThatDontApplyAreHiddenFromSearch() {
        val allOn = SettingsShown.State(topStories = true, glassOn = true, launcherGlassOn = false, captureOn = true)
        assertTrue(SettingsShown.hidden(allOn).isEmpty())
        // Top stories off: its card and Top stories in your feed go (their values are kept).
        assertEquals(
            setOf(SettingsOption.TOP_STORIES_CARD, SettingsOption.TOP_STORIES_FEED),
            SettingsShown.hidden(allOn.copy(topStories = false)),
        )
        // Glass off: style and opacity go; the launcher's glass brings opacity back, not style.
        assertEquals(
            setOf(SettingsOption.GLASS_STYLE, SettingsOption.BACKGROUND_OPACITY),
            SettingsShown.hidden(allOn.copy(glassOn = false)),
        )
        assertEquals(setOf(SettingsOption.GLASS_STYLE), SettingsShown.hidden(allOn.copy(glassOn = false, launcherGlassOn = true)))
        // Capture off: its frame rate goes.
        assertEquals(setOf(SettingsOption.LIVE_WALLPAPER_FPS), SettingsShown.hidden(allOn.copy(captureOn = false)))
        // The rows outside-the-screen blockers explain stay in search.
        val allOff = SettingsShown.State(topStories = false, glassOn = false, launcherGlassOn = false, captureOn = false)
        assertTrue(SettingsOption.LIVE_WALLPAPER_CAPTURE !in SettingsShown.hidden(allOff))
        assertTrue(SettingsOption.LANGUAGE !in SettingsShown.hidden(allOff))
    }
}
