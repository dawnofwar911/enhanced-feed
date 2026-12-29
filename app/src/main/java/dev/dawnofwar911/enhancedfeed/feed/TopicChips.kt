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
package dev.dawnofwar911.enhancedfeed.feed

/**
 * Settings > Your feed > What you follow: topics (Google News searches) as chips. Pure Kotlin, unit
 * tested on the JVM.
 *
 * [following] is every topic that is on, in the order it was added; [suggested] is every preset not
 * followed yet plus topics that are switched off, so a topic switched off is one tap from coming
 * back. Unfollowing a built-in topic or a preset switches it off (it stays a suggestion); a topic
 * you typed yourself is removed outright, so suggestions never fill up with old searches.
 */
object TopicChips {
    data class Chips(val following: List<FeedSource>, val suggested: List<String>)

    fun split(sources: List<FeedSource>, presets: List<String>): Chips {
        val topics = sources.filter { it.kind == FeedSource.Kind.GOOGLE_NEWS }
        val following = topics.filter { it.enabled }
        val followed = following.mapNotNull { it.query?.lowercase() }.toSet()
        val suggested = (presets + topics.filter { !it.enabled }.mapNotNull { it.query })
            .distinctBy { it.lowercase() }
            .filterNot { it.lowercase() in followed }
        return Chips(following, suggested)
    }

    enum class Unfollow { SWITCH_OFF, REMOVE }

    fun unfollow(source: FeedSource, presets: List<String>): Unfollow =
        if (source.builtIn || presets.any { it.equals(source.query, ignoreCase = true) }) Unfollow.SWITCH_OFF else Unfollow.REMOVE

    /** The topic source for [query], if one exists (on or off). */
    fun find(sources: List<FeedSource>, query: String): FeedSource? =
        sources.firstOrNull { it.kind == FeedSource.Kind.GOOGLE_NEWS && it.query.equals(query.trim(), ignoreCase = true) }
}
