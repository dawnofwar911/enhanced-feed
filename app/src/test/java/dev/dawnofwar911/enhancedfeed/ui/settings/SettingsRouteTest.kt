package dev.dawnofwar911.enhancedfeed.ui.settings

import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.ABOUT
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.FOOTBALL
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.HOME
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.INTERESTS
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.LOOK
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.SEARCH
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.TOP_STRIP
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.YOUR_FEED
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsRoute.YOUR_INTERESTS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [SettingsStack] (back stacks), [SettingsRoute] (the page tree) and [SettingsSearch]. */
class SettingsRouteTest {

    /**
     * Where a launch starts: the page with its category and home behind it, or (direct, as Why this
     * story does) the page alone. Back from these stacks is covered below.
     */
    @Test
    fun initialStackWalksUpThroughItsCategory() {
        val rows = listOf(
            // Customise lands on Your feed with home behind it.
            SettingsStack.initial(YOUR_FEED) to listOf(HOME, YOUR_FEED),
            SettingsStack.initial(YOUR_INTERESTS) to listOf(HOME, INTERESTS, YOUR_INTERESTS),
            SettingsStack.initial(FOOTBALL) to listOf(HOME, TOP_STRIP, FOOTBALL),
            // Saved is inside Your feed.
            SettingsStack.initial(SettingsRoute.SAVED) to listOf(HOME, YOUR_FEED, SettingsRoute.SAVED),
            // Why this story opens Your interests alone.
            SettingsStack.initial(YOUR_INTERESTS, direct = true) to listOf(YOUR_INTERESTS),
        )
        for ((stack, expected) in rows) assertEquals(expected, stack)
    }

    @Test
    fun deepLinkedPageIsTheRootSoBackReturnsToTheFeed() {
        // Customise / footer's Customise feed -> Your feed; Why this story -> Your interests.
        for (start in listOf(YOUR_FEED, YOUR_INTERESTS, LOOK, FOOTBALL, SettingsRoute.SAVED)) {
            val stack = SettingsStack.opening(start)
            assertEquals(listOf(start), stack)
            assertNull(SettingsStack.pop(stack, twoPane = false))
            assertNull(SettingsStack.pop(stack, twoPane = true))
        }
    }

    @Test
    fun menuSettingsOpensHomeWithNormalBackInside() {
        val home = SettingsStack.opening(HOME)
        assertEquals(listOf(HOME), home)
        val look = SettingsStack.push(home, LOOK)
        assertEquals(listOf(HOME, LOOK), look)
        assertEquals(listOf(HOME), SettingsStack.pop(look, twoPane = false))
        val teams = SettingsStack.push(SettingsStack.push(home, TOP_STRIP), FOOTBALL)
        assertEquals(listOf(HOME, TOP_STRIP), SettingsStack.pop(teams, twoPane = false))
        assertNull(SettingsStack.pop(home, twoPane = false))
    }

    @Test
    fun deepLinkedPageWalksBackToItselfThenLeaves() {
        val stack = SettingsStack.push(SettingsStack.opening(TOP_STRIP), FOOTBALL)
        assertEquals(listOf(TOP_STRIP, FOOTBALL), stack)
        assertEquals(listOf(TOP_STRIP), SettingsStack.pop(stack, twoPane = false))
        assertNull(SettingsStack.pop(listOf(TOP_STRIP), twoPane = false))
    }

    @Test
    fun categoryReplacesWhatWasOpen() {
        val deep = listOf(HOME, TOP_STRIP, FOOTBALL)
        assertEquals(listOf(HOME, LOOK), SettingsStack.push(deep, LOOK))
        assertEquals(listOf(HOME, SEARCH), SettingsStack.push(deep, SEARCH))
        assertEquals(listOf(HOME, TOP_STRIP, FOOTBALL), SettingsStack.push(listOf(HOME, TOP_STRIP), FOOTBALL))
        assertEquals(deep, SettingsStack.push(deep, FOOTBALL))
        assertEquals(listOf(HOME), SettingsStack.push(deep, HOME))
    }

    @Test
    fun twoPaneBackFromACategoryLeaves() {
        assertNull(SettingsStack.pop(listOf(HOME, LOOK), twoPane = true))
        assertEquals(listOf(HOME, TOP_STRIP), SettingsStack.pop(listOf(HOME, TOP_STRIP, FOOTBALL), twoPane = true))
    }

    @Test
    fun detailPaneShowsTheFirstCategoryWhileOnlyHomeIsOpen() {
        assertEquals(YOUR_FEED, SettingsStack.detail(listOf(HOME)))
        assertEquals(ABOUT, SettingsStack.detail(listOf(HOME, ABOUT)))
    }

    @Test
    fun categories() {
        assertEquals(TOP_STRIP, FOOTBALL.category)
        assertEquals(INTERESTS, YOUR_INTERESTS.category)
        assertEquals(YOUR_FEED, SettingsRoute.SAVED.category)
        assertEquals(LOOK, LOOK.category)
        assertNull(HOME.category)
        assertNull(SEARCH.category)
        assertEquals(SettingsRoute.CATEGORIES, SettingsRoute.entries.filter { it.parent == HOME && it != SEARCH })
        assertEquals(LOOK, SettingsRoute.fromName("LOOK"))
        assertNull(SettingsRoute.fromName("customise"))
    }

    @Test
    fun searchMatchesEveryWordAndRanksTitlesFirst() {
        val entries = listOf(
            SettingsSearch.Entry("Background opacity", "How much the backdrop hides the wallpaper", LOOK),
            SettingsSearch.Entry("Glass background", "Frosted cards over your blurred wallpaper", LOOK, "blur transparency"),
            SettingsSearch.Entry("Capture live wallpaper", "Uses Shizuku", LOOK),
            SettingsSearch.Entry("Football teams", "Spurs", TOP_STRIP),
        )
        assertEquals(listOf("Background opacity", "Glass background"), SettingsSearch.filter(entries, "background").map { it.title })
        assertEquals(listOf("Capture live wallpaper", "Background opacity", "Glass background"), SettingsSearch.filter(entries, "wallpaper").map { it.title })
        assertEquals(listOf("Glass background"), SettingsSearch.filter(entries, "blur glass").map { it.title })
        assertEquals(listOf("Football teams"), SettingsSearch.filter(entries, "  SPURS ").map { it.title })
        assertEquals(emptyList<SettingsSearch.Entry>(), SettingsSearch.filter(entries, " "))
    }

    @Test
    fun predictiveBackDrawsThePageBackGoesTo() {
        // One pane: the page below; nothing to draw when back leaves settings.
        assertEquals(SettingsRoute.HOME, SettingsStack.previous(listOf(SettingsRoute.HOME, SettingsRoute.TOP_STRIP), twoPane = false))
        assertEquals(
            SettingsRoute.TOP_STRIP,
            SettingsStack.previous(listOf(SettingsRoute.HOME, SettingsRoute.TOP_STRIP, SettingsRoute.FOOTBALL), twoPane = false),
        )
        assertNull(SettingsStack.previous(listOf(SettingsRoute.HOME), twoPane = false))
        assertNull(SettingsStack.previous(SettingsStack.opening(SettingsRoute.SAVED), twoPane = false))
        // Two panes: only inside a category (home stays on the left).
        assertNull(SettingsStack.previous(listOf(SettingsRoute.HOME, SettingsRoute.TOP_STRIP), twoPane = true))
        assertEquals(
            SettingsRoute.TOP_STRIP,
            SettingsStack.previous(listOf(SettingsRoute.HOME, SettingsRoute.TOP_STRIP, SettingsRoute.FOOTBALL), twoPane = true),
        )
    }
}
