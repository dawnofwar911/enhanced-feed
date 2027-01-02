package dev.dawnofwar911.enhancedfeed.feed

import dev.dawnofwar911.enhancedfeed.feed.StripKind.F1
import dev.dawnofwar911.enhancedfeed.feed.StripKind.FOOTBALL
import dev.dawnofwar911.enhancedfeed.feed.StripKind.WEATHER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StripOrderTest {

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
}
