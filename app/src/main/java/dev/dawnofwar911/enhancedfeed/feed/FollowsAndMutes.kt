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
import kotlin.math.abs

/**
 * Your follows and mutes (docs/SETTINGS.md, "Your feed vs Interests & learning"): every follow and
 * every mute is a choice, so it lives in Settings › Your feed; Interests & learning only lists what
 * the feed worked out by itself. Both read the one store (the learning's pins and mutes, the topic
 * sources and the muted words), so no two pages can disagree. Pure Kotlin, unit tested
 * (FollowsAndMutesTest).
 */
object FollowsAndMutes {

    /** Where a mute is listed in Your feed › Muted (and Publications › Muted for [PUBLICATION]). */
    enum class MuteKind { PUBLICATION, TOPIC, PERSON }

    /** One muted thing: every interest key behind it (a name's tokens, an outlet's name and site). */
    data class Muted(val kind: MuteKind, val label: String, val keys: List<String>, val fromStory: Boolean)

    /** One followed thing that isn't a topic source: a person, team or place, a topic, or an outlet. */
    data class Followed(val kind: InterestKeys.Kind, val label: String, val keys: List<String>)

    private fun muteKind(kind: InterestKeys.Kind): MuteKind? = when (kind) {
        InterestKeys.Kind.PUBLISHER, InterestKeys.Kind.SITE, InterestKeys.Kind.SOURCE -> MuteKind.PUBLICATION
        InterestKeys.Kind.TOPIC -> MuteKind.TOPIC
        InterestKeys.Kind.ENTITY -> MuteKind.PERSON
        InterestKeys.Kind.OTHER -> null
    }

    private fun label(key: String, label: String) = label.trim().ifBlank { InterestKeys.defaultLabel(key) }

    /** Everything muted in the learning, grouped by kind and name (an outlet's name and site are one). */
    fun muted(model: InterestModel): List<Muted> {
        val groups = LinkedHashMap<Pair<MuteKind, String>, MutableList<Pair<String, Boolean>>>()
        val labels = HashMap<Pair<MuteKind, String>, String>()
        for ((key, i) in model.interests) {
            if (!i.muted) continue
            val kind = muteKind(InterestKeys.kind(key)) ?: continue
            val name = label(key, i.label)
            val id = kind to name.lowercase()
            groups.getOrPut(id) { ArrayList() } += key to i.fromStory
            labels.putIfAbsent(id, name)
        }
        return groups.map { (id, members) -> Muted(id.first, labels.getValue(id), members.map { it.first }, members.any { it.second }) }
    }

    /** Muted publications: what Publications › Muted and the Muted page's first section list. */
    fun mutedPublications(model: InterestModel): List<Muted> = muted(model).filter { it.kind == MuteKind.PUBLICATION }

    private fun pinned(model: InterestModel, kind: InterestKeys.Kind): List<Followed> {
        val groups = LinkedHashMap<String, MutableList<String>>()
        val labels = HashMap<String, String>()
        for ((key, i) in model.interests) {
            if (!i.pinned || InterestKeys.kind(key) != kind) continue
            val name = label(key, i.label)
            groups.getOrPut(name.lowercase()) { ArrayList() } += key
            labels.putIfAbsent(name.lowercase(), name)
        }
        return groups.map { (id, keys) -> Followed(kind, labels.getValue(id), keys) }
    }

    private fun topicOn(sources: List<FeedSource>, name: String): Boolean =
        TopicChips.find(sources, name)?.enabled == true

    /**
     * People, teams and places you follow (Topics, people & teams). One followed through a topic
     * of the same name ("Add from your reading" adds a name as a topic) shows once, as the topic.
     */
    fun followedPeople(model: InterestModel, sources: List<FeedSource>): List<Followed> =
        pinned(model, InterestKeys.Kind.ENTITY).filterNot { topicOn(sources, it.label) }

    /**
     * Topics followed in the learning that have no Google News topic switched on (followed from a
     * card or Your interests before the two became one kind of follow): still shown among the topic
     * chips, so nothing followed is hidden. "Top stories" is a source, not a topic.
     */
    fun followedTopicsWithoutSource(model: InterestModel, sources: List<FeedSource>): List<Followed> =
        pinned(model, InterestKeys.Kind.TOPIC).filterNot { topicOn(sources, it.label) || it.label.equals(TopStories.TOPIC, ignoreCase = true) }

    /** Outlets you follow (a boost for their Google News stories), shown in Publications. */
    fun followedOutlets(model: InterestModel): List<Followed> = pinned(model, InterestKeys.Kind.PUBLISHER)

    /**
     * Each topic you follow (a Google News topic that is on, by its search) with what kind it is
     * ([FollowKinds.classify]): the People & teams ones are shown there, the rest under Topics.
     */
    fun topicKinds(
        model: InterestModel,
        sources: List<FeedSource>,
        cache: FollowKinds.Cache,
        overrides: Map<String, FollowKinds.Group>,
    ): List<FollowKinds.Classification> =
        sources.filter { it.kind == FeedSource.Kind.GOOGLE_NEWS && it.enabled }.map { s ->
            val name = s.query ?: s.title
            FollowKinds.classify(name, cache, overrides, FollowKinds.learnedName(name, model))
        }

    /**
     * Where each topic you follow shows on Topics, people & teams, by its search in lower case
     * ([FollowKinds.placement]): a name being looked up ([lookingUp], by [FollowKinds.key]) waits in
     * Sorting… instead of showing in Topics and hopping to People & teams when Wikidata answers.
     */
    fun placements(
        model: InterestModel,
        sources: List<FeedSource>,
        cache: FollowKinds.Cache,
        overrides: Map<String, FollowKinds.Group>,
        lookingUp: Set<String>,
    ): Map<String, FollowKinds.Placement> =
        topicKinds(model, sources, cache, overrides).associate { c ->
            c.name.trim().lowercase() to FollowKinds.placement(
                c,
                awaitingLookup = FollowKinds.needsLookup(c.name, cache),
                lookingUp = FollowKinds.key(c.name) in lookingUp,
                followedName = FollowKinds.followedAsName(c.name, model),
            )
        }

    /** The topics (their searches, lower case) shown under People & teams. */
    fun peopleTopics(kinds: List<FollowKinds.Classification>): Set<String> =
        kinds.filter { it.group == FollowKinds.Group.PEOPLE_TEAMS }.mapTo(HashSet()) { it.name.trim().lowercase() }

    /**
     * How many topics you follow: topic sources that are on plus [followedTopicsWithoutSource],
     * leaving out the [peopleTopics] (counted by [peopleCount]).
     */
    fun topicCount(model: InterestModel, sources: List<FeedSource>, peopleTopics: Set<String> = emptySet()): Int =
        sources.count { it.kind == FeedSource.Kind.GOOGLE_NEWS && it.enabled && (it.query ?: it.title).trim().lowercase() !in peopleTopics } +
            followedTopicsWithoutSource(model, sources).size

    /** How many people and teams you follow: [followedPeople] plus the topics shown among them ([peopleTopics]). */
    fun peopleCount(model: InterestModel, sources: List<FeedSource>, peopleTopics: Set<String> = emptySet()): Int =
        followedPeople(model, sources).size + peopleTopics.size

    /** Everything you follow, for Interests & learning's "Your follows and mutes". */
    fun followedCount(model: InterestModel, sources: List<FeedSource>): Int =
        topicCount(model, sources) + followedPeople(model, sources).size + followedOutlets(model).size

    /** Everything muted, muted words that are still on included. */
    fun mutedCount(model: InterestModel, activeWords: Int): Int = muted(model).size + activeWords

    /**
     * Your interests: what the feed learned by itself, strongest first, with nothing followed or
     * muted (those are in Your feed). A topic that is one of your topics is a follow too.
     */
    fun learned(model: InterestModel, sources: List<FeedSource>, now: Long, limit: Int = 200): List<InterestModel.Row> =
        model.overview(now, Int.MAX_VALUE).filter { row ->
            (row.kind == InterestKeys.Kind.TOPIC || row.kind == InterestKeys.Kind.ENTITY || row.kind == InterestKeys.Kind.PUBLISHER) &&
                !row.pinned && !row.muted &&
                !(row.kind != InterestKeys.Kind.PUBLISHER && topicOn(sources, row.label)) &&
                !row.label.equals(TopStories.TOPIC, ignoreCase = true)
        }.take(limit)

    /** The strongest learned interests' names (Interests & learning's summary), at most [n]. */
    fun strongest(rows: List<InterestModel.Row>, n: Int = 3): List<String> =
        rows.filter { it.score > 0 }.sortedByDescending { abs(it.score) }.take(n).map { it.label }

    /**
     * Whether Your interests offers Follow for [row]: not for something turned down, and not for an
     * outlet that is already one of your publications (by name or site).
     */
    fun canFollow(row: InterestModel.Row, sources: List<FeedSource>): Boolean {
        if (row.score < 0) return false
        if (row.kind == InterestKeys.Kind.PUBLISHER) return !ReadingAdds.publicationCovered(row.label, null, sources.filter { it.enabled })
        return true
    }

    /**
     * The publications "Don't show stories from X" switches off: the story's own feed, and any RSS
     * feed that is on with the same name or website ([site], a host).
     */
    fun matchingFeeds(sources: List<FeedSource>, sourceId: String?, name: String, site: String?): List<FeedSource> =
        sources.filter { s ->
            s.kind == FeedSource.Kind.RSS && s.enabled && (
                s.id == sourceId ||
                    (name.isNotBlank() && s.title.substringBefore(" · ").trim().equals(name.trim(), ignoreCase = true)) ||
                    (site != null && ReadingAdds.host(s.siteUrl) == site)
                )
        }

    /**
     * The publications "Don't show stories from X" switches off for [outlet]: the story's own feed,
     * and any RSS feed that is on of the same outlet ([Outlets.sameOutlet]: on a multi-outlet website
     * only that section's feeds, so muting BBC News leaves BBC Sport on).
     */
    fun matchingFeeds(sources: List<FeedSource>, sourceId: String?, outlet: Outlets.Outlet, multi: Set<String>): List<FeedSource> =
        sources.filter { s -> s.kind == FeedSource.Kind.RSS && s.enabled && (s.id == sourceId || Outlets.sameOutlet(s, outlet, multi)) }

    /** The keys "Don't show stories from X" mutes on a single-outlet website: the outlet's name and its website. */
    fun storyMuteKeys(publisher: String, site: String?): List<String> = listOfNotNull(
        publisher.takeIf { it.isNotBlank() }?.let { InterestKeys.publisher(it) },
        site?.takeIf { it.isNotBlank() }?.let { InterestKeys.site(it) },
    )
}
