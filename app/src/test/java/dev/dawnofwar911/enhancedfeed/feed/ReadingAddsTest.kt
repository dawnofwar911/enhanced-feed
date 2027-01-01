/*
 * Copyright (C) 2027 dawnofwar911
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

import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.ReadingDays
import dev.dawnofwar911.enhancedfeed.learning.Signal
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From your reading (docs/LEARNING.md): reading days, candidates, caps, declines and the state's storage. */
class ReadingAddsTest {
    private val day = InterestModel.DAY_MS
    private val start = 1_767_225_600_000L

    private val lunar = StoryKeys.Entity(setOf("lunar", "gateway"), "Lunar Gateway")
    private fun story(topic: String = "Science", publisher: String = "The Example Times") =
        StoryKeys(topic, "top:science", publisher, listOf(lunar))

    /** Reads [story] on [days] separate days (a full read and a heart each day). */
    private fun read(days: Int, story: StoryKeys = story(), site: String? = "https://www.example-times.com"): Pair<ReadingDays, InterestModel> {
        var d = ReadingDays()
        var m = InterestModel()
        for (i in 0 until days) {
            val now = start + i * day
            m = m.apply(Signal.OPEN, story, now).apply(Signal.DWELL, story, now).apply(Signal.HEART, story, now)
            d = d.record(ReadingDays.marks(story, site, skipTopic = false), now)
        }
        return d to m
    }

    private val last get() = start + 2 * day

    @Test fun readingDaysCountSeparateDaysInTheWindow() {
        var d = ReadingDays()
        val marks = ReadingDays.marks(story(), null, skipTopic = false)
        repeat(5) { d = d.record(marks, start) } // one busy day
        assertEquals(1, d.daysIn(ReadingDays.topic("Science"), start))
        d = d.record(marks, start + day).record(marks, start + 3 * day)
        assertEquals(3, d.daysIn(ReadingDays.topic("Science"), start + 3 * day))
        // Fourteen days on, the first day has left the window.
        assertEquals(2, d.daysIn(ReadingDays.topic("Science"), start + 14 * day))
        assertEquals(ReadingDays(), d.pruned(start + 40 * day))
        // Round trip.
        assertEquals(d, ReadingDays.decode(d.encode()))
        assertEquals(ReadingDays(), ReadingDays.decode("not json"))
    }

    @Test fun marksNameTheTopicThePhraseAndAGoogleNewsOutlet() {
        val marks = ReadingDays.marks(story(), "https://www.example-times.com", skipTopic = false)
        assertEquals(listOf("t:science", "ph:gateway lunar", "p:the example times"), marks.map { it.key })
        assertEquals("Lunar Gateway", marks[1].label)
        assertEquals("Science", marks[2].topic)
        // A Top stories headline: no topic; a publication's story: no outlet.
        assertEquals(listOf("ph:gateway lunar"), ReadingDays.marks(story(topic = TopStories.TOPIC), null, skipTopic = true).map { it.key })
        assertEquals(listOf("gateway", "lunar"), ReadingDays.tokensOf("ph:gateway lunar"))
        assertFalse(ReadingDays.counts(3_000))
        assertTrue(ReadingDays.counts(40_000))
    }

    @Test fun oneClickNeverMakesACandidate() {
        val (d, m) = read(days = 1)
        assertTrue(ReadingAdds.candidates(d, m, emptyList(), ReadingAdds.State(), start).isEmpty())
        // Two days isn't a habit either.
        val (d2, m2) = read(days = 2)
        assertTrue(ReadingAdds.candidates(d2, m2, emptyList(), ReadingAdds.State(), start + day).isEmpty())
    }

    @Test fun threeDaysOfRealReadingMakeTopicPhraseAndOutletCandidates() {
        val (d, m) = read(days = 3)
        val c = ReadingAdds.candidates(d, m, emptyList(), ReadingAdds.State(), last)
        assertEquals(setOf("t:science", "ph:gateway lunar", "p:the example times"), c.map { it.key }.toSet())
        val outlet = c.first { it.kind == ReadingAdds.Kind.PUBLICATION }
        assertEquals("https://www.example-times.com", outlet.site)
        assertEquals("Science", outlet.topic)
        assertTrue(c.zipWithNext().all { (a, b) -> a.strength >= b.strength })
    }

    @Test fun coveredFollowedMutedAndDeclinedAreLeftOut() {
        val (d, m) = read(days = 3)
        val sources = listOf(
            FeedSource.googleNews("Science", enabled = false),
            FeedSource.rss("https://example-times.com/rss", "The Example Times", "News", "https://www.example-times.com"),
        )
        val left = ReadingAdds.candidates(d, m, sources, ReadingAdds.State(), last).map { it.key }
        assertEquals(listOf("ph:gateway lunar"), left)
        val pinned = m.pin(InterestKeys.entity("lunar"), true, last)
        assertTrue(ReadingAdds.candidates(d, pinned, sources, ReadingAdds.State(), last).isEmpty())
        val muted = m.mute(InterestKeys.topic("Science"), true, last)
        assertFalse(ReadingAdds.candidates(d, muted, emptyList(), ReadingAdds.State(), last).any { it.key == "t:science" })
        val declined = ReadingAdds.State().decline("ph:gateway lunar", last + ReadingAdds.NOT_NOW_MS, last)
        assertTrue(ReadingAdds.candidates(d, m, sources, declined, last).isEmpty())
        // Thirty days later it may come back.
        assertTrue(declined.isDeclined("ph:gateway lunar", last + day))
        assertFalse(declined.isDeclined("ph:gateway lunar", last + ReadingAdds.NOT_NOW_MS + 1))
        // Top stories is a source, never a topic to add.
        val (td, tm) = read(days = 3, story = story(topic = TopStories.TOPIC))
        assertFalse(ReadingAdds.candidates(td, tm, emptyList(), ReadingAdds.State(), last).any { it.label == TopStories.TOPIC })
    }

    @Test fun oneOfEachKindADayThenTenThenItAsks() {
        val topic = ReadingAdds.Candidate(ReadingAdds.Kind.TOPIC, "t:science", "Science", 1.0)
        val c = listOf(topic)
        assertEquals(ReadingAdds.Action.Add(topic), ReadingAdds.next(ReadingAdds.Kind.TOPIC, c, ReadingAdds.State(), autoAdd = true, last))
        val today = ReadingAdds.State(added = listOf(ReadingAdds.Added(ReadingAdds.Kind.TOPIC, "t:x", "X", "gnews:x", last, auto = true)))
        assertEquals(ReadingAdds.Action.None, ReadingAdds.next(ReadingAdds.Kind.TOPIC, c, today, autoAdd = true, last))
        // A publication may still be added the same day.
        assertTrue(ReadingAdds.mayAutoAdd(ReadingAdds.Kind.PUBLICATION, today, autoAdd = true, last))
        // Ten automatic additions: from then on it suggests, at most one a day.
        val ten = ReadingAdds.State(added = (0 until 10).map { ReadingAdds.Added(ReadingAdds.Kind.TOPIC, "t:$it", "T$it", "gnews:$it", start - it * day, auto = true) })
        assertEquals(ReadingAdds.Action.Suggest(topic), ReadingAdds.next(ReadingAdds.Kind.TOPIC, c, ten, autoAdd = true, last))
        val suggested = ten.copy(lastSuggestedDay = ReadingDays.day(last))
        assertEquals(ReadingAdds.Action.None, ReadingAdds.next(ReadingAdds.Kind.TOPIC, c, suggested, autoAdd = true, last))
        // With adding off it suggests from the start.
        assertEquals(ReadingAdds.Action.Suggest(topic), ReadingAdds.next(ReadingAdds.Kind.TOPIC, c, ReadingAdds.State(), autoAdd = false, last))
        // Only one suggestion showing at a time.
        assertEquals(ReadingAdds.Action.None, ReadingAdds.next(ReadingAdds.Kind.TOPIC, c, ReadingAdds.State(suggestion = topic), autoAdd = false, last + 3 * day))
    }

    @Test fun addCreatesAGoogleNewsTopicOrTheFoundFeed() {
        val phrase = ReadingAdds.Candidate(ReadingAdds.Kind.TOPIC, "ph:gateway lunar", "Lunar Gateway", 1.0)
        val source = ReadingAdds.sourceFor(phrase, Edition.DE)!!
        assertEquals(FeedSource.Kind.GOOGLE_NEWS, source.kind)
        assertEquals("Lunar Gateway", source.query)
        assertEquals("ph:gateway lunar", source.fromReading)
        assertTrue(source.url.endsWith(Edition.DE.googleNewsParams))
        assertEquals(listOf(InterestKeys.entity("gateway"), InterestKeys.entity("lunar")), ReadingAdds.interestKeys(phrase.key))
        val outlet = ReadingAdds.Candidate(ReadingAdds.Kind.PUBLICATION, "p:the example times", "The Example Times", 1.0, site = "https://www.example-times.com")
        assertNull("no feed, nothing to add", ReadingAdds.sourceFor(outlet, Edition.UK))
        val feed = ReadingAdds.sourceFor(outlet.copy(feedUrl = "https://www.example-times.com/feed", topic = "Science"), Edition.UK)!!
        assertEquals(FeedSource.Kind.RSS, feed.kind)
        assertEquals("Science", feed.topic)
        assertEquals("p:the example times", feed.fromReading)
    }

    @Test fun stateSurvivesStorage() {
        val added = ReadingAdds.Added(ReadingAdds.Kind.PUBLICATION, "p:x", "X", "rss:https://x.example/feed", start, auto = true)
        val s = ReadingAdds.State(
            added = listOf(added),
            declined = mapOf("t:a" to start + day, "t:b" to ReadingAdds.NEVER),
            suggestion = ReadingAdds.Candidate(ReadingAdds.Kind.PUBLICATION, "p:y", "Y", 0.5, site = "https://y.example", feedUrl = "https://y.example/rss", topic = "World news"),
            lastSuggestedDay = 20_000,
            notice = added,
        )
        assertEquals(s, ReadingAdds.State.decode(s.encode()))
        assertEquals(1, s.autoCount)
        assertEquals(ReadingAdds.State(), ReadingAdds.State.decode(null))
        assertEquals(ReadingAdds.State(), ReadingAdds.State.decode("{oops"))
        // Declining drops expired declines and the suggestion it was.
        val d = s.decline("p:y", start + 2 * day, start + 2 * day - 1)
        assertNull(d.suggestion)
        assertFalse("t:a" in d.declined)
    }

    @Test fun theDebugReportNeverShowsWhatYouRead() {
        val days = ReadingDays().record(listOf(ReadingDays.Mark("t:science", "Science")), start).encode()
        assertEquals("(" + days.length + " chars, not included)", DebugRedaction.value("reading_days", days))
        assertFalse(DebugRedaction.value("reading_adds", "{}").contains("{"))
    }

    @Test fun coverageMatchesBySiteOrName() {
        val sources = listOf(FeedSource.rss("https://feeds.example.org/all.xml", "Example Daily · World", "World news", "https://www.example.org"))
        assertTrue(ReadingAdds.publicationCovered("Example Daily", null, sources))
        assertTrue(ReadingAdds.publicationCovered("Other name", "https://example.org/", sources))
        assertFalse(ReadingAdds.publicationCovered("Other name", "https://other.example", sources))
        assertTrue(ReadingAdds.topicCovered("world news", sources))
        assertFalse(ReadingAdds.topicCovered("Health", sources))
    }
}
