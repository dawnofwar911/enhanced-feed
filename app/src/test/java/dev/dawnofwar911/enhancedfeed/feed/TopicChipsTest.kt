package dev.dawnofwar911.enhancedfeed.feed

import org.junit.Assert.assertEquals
import org.junit.Test

class TopicChipsTest {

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
