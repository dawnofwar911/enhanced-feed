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
 * Impressions for one feed session (open to close). A story counts as seen when it was on screen
 * for at least [minVisibleMs] and then scrolled off without being opened; each story counts once
 * per session. The persistent count lives in [InterestModel.seen]; once a story has been passed in
 * [repeatsNeeded] sessions, [penalise] allows a gentle [Signal.SKIPPED] on its keys, at most
 * [penaltiesPerSession] times a session and once per key, so a fast scroll through the whole feed
 * (or one dull session) can't push everything down.
 *
 * Separately, [takeShown] reports each story that has been on screen for [minVisibleMs] (still
 * there or scrolled off), once per view, for the seen state behind Discover-style refreshes
 * ([dev.dawnofwar911.enhancedfeed.feed.SeenStories]); [newView] starts a new view after a refresh.
 */
class ImpressionTracker(
    private val minVisibleMs: Long = MIN_VISIBLE_MS,
    private val repeatsNeeded: Int = REPEATS_NEEDED,
    private val penaltiesPerSession: Int = PENALTIES_PER_SESSION,
) {
    private val visibleSince = HashMap<String, Long>()
    private val counted = HashSet<String>()
    private val opened = HashSet<String>()
    private val penalisedKeys = HashSet<String>()

    /** Stories reported by [takeShown] this view. */
    private val shown = HashSet<String>()

    /** Stories that left the screen after [minVisibleMs] or more, not reported by [takeShown] yet. */
    private val shownPending = LinkedHashSet<String>()

    var penaltiesLeft: Int = penaltiesPerSession
        private set

    /**
     * The stories on screen now (ids, mostly visible). Returns those that just left the screen after
     * [minVisibleMs] or more, unopened and not counted yet this session.
     */
    fun update(visible: Set<String>, now: Long): List<String> {
        val passed = ArrayList<String>()
        val it = visibleSince.entries.iterator()
        while (it.hasNext()) {
            val (id, since) = it.next()
            if (id in visible) continue
            it.remove()
            if (now - since >= minVisibleMs && id !in shown) shownPending += id
            if (now - since >= minVisibleMs && id !in opened && counted.add(id)) passed += id
        }
        for (id in visible) if (id !in opened) visibleSince.putIfAbsent(id, now)
        return passed
    }

    /**
     * Stories on screen for [minVisibleMs] or more by [now] (still visible, or scrolled off since the
     * last call), each once per view. Call after [update]; the feed also calls it a second after the
     * screen settles, as a card that just sits there produces no [update].
     */
    fun takeShown(now: Long): List<String> {
        val out = ArrayList<String>(shownPending)
        shownPending.clear()
        for ((id, since) in visibleSince) if (now - since >= minVisibleMs && id !in shown && id !in out) out += id
        shown += out
        return out
    }

    /** A refresh put a new view on screen: stories seen before it can count again in it. */
    fun newView() {
        shown.clear()
        shownPending.clear()
    }

    /** The story was opened: it is never a skip (remembered across sessions, as opening one ends a session). */
    fun opened(id: String) {
        if (opened.size >= MAX_OPENED) opened.clear()
        opened += id
        visibleSince.remove(id)
    }

    /**
     * A story passed for the [timesSeen]th time (across sessions): the keys of [keys] to nudge
     * down now, or none (not repeated yet, budget spent, or every key already nudged this session).
     */
    fun penalise(timesSeen: Int, keys: Collection<String>): Set<String> {
        if (timesSeen < repeatsNeeded || penaltiesLeft <= 0) return emptySet()
        val fresh = keys.filterTo(LinkedHashSet()) { it !in penalisedKeys }
        if (fresh.isEmpty()) return emptySet()
        penaltiesLeft--
        penalisedKeys += fresh
        return fresh
    }

    /**
     * The list was swapped under the user (a tap on "New stories" jumps to the top with a new
     * order): what was on screen didn't scroll past, so it is forgotten without counting. Stories
     * already counted this session stay counted.
     */
    fun forgetVisible() {
        visibleSince.clear()
    }

    /** The feed closed: what was on screen isn't "scrolled past", and the next session starts clean. */
    fun endSession() {
        visibleSince.clear()
        shown.clear()
        shownPending.clear()
        counted.clear()
        penalisedKeys.clear()
        penaltiesLeft = penaltiesPerSession
    }

    companion object {
        const val MIN_VISIBLE_MS = 1_000L
        const val REPEATS_NEEDED = 2
        const val PENALTIES_PER_SESSION = 6
        private const val MAX_OPENED = 500
    }
}
