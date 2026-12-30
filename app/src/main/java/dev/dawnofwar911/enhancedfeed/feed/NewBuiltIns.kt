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
 * Built-ins an update added to an existing install ([FeedStore.newBuiltIns]) as Your feed shows
 * them: marked New, listed first among the built-in publications, counted in the page summaries.
 * Pure Kotlin, unit tested in NewBuiltInsTest.
 */
object NewBuiltIns {
    /** [builtIns] with the new ones first, each group in its own order. */
    fun order(builtIns: List<FeedSource>, newIds: Set<String>): List<FeedSource> =
        builtIns.filter { it.id in newIds } + builtIns.filterNot { it.id in newIds }

    /** Whether a topic chip (by its name) is a new built-in Google News topic. */
    fun isNewTopic(name: String, newIds: Set<String>): Boolean = "gnews:" + name.trim().lowercase() in newIds

    /** How many new built-ins of [kind] are in [sources]. */
    fun count(sources: List<FeedSource>, newIds: Set<String>, kind: FeedSource.Kind): Int =
        sources.count { it.kind == kind && it.builtIn && it.id in newIds }

    /** The new ids among [sources] of [kind]: what leaving that page marks as seen. */
    fun idsOf(sources: List<FeedSource>, newIds: Set<String>, kind: FeedSource.Kind): Set<String> =
        sources.filter { it.kind == kind && it.id in newIds }.mapTo(HashSet()) { it.id }
}
