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
 * "Why this story?": the strongest reason the learning has for a story, in plain words, e.g.
 * "Because you read about McLaren · Exploring: Science".
 * - an entity you follow or read about ("Because you follow / read about Lando Norris"),
 * - else its topic, else its outlet ("Because you often read The Athletic"),
 * - "Exploring: <topic>" when it fills an exploration slot,
 * - with no learned reason: "Latest from <source>, one of your sources".
 */
object WhyThis {
    /** A reason needs at least ×1.13. */
    const val REASON_LOG = 0.12

    fun reasons(story: StoryKeys, model: InterestModel, now: Long, exploring: String? = null): List<String> {
        val out = ArrayList<String>()
        val entity = story.entities
            .map { e -> Triple(e, model.phraseScore(e, now), e.tokens.any { model[InterestKeys.entity(it)]?.pinned == true }) }
            .filter { (_, score, pinned) -> pinned || score >= REASON_LOG }
            .maxWithOrNull(compareBy<Triple<StoryKeys.Entity, Double, Boolean>> { it.third }.thenBy { it.second })
        val topic = model[story.topicKey]
        val publisher = model[story.publisherKey]
        when {
            entity != null -> out += (if (entity.third) "Because you follow " else "Because you read about ") + entity.first.label
            topic?.pinned == true -> out += "Because you follow ${story.topic.trim()}"
            model.score(story.topicKey, now) >= REASON_LOG -> out += "Because you read about ${story.topic.trim()}"
            publisher?.pinned == true -> out += "Because you follow ${story.publisher.trim()}"
            model.score(story.publisherKey, now) >= REASON_LOG -> out += "Because you often read ${story.publisher.trim()}"
        }
        if (!exploring.isNullOrBlank()) out += "Exploring: ${exploring.trim()}"
        if (out.isEmpty()) out += "Latest from ${(story.sourceLabel ?: story.topic).trim()}, one of your sources"
        return out
    }

    fun text(story: StoryKeys, model: InterestModel, now: Long, exploring: String? = null): String =
        reasons(story, model, now, exploring).joinToString(" · ")
}
