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

/**
 * Every page of Enhanced Feed's settings, as a tree (docs/SETTINGS.md, "Structure"). The categories
 * on the home page are the routes whose parent is [HOME]; the others are pages inside a category.
 * Pure Kotlin, unit tested on the JVM (SettingsNavigationTest, SettingsCatalogTest).
 */
enum class SettingsRoute(val parent: SettingsRoute?) {
    HOME(null),
    YOUR_FEED(HOME),
    /** Topics, people & teams. */
    TOPICS(YOUR_FEED),
    PUBLICATIONS(YOUR_FEED),
    TOP_STORIES(YOUR_FEED),
    /** Everything muted: publications, topics, people, teams and places, words. */
    MUTED(YOUR_FEED),
    MUTED_WORDS(MUTED),
    SAVED(YOUR_FEED),
    INTERESTS(HOME),
    YOUR_INTERESTS(INTERESTS),
    TOP_STRIP(HOME),
    FOOTBALL(TOP_STRIP),
    ADD_TEAM(FOOTBALL),
    LOOK(HOME),
    GLASS(LOOK),
    LAUNCHER(HOME),
    OTHER_LAUNCHERS(LAUNCHER),
    ABOUT(HOME),
    UPDATES(ABOUT),
    BACKUP(ABOUT),
    /** Hidden until the version is tapped seven times (DeveloperOptions); left out of search until then. */
    DEVELOPER(ABOUT),
    SEARCH(HOME),
    ;

    /** The home page category this page belongs to (itself for a category; null for home and search). */
    val category: SettingsRoute?
        get() = when {
            this == HOME || this == SEARCH -> null
            parent == HOME -> this
            else -> parent?.category
        }

    /** The pages from the category down to this one ("Look › Glass & wallpaper"); empty for home and search. */
    val trail: List<SettingsRoute>
        get() = if (this == HOME || this == SEARCH) {
            emptyList()
        } else {
            generateSequence(this) { it.parent }.takeWhile { it != HOME }.toList().reversed()
        }

    /** The pages opened from this one. */
    val children: List<SettingsRoute> get() = entries.filter { it.parent == this && it != SEARCH }

    companion object {
        /** The home page's categories, in the order it lists them. */
        val CATEGORIES = listOf(YOUR_FEED, INTERESTS, TOP_STRIP, LOOK, LAUNCHER, ABOUT)

        fun fromName(name: String?): SettingsRoute? = entries.firstOrNull { it.name == name }
    }
}

/**
 * The settings back stack, with Origami's behaviour: one pane on a phone or the cover screen, and
 * on an expanded screen (the unfolded inner screen) the home page beside the open category.
 */
object SettingsStack {

    /**
     * The stack settings open with from outside (the feed, the launcher, the system). The settings
     * home (three-dot menu > Settings, the launcher's app preferences) opens home with normal back
     * inside it. Any other page is a deep link (Customise and the footer's Customise feed open Your
     * feed; Why this story > Your interests): that page is the root of the stack, so back, predictive
     * back included, closes settings and returns to the feed instead of going to the settings home.
     */
    fun opening(start: SettingsRoute): List<SettingsRoute> = initial(start, direct = start != SettingsRoute.HOME)

    /**
     * The stack for [start]: home and the pages down to [start], so back walks up to home; with
     * [direct] only [start] (a deep link, see [opening]), so back leaves settings.
     */
    fun initial(start: SettingsRoute, direct: Boolean = false): List<SettingsRoute> {
        if (direct) return listOf(start)
        val path = generateSequence(start) { it.parent }.toList().reversed()
        return if (path.first() == SettingsRoute.HOME) path else listOf(SettingsRoute.HOME) + path
    }

    /**
     * Opens [route]. A category (or search) from anywhere replaces what was open below home. A page
     * opened from its parent goes on top of it. A search result goes on top of search, so back
     * returns to the results. Any other page (a health check fix from home) opens with the pages
     * above it ([initial]), so back walks up through them: Top strip › Football › Add a team.
     */
    fun push(stack: List<SettingsRoute>, route: SettingsRoute): List<SettingsRoute> {
        val parent = route.parent
        return when {
            stack.lastOrNull() == route -> stack
            route == SettingsRoute.HOME -> listOf(SettingsRoute.HOME)
            route == SettingsRoute.SEARCH -> initial(route)
            stack.lastOrNull() == SettingsRoute.SEARCH -> stack + route
            parent == SettingsRoute.HOME -> initial(route)
            parent != null && parent in stack -> stack.subList(0, stack.indexOf(parent) + 1) + route
            else -> initial(route)
        }
    }

    /**
     * Back up to [route]: the stack down to it when it is open below the current page (Developer
     * options hidden returns to About & troubleshooting), else [route] with the pages above it
     * ([initial]), as when the page was reached from search.
     */
    fun upTo(stack: List<SettingsRoute>, route: SettingsRoute): List<SettingsRoute> {
        val at = stack.indexOf(route)
        return if (at >= 0) stack.subList(0, at + 1) else initial(route)
    }

    /**
     * The stack after back, or null when back leaves settings. With [twoPane] home is always on
     * screen, so back from a category leaves rather than "returning" to the home page beside it.
     * A deep-linked stack ([opening]) has its page at the root, so back from it leaves in both
     * layouts; on an expanded screen it keeps the two panes (home beside the page) like any other
     * open, and back from there closes settings as it does from any category.
     */
    fun pop(stack: List<SettingsRoute>, twoPane: Boolean): List<SettingsRoute>? {
        if (stack.size <= 1) return null
        val next = stack.dropLast(1)
        if (twoPane && next == listOf(SettingsRoute.HOME)) return null
        return next
    }

    /**
     * The page back goes to from [stack] (what predictive back draws behind the current page), or
     * null when back leaves settings: the page below in one pane, the second pane's page in two.
     */
    fun previous(stack: List<SettingsRoute>, twoPane: Boolean): SettingsRoute? {
        val next = pop(stack, twoPane) ?: return null
        return if (twoPane) detail(next) else next.last()
    }

    /** What the second pane shows: the open page, or the first category while only home is open. */
    fun detail(stack: List<SettingsRoute>): SettingsRoute =
        stack.lastOrNull()?.takeIf { it != SettingsRoute.HOME } ?: SettingsRoute.CATEGORIES.first()
}

/**
 * Settings search (the search button on the home page). Every word of the query has to match the
 * entry's title, summary or keywords; entries whose title starts with the query come first, then
 * titles that contain it. Pure Kotlin, unit tested on the JVM.
 */
object SettingsSearch {
    data class Entry(
        val title: String,
        val summary: String,
        val route: SettingsRoute,
        val keywords: String = "",
        /** The row the result highlights when it opens [route]. */
        val option: SettingsOption? = null,
    )

    fun filter(entries: List<Entry>, query: String): List<Entry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val words = q.split(Regex("\\s+"))
        return entries
            .filter { e ->
                val text = "${e.title} ${e.summary} ${e.keywords}".lowercase()
                words.all { it in text }
            }
            .sortedBy { e ->
                val t = e.title.lowercase()
                when {
                    t.startsWith(q) -> 0
                    q in t -> 1
                    words.all { it in t } -> 2
                    else -> 3
                }
            }
    }
}
