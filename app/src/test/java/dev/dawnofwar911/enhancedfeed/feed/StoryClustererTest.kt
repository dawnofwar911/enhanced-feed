package dev.dawnofwar911.enhancedfeed.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryClustererTest {
    private val hour = 60 * 60_000L
    private val t0 = 1_800_000_000_000L

    private fun input(title: String, hoursAgo: Double = 0.0, topic: String = "", snippet: String? = null) =
        StoryClusterer.Input(title = title, snippet = snippet, publishedAt = t0 - (hoursAgo * hour).toLong(), topic = topic)

    private fun clusterOf(result: StoryClusterer.Result, index: Int) = result.clusters.indexOfFirst { index in it }

    @Test
    fun emptyInput() {
        val r = StoryClusterer.cluster(emptyList())
        assertTrue(r.clusters.isEmpty())
        assertTrue(r.siblings.isEmpty())
    }

    @Test
    fun outletSuffixIsStripped() {
        assertEquals("Storm Darragh hits Wales", StoryClusterer.stripOutlet("Storm Darragh hits Wales - BBC News"))
        assertEquals("Storm Darragh hits Wales", StoryClusterer.stripOutlet("Storm Darragh hits Wales | The Guardian"))
    }

    @Test
    fun tokensDropStopwordsAndStemPlurals() {
        val t = StoryClusterer.tokens("The prices of houses are rising in the cities - Reuters")
        assertEquals(setOf("price", "house", "rising", "city"), t)
        // Acronyms are kept as tokens.
        assertTrue("nhs" in StoryClusterer.tokens("NHS waiting lists grow"))
    }

    @Test
    fun norm() {
        assertEquals("trump", StoryClusterer.norm("Trump's"))
        assertEquals("story", StoryClusterer.norm("stories"))
        assertEquals("bus", StoryClusterer.norm("bus"))
    }

    @Test
    fun sameEventFromTwoOutletsIsOneCluster() {
        val r = StoryClusterer.cluster(
            listOf(
                input("Storm Darragh brings power cuts to thousands of homes in Wales - BBC News", 1.0),
                input("Thousands of homes in Wales without power as Storm Darragh hits - The Guardian", 2.0),
                input("Tottenham sign Brazilian winger in record deal - Sky Sports", 1.5),
            ),
        )
        assertEquals(clusterOf(r, 0), clusterOf(r, 1))
        assertTrue(clusterOf(r, 0) != clusterOf(r, 2))
        // Every input is in exactly one cluster.
        assertEquals(listOf(0, 1, 2), r.clusters.flatten().sorted())
    }

    @Test
    fun sameWordsTooFarApartInTimeStaySeparate() {
        val r = StoryClusterer.cluster(
            listOf(
                input("Storm Darragh brings power cuts to thousands of homes in Wales", 0.0),
                input("Storm Darragh brings power cuts to thousands of homes in Wales", 72.0),
            ),
        )
        assertEquals(2, r.clusters.size)
    }

    @Test
    fun clusterSizeIsCappedAndTheRestReportedAsSiblings() {
        // Four, not more: words in five or more stories of a batch count as its common subject.
        val inputs = (0 until 4).map { input("Storm Darragh brings power cuts to thousands of homes in Wales", it * 0.1) }
        val r = StoryClusterer.cluster(inputs, maxCluster = 2)
        assertTrue(r.clusters.all { it.size <= 2 })
        assertFalse(r.siblings.isEmpty())
        r.siblings.forEach { (a, b) -> assertTrue(a < b && b < r.clusters.size) }
    }
}
