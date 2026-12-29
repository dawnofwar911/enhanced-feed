package dev.dawnofwar911.enhancedfeed.feed

import dev.dawnofwar911.enhancedfeed.feed.StripKind.F1
import dev.dawnofwar911.enhancedfeed.feed.StripKind.FOOTBALL
import dev.dawnofwar911.enhancedfeed.feed.StripKind.WEATHER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StripOrderAndTopicsTest {

    private data class Pill(val name: String, val kind: StripKind, val live: Boolean = false, val distance: Long = 0)

    private fun sort(items: List<Pill>, order: List<StripKind>?) =
        StripOrder.sort(items, order, { it.kind }, { it.live }, { it.distance }).map { it.name }

    private val pills = listOf(
        Pill("weather", WEATHER, distance = Long.MAX_VALUE),
        Pill("spurs", FOOTBALL, distance = 50),
        Pill("race", F1, distance = 10),
        Pill("england", FOOTBALL, distance = 5),
    )

    @Test
    fun unsetKeepsSoonestFirstWithWeatherLast() {
        assertEquals(listOf("england", "race", "spurs", "weather"), sort(pills, null))
    }

    @Test
    fun orderedByKindThenSoonest() {
        assertEquals(listOf("race", "england", "spurs", "weather"), sort(pills, listOf(F1, FOOTBALL, WEATHER)))
        assertEquals(listOf("weather", "england", "spurs", "race"), sort(pills, listOf(WEATHER, FOOTBALL, F1)))
    }

    @Test
    fun liveAlwaysFirst() {
        val live = pills.map { if (it.name == "spurs") it.copy(live = true) else it }
        assertEquals(listOf("spurs", "weather", "race", "england"), sort(live, listOf(WEATHER, F1, FOOTBALL)))
        assertEquals("spurs", sort(live, null).first())
    }

    @Test
    fun decodeEncodeAndMove() {
        assertNull(StripOrder.decode(null))
        assertNull(StripOrder.decode(""))
        assertNull(StripOrder.decode("cricket"))
        assertEquals(listOf(F1, FOOTBALL, WEATHER), StripOrder.decode("f1,football,football,cricket"))
        assertEquals("weather,f1,football", StripOrder.encode(listOf(WEATHER, F1, FOOTBALL)))
        assertEquals(listOf(F1, FOOTBALL, WEATHER), StripOrder.move(null, F1, -1))
        assertEquals(listOf(FOOTBALL, F1, WEATHER), StripOrder.move(null, WEATHER, 5))
        assertEquals(listOf(WEATHER, FOOTBALL, F1), StripOrder.move(listOf(FOOTBALL, F1, WEATHER), WEATHER, -2))
    }

    private fun topic(q: String, enabled: Boolean = true, builtIn: Boolean = false) =
        FeedSource(id = "gn:$q", kind = FeedSource.Kind.GOOGLE_NEWS, title = q, url = "u:$q", topic = q, enabled = enabled, builtIn = builtIn, query = q)

    @Test
    fun topicChipsSplitFollowingAndSuggestions() {
        val sources = listOf(
            topic("McLaren F1", builtIn = true),
            topic("Cycling", enabled = false, builtIn = true),
            topic("Godot"),
            topic("Old search", enabled = false),
            FeedSource(id = "rss", kind = FeedSource.Kind.RSS, title = "BBC", url = "https://bbc", topic = "UK"),
        )
        val chips = TopicChips.split(sources, listOf("mclaren f1", "Formula 1", "Godot", "Cycling"))
        assertEquals(listOf("McLaren F1", "Godot"), chips.following.map { it.query })
        assertEquals(listOf("Formula 1", "Cycling", "Old search"), chips.suggested)
    }

    @Test
    fun unfollowSwitchesOffPresetsAndRemovesYourOwn() {
        val presets = listOf("Formula 1")
        assertEquals(TopicChips.Unfollow.SWITCH_OFF, TopicChips.unfollow(topic("McLaren F1", builtIn = true), presets))
        assertEquals(TopicChips.Unfollow.SWITCH_OFF, TopicChips.unfollow(topic("formula 1"), presets))
        assertEquals(TopicChips.Unfollow.REMOVE, TopicChips.unfollow(topic("Godot"), presets))
        assertEquals("gn:Godot", TopicChips.find(listOf(topic("Godot")), " godot ")?.id)
    }
}
