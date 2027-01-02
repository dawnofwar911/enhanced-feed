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
 * Follow / Not interested from a card's menu, Discover style: the story's strongest entity (the
 * person, team, company or place you have shown most interest in, else the first one its headline
 * names) and its topic, each one tap from Follow (pin), Following ✓ (unpin) or Not interested
 * (mute), the same controls as Your interests. Pure Kotlin, unit tested (StorySubjectsTest).
 */
object StorySubjects {
    enum class Kind { ENTITY, TOPIC }

    /** One thing the card can follow or mute: its label, the interest keys behind it, whether followed. */
    data class Subject(val kind: Kind, val label: String, val keys: List<String>, val following: Boolean)

    /**
     * The entity, then the topic, for [story]. [skipTopic] leaves the topic out (a topic that isn't
     * an interest, like Top stories); a topic with the same name as the entity is left out too.
     */
    fun of(story: StoryKeys, model: InterestModel, now: Long, skipTopic: Boolean = false): List<Subject> {
        val out = ArrayList<Subject>(2)
        strongest(story, model, now)?.let { e ->
            val keys = e.tokens.sorted().map { InterestKeys.entity(it) }
            out += Subject(Kind.ENTITY, e.label, keys, keys.any { model[it]?.pinned == true })
        }
        val topic = story.topic.trim()
        if (!skipTopic && topic.isNotEmpty() && out.none { it.label.equals(topic, ignoreCase = true) }) {
            out += Subject(Kind.TOPIC, topic, listOf(story.topicKey), model[story.topicKey]?.pinned == true)
        }
        return out
    }

    /** The entity you follow or read about most; ties (and no interest at all) go to the headline's first. */
    fun strongest(story: StoryKeys, model: InterestModel, now: Long): StoryKeys.Entity? =
        story.entities.withIndex()
            .maxWithOrNull(
                compareBy<IndexedValue<StoryKeys.Entity>> { (_, e) -> e.tokens.any { model[InterestKeys.entity(it)]?.pinned == true } }
                    .thenBy { (_, e) -> model.phraseScore(e, now) }
                    .thenByDescending { it.index },
            )?.value

    /** Follow ([on]) or stop following [subject]: every key behind it, labelled. */
    fun follow(model: InterestModel, subject: Subject, on: Boolean, now: Long): InterestModel =
        subject.keys.fold(model) { m, key -> m.pin(key, on, now, subject.label) }

    /** Not interested: mutes every key behind [subject], so its stories stop showing (muted from a story). */
    fun mute(model: InterestModel, subject: Subject, now: Long): InterestModel =
        subject.keys.fold(model) { m, key -> m.mute(key, true, now, subject.label, fromStory = true) }
}
