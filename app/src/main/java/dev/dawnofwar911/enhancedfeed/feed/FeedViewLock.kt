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

/**
 * Enhanced Feed: once the feed is on screen, the cards you can see never change under you. Pure
 * Kotlin, unit tested (FeedViewLockTest).
 *
 * A view starts the first time the feed shows and lasts while it shows and for [keepMs] after it
 * closes (the time [FeedViewMemory] keeps your place). Within a view ([locked]):
 * - opening the feed again (the launcher can report "opened" twice, a story tab closing) changes
 *   nothing: the same build, the same order, no re-rank ([shown] returns false);
 * - at most one background refresh runs, and triggers that overlap one in flight (the open, the
 *   background timer, a pull) are merged into it ([refresh]);
 * - a new ranking (a refresh, the learning, a hidden story) never replaces or reorders the list:
 *   the cards on screen keep their order, only hidden or switched-off ones go, and stories new to
 *   the feed wait behind the "New stories" pill at the top, which loads them on a tap ([hold]);
 *   a pull to refresh or a tap on the pill is yours, so it shows straight away;
 * - what you have seen doesn't move anything either: seen stories only go below "Seen earlier" when
 *   the next view is built, while the feed is closed ([newViewDue]), so opening it after a long time
 *   shows the new view at once.
 */
class FeedViewLock(private val keepMs: Long = FeedViewMemory.KEEP_MS) {

    /** The feed is on screen. */
    var onScreen = false
        private set

    /** A view is in progress: the list on screen must keep its order. */
    var locked = false
        private set

    /** A refresh already ran in this view (or since the last view was built). */
    var refreshedThisView = false
        private set

    /** When the feed last closed (the caller's clock), or 0 while it shows or a new view is due. */
    private var hiddenAt = 0L

    /** A user refresh (pull) arrived while one was running: its result shows straight away. */
    var userWaiting = false

    // Diagnostics: counts since the app started.
    var openCallsCoalesced = 0
        private set
    var refreshesCoalesced = 0
        private set
    var rebuildsDeferred = 0
        private set

    /** The feed showed at [now]. True when this starts showing it; false for a repeated open call. */
    fun shown(now: Long): Boolean {
        if (onScreen) {
            openCallsCoalesced++
            return false
        }
        onScreen = true
        locked = true
        hiddenAt = 0L
        return true
    }

    /** The feed closed at [now] (a story tab, the launcher, the screen off). */
    fun hidden(now: Long) {
        if (!onScreen) return
        onScreen = false
        hiddenAt = now
    }

    /** Closed for [keepMs] or more: the next view may be built now, out of sight. */
    fun newViewDue(now: Long): Boolean = !onScreen && locked && hiddenAt > 0L && now - hiddenAt >= keepMs

    /** The next view was built (or is being built, out of sight): the list may change until it shows. */
    fun startNewView() {
        if (onScreen) return
        locked = false
        refreshedThisView = false
        hiddenAt = 0L
    }

    /**
     * Away for [keepMs] with the feed left open underneath (the launcher stopped, a story tab): the
     * list stays as it was, so you come back to your place, but the next open may refresh once more
     * (its stories wait behind the pill).
     */
    fun awayLong(now: Long) {
        if (!onScreen && hiddenAt > 0L && now - hiddenAt >= keepMs) refreshedThisView = false
    }

    enum class Refresh { START, COALESCE, SKIP }

    /**
     * Whether a refresh asked for now runs: [user] a pull or the Refresh item, [inFlight] one is
     * already running, [stale] the stories are old enough for a background refresh.
     */
    fun refresh(user: Boolean, inFlight: Boolean, stale: Boolean): Refresh {
        if (inFlight) {
            if (user) userWaiting = true
            if (user || stale) refreshesCoalesced++
            return Refresh.COALESCE
        }
        if (user) {
            refreshedThisView = true
            return Refresh.START
        }
        if (!stale) return Refresh.SKIP
        if (refreshedThisView) {
            refreshesCoalesced++
            return Refresh.SKIP
        }
        refreshedThisView = true
        return Refresh.START
    }

    /** What [hold] puts on screen. */
    data class Held(val items: List<FeedCluster>, val newStories: Boolean)

    /**
     * The list while [locked]: [order] (what is on screen, in its order) without the cards that may
     * no longer show ([visible] false: hidden, muted, source off), and the "New stories" pill when
     * [ranked] (the new ranking, held back) has a card led by a story new to the feed ([newIds])
     * that isn't on screen. Counts a deferred rebuild.
     */
    fun hold(order: List<FeedCluster>, ranked: List<FeedCluster>, newIds: Set<String>, visible: (FeedCluster) -> Boolean): Held {
        rebuildsDeferred++
        val kept = order.filter(visible)
        return Held(kept, PendingStories.hasFresh(ranked, newIds, kept))
    }

    /** One line for the diagnostics. */
    fun diagnostics(): String =
        "feed view: ${if (onScreen) "on screen" else "closed"}${if (locked) ", order locked" else ""}; " +
            "open calls coalesced $openCallsCoalesced, refreshes coalesced $refreshesCoalesced, rebuilds deferred $rebuildsDeferred"
}
