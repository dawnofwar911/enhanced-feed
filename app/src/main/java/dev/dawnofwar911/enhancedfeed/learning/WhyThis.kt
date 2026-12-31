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

package dev.dawnofwar911.enhancedfeed.learning

/**
 * "Why this story?": the strongest reason the learning has for a story, e.g. "Because you read
 * about McLaren · Exploring: Science". [reasons] gives them as [Reason]s (a [Kind] and the name it
 * is about) for the feed to word in the app's language; [text] is the English wording.
 * - an entity you follow or read about ("Because you follow / read about Lando Norris"),
 * - else its topic, else its outlet ("Because you often read The Athletic"),
 * - "Exploring: <topic>" when it fills an exploration slot,
 * - with no learned reason: "Latest from <source>, one of your sources", or, for a story from Top
 *   stories, "From Top stories".
 */
object WhyThis {
    /** A reason needs at least ×1.13. */
    const val REASON_LOG = 0.12

    enum class Kind { FOLLOW, READ_ABOUT, OFTEN_READ, EXPLORING, LATEST_FROM, TOP_STORIES }

    /** One reason: what kind it is and the name it is about (an entity, topic, outlet or source). */
    data class Reason(val kind: Kind, val name: String)

    fun reasons(
        story: StoryKeys,
        model: InterestModel,
        now: Long,
        exploring: String? = null,
        topStories: Boolean = false,
    ): List<Reason> {
        val out = ArrayList<Reason>()
        val entity = story.entities
            .map { e -> Triple(e, model.phraseScore(e, now), e.tokens.any { model[InterestKeys.entity(it)]?.pinned == true }) }
            .filter { (_, score, pinned) -> pinned || score >= REASON_LOG }
            .maxWithOrNull(compareBy<Triple<StoryKeys.Entity, Double, Boolean>> { it.third }.thenBy { it.second })
        val topic = model[story.topicKey]
        val publisher = model[story.publisherKey]
        when {
            entity != null -> out += Reason(if (entity.third) Kind.FOLLOW else Kind.READ_ABOUT, entity.first.label)
            topic?.pinned == true -> out += Reason(Kind.FOLLOW, story.topic.trim())
            model.score(story.topicKey, now) >= REASON_LOG -> out += Reason(Kind.READ_ABOUT, story.topic.trim())
            publisher?.pinned == true -> out += Reason(Kind.FOLLOW, story.publisher.trim())
            model.score(story.publisherKey, now) >= REASON_LOG -> out += Reason(Kind.OFTEN_READ, story.publisher.trim())
        }
        if (!exploring.isNullOrBlank()) out += Reason(Kind.EXPLORING, exploring.trim())
        if (out.isEmpty()) {
            out += if (topStories) Reason(Kind.TOP_STORIES, "") else Reason(Kind.LATEST_FROM, (story.sourceLabel ?: story.topic).trim())
        }
        return out
    }

    /** [reason] in English (the app words it from its string resources). */
    fun english(reason: Reason): String = when (reason.kind) {
        Kind.FOLLOW -> "Because you follow ${reason.name}"
        Kind.READ_ABOUT -> "Because you read about ${reason.name}"
        Kind.OFTEN_READ -> "Because you often read ${reason.name}"
        Kind.EXPLORING -> "Exploring: ${reason.name}"
        Kind.LATEST_FROM -> "Latest from ${reason.name}, one of your sources"
        Kind.TOP_STORIES -> "From Top stories, headlines beyond your sources"
    }

    fun text(story: StoryKeys, model: InterestModel, now: Long, exploring: String? = null, topStories: Boolean = false): String =
        reasons(story, model, now, exploring, topStories).joinToString(" \u00B7 ") { english(it) }
}
