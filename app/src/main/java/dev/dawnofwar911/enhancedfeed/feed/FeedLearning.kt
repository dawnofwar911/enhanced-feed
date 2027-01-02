/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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

import dev.dawnofwar911.enhancedfeed.learning.Dwell
import dev.dawnofwar911.enhancedfeed.learning.ImpressionTracker
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.ReadingDays
import dev.dawnofwar911.enhancedfeed.learning.RelatedGraph
import dev.dawnofwar911.enhancedfeed.learning.Signal
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import dev.dawnofwar911.enhancedfeed.learning.StorySubjects
import dev.dawnofwar911.enhancedfeed.learning.WhyThis

/**
 * Fold Launcher: how each signal moves what the feed has learned. Enhanced Feed: feed learning v2
 * (docs/LEARNING.md): signals land on the story's topic, source, outlet and the people, teams,
 * companies and places it names ([StoryKeys]), in a short-term and a long-term layer that fade
 * back to neutral ([dev.dawnofwar911.enhancedfeed.learning.InterestModel]). Explicit feedback moves
 * a lot, implicit signals (opening, reading time, scrolling past) a little.
 */
object FeedLearning {

    /** Impressions for the current feed session (the feed's UI reports what is on screen). */
    val impressions = ImpressionTracker()

    private fun now() = System.currentTimeMillis()

    /** What the learning knows about [item], with its source's name for labels. */
    fun keys(store: FeedStore, item: FeedItem): StoryKeys =
        FeedRanker.storyKeys(item, sourceLabel = store.sources.value.firstOrNull { it.id == item.sourceId }?.title)

    private fun signal(store: FeedStore, item: FeedItem, signal: Signal) {
        val keys = keys(store, item)
        store.learn { it.apply(signal, keys, now()) }
    }

    fun opened(store: FeedStore, item: FeedItem) {
        impressions.opened(item.id)
        // Discover-style refreshes: an opened story leaves the feed at the next refresh (FeedFreshness).
        store.recordOpened(listOf(item.id))
        signal(store, item, Signal.OPEN)
    }

    /** Called when the feed comes back after a story was opened: reading time, normalised by length. */
    fun dwell(store: FeedStore, item: FeedItem, ms: Long) {
        // Under a second the story never really showed (see Dwell.MIN_COUNTED_MS): no signal.
        if (!Dwell.counts(ms)) return
        val keys = keys(store, item)
        // The feed doesn't know the article's length yet: the default expected read time applies.
        store.learn { it.dwell(keys, ms, words = null, now = now()) }
        // Past a glance it was really read: a day of reading for its topic, names and outlet.
        if (ReadingDays.counts(ms)) noteRead(store, item, keys)
    }

    /**
     * A story really read, hearted, saved or shared: a day of reading for "From your reading"
     * ([ReadingDays], [ReadingAdds]). The outlet only counts for a Google News story (one from a
     * publication you have is already yours).
     */
    private fun noteRead(store: FeedStore, item: FeedItem, story: StoryKeys? = null) {
        val skipTopic = item.topic.trim().equals(TopStories.TOPIC, ignoreCase = true)
        val site = item.publisherSite?.takeIf { item.fromGoogleNews }
        val keys = story ?: keys(store, item)
        store.noteReading(ReadingDays.marks(keys, site, skipTopic))
        // Related topics: what this story names, linked to each other and to the names in its
        // related coverage (the other stories about the same event), for adjacent exploration.
        val coverage = FeedRanker.coverage(item.id).flatMap { RelatedGraph.names(FeedRanker.storyKeys(it)) }
        store.noteRelated(RelatedGraph.nodes(keys, skipTopic), coverage)
    }

    fun moreLikeThis(store: FeedStore, item: FeedItem) {
        signal(store, item, Signal.HEART)
        noteRead(store, item)
    }

    /** The heart turned off again: takes back what [moreLikeThis] added. */
    fun undoMoreLikeThis(store: FeedStore, item: FeedItem) = signal(store, item, Signal.UNHEART)

    fun shared(store: FeedStore, item: FeedItem) {
        signal(store, item, Signal.SHARE)
        noteRead(store, item)
    }

    /**
     * "Save story" (card menu or story tab): keeps it in Saved and counts as a strong positive
     * signal ([Signal.SAVE]), once per story. Returns false when it was already saved.
     */
    fun saved(store: FeedStore, item: FeedItem): Boolean {
        val added = store.save(item)
        if (added) {
            signal(store, item, Signal.SAVE)
            noteRead(store, item)
        }
        return added
    }

    fun lessLikeThis(store: FeedStore, item: FeedItem) = signal(store, item, Signal.LESS)

    /**
     * "Don't show stories from <source>": one behaviour wherever the story came from. The outlet is
     * muted everywhere, by name and website, so its Google News stories go too; a publication of it
     * that is on is switched off as well ([FeedStore.muteFromStory]). It is listed in Your feed ›
     * Muted and Publications › Muted as "Muted from a story". Its topic gets a nudge down too.
     */
    fun notInterested(store: FeedStore, item: FeedItem) {
        signal(store, item, Signal.NOT_INTERESTED)
        store.muteFromStory(item)
    }

    /** The name the "Not interested in …" menu item shows. */
    fun sourceLabel(store: FeedStore, item: FeedItem): String =
        if (item.fromGoogleNews) item.publisher else store.sources.value.firstOrNull { it.id == item.sourceId }?.title ?: item.publisher

    fun hide(store: FeedStore, item: FeedItem) {
        signal(store, item, Signal.HIDE)
        store.hide(item.id)
    }

    /** "Why this story?" for a card, as reasons the feed words in the app's language. */
    fun why(store: FeedStore, cluster: FeedCluster): List<WhyThis.Reason> =
        WhyThis.reasons(keys(store, cluster.lead), store.interests.value, now(), cluster.exploring, TopStories.isPool(cluster.lead.sourceId), cluster.related)

    /**
     * What a card's menu offers to follow or mute ([StorySubjects]): the story's strongest entity
     * and its topic (not "Top stories", which is a source rather than an interest).
     */
    fun subjects(store: FeedStore, item: FeedItem): List<StorySubjects.Subject> =
        StorySubjects.of(keys(store, item), store.interests.value, now(), skipTopic = item.topic.trim().equals(TopStories.TOPIC, ignoreCase = true))
            // One kind of follow: a topic that is one of your Google News topics is followed.
            .map { if (it.kind == StorySubjects.Kind.TOPIC && !it.following && store.followsTopic(it.label)) it.copy(following = true) else it }

    /**
     * "Follow X" / "Following ✓" from a card's menu: pins (or unpins) it, as Your interests does. A
     * topic is one kind of follow: following it adds its Google News topic, unfollowing removes it.
     */
    fun follow(store: FeedStore, subject: StorySubjects.Subject, on: Boolean) {
        if (subject.kind == StorySubjects.Kind.TOPIC) {
            if (on) store.followTopic(subject.label) else store.unfollowTopic(subject.label)
        } else {
            store.learn { StorySubjects.follow(it, subject, on, now()) }
        }
    }

    /** "Not interested in X" from a card's menu: mutes it ("Muted from a story"), so its stories stop showing. */
    fun notInterested(store: FeedStore, subject: StorySubjects.Subject) =
        store.learn { StorySubjects.mute(it, subject, now()) }

    /**
     * Cards that just scrolled off after a second or more on screen, unopened ([ImpressionTracker]):
     * each counts once a session; one passed in two sessions or more gets a gentle nudge down,
     * capped per session.
     */
    fun scrolledPast(store: FeedStore, clusters: List<FeedCluster>) {
        // The Top stories card is many stories at once: scrolling past it says nothing about one.
        @Suppress("NAME_SHADOWING")
        val clusters = clusters.filterNot { it.topStories }
        if (clusters.isEmpty()) return
        store.learn { start ->
            var model = start
            val now = now()
            for (cluster in clusters) {
                val (counted, times) = model.recordSeen(cluster.id)
                model = counted
                val keys = keys(store, cluster.lead)
                val allowed = impressions.penalise(times, keys.allKeys().filter { it.startsWith(InterestKeys.TOPIC) || it.startsWith(InterestKeys.ENTITY) })
                if (allowed.isNotEmpty()) model = model.skipped(keys, allowed, now)
            }
            model
        }
    }

    /**
     * Cards on screen for a second or more ([ImpressionTracker.takeShown]): seen, for Discover-style
     * refreshes ([FeedFreshness]). Unlike [scrolledPast] this teaches the learning nothing.
     */
    fun shown(store: FeedStore, clusters: List<FeedCluster>) {
        if (clusters.isNotEmpty()) store.recordSeen(clusters.map { c -> c.items.map { it.id } })
    }

    // ---- A card (a cluster of stories about one event) ----

    /**
     * "Less like this" on a card: the lead as for one story, and every other topic that at least
     * half the card's stories came from, each once (a big event shouldn't count 10×).
     */
    fun lessLikeThis(store: FeedStore, cluster: FeedCluster) {
        val items = cluster.items
        val leadTopic = cluster.lead.topic.trim().lowercase()
        val others = items.groupingBy { it.topic.trim().lowercase() }.eachCount()
            .filter { (topic, count) -> topic != leadTopic && count * 2 >= items.size }
            .keys
        val lead = keys(store, cluster.lead)
        val extra = items.filter { it.topic.trim().lowercase() in others }.distinctBy { it.topic.trim().lowercase() }
        val now = now()
        store.learn { model ->
            var m = model.apply(Signal.LESS, lead, now)
            extra.forEach { m = m.nudge(mapOf(FeedStore.topicKey(it.topic) to Signal.LESS.topic), mapOf(FeedStore.topicKey(it.topic) to it.topic.trim()), now) }
            m
        }
    }

    /** "Hide" on a card hides all its stories. */
    fun hide(store: FeedStore, cluster: FeedCluster) {
        signal(store, cluster.lead, Signal.HIDE)
        store.hideAll(cluster.items.map { it.id })
    }
}
