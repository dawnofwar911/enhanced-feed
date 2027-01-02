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

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootball
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.glance.GlanceNet
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.RelatedTopics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fold Launcher: loads the feed. Fetches every enabled source in parallel (four at a time), keeps
 * the raw stories in an offline cache, and re-ranks on the spot when a weight changes (a tap on
 * "More like this" reorders without a network call).
 *
 * Stories are fetched in the background ([prefetch], [FeedPrefetch]) or by a pull to refresh,
 * never because the feed opened: opening shows the stored view ([FeedPrefetch.encodeView]) at once.
 * Only with nothing stored at all (the first run, the cache cleared) does opening fetch
 * ([fetchIfNoView]).
 */
class FeedRepository private constructor(private val context: Context) {

    data class State(
        /** One card per event, best first; each card's stories are grouped by [StoryClusterer]. */
        val items: List<FeedCluster> = emptyList(),
        val strip: List<StripItem> = emptyList(),
        val refreshing: Boolean = false,
        /** Set when the last refresh got nothing at all (offline, every source down). */
        val error: Boolean = false,
        val updatedAt: Long = 0L,
        /** True once the cache (or a first fetch) has been read. */
        val loaded: Boolean = false,
        /**
         * A refresh arrived while the list was held (see [isHeld]) and fetched stories the feed
         * didn't have before ([PendingStories]): the feed offers a "New stories" pill instead of
         * reordering. A re-rank of the same stories (learning, hides) never sets it.
         */
        val newStories: Boolean = false,
        /** The cards the last tap on the pill put at the top, for a brief highlight; cleared by [clearFresh]. */
        val freshIds: Set<String> = emptySet(),
        /**
         * Cards already seen when this view began, shown below the "Seen earlier" divider
         * ([FeedFreshness]); when every card is one, the feed says you're all caught up.
         */
        val seenIds: Set<String> = emptySet(),
    )

    private val store = FeedStore.get(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile private var raw: List<FeedItem> = emptyList()
    private var refreshJob: Job? = null

    /** The Wikidata lookups the last refresh started (FollowKinds, SportTeams); the background refresh waits for them. */
    @Volatile private var lookupJob: Job? = null

    /** The offline cache (and the stored view) has been read, so [fetchIfNoView] can tell there is nothing. */
    @Volatile private var cacheChecked = false

    /** The feed opened before the cache was read: fetch then if there turns out to be nothing. */
    private var fetchWhenChecked = false

    /** The ranking held back while the list is held, applied by [applyPending]. */
    private var pending: FeedFreshness.Result? = null

    /**
     * The seen stories as they were when this view began (a refresh, the first load, or the feed
     * opening after a long time away): rankings in between use it, so a card you have just looked at
     * doesn't drop below the divider under you ([FeedFreshness]).
     */
    @Volatile private var seenAtView: SeenStories = store.seen.value

    /** Stories fetched while the list was held that the feed didn't have before ([PendingStories.newStories]). */
    private var pendingNew: Set<String> = emptySet()

    /** Set by the feed while the list is scrolled away from the top ([PendingStories.nearTop]). */
    @Volatile var scrolledDown = false

    /** The order on screen when the hold began, hidden cards included (so Undo brings one back). */
    private var heldOrder: List<FeedCluster>? = null

    /**
     * Once the feed is on screen its cards never change under you ([FeedViewLock]): repeated open
     * calls, one background refresh per view, new rankings held behind the "New stories" pill.
     */
    val viewLock = FeedViewLock()

    private var newViewJob: Job? = null

    /**
     * Stories shown in the Top stories card, and as feed cards, in this session ([StoryDedupe.keys]),
     * so a story never moves from one to the other; forgotten with a new view after a long time away.
     */
    private val shownInCard = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    private val shownInFeed = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    /** Repeats [dropLateRepeats] removed since the last ranking, by reason. */
    private val lateDropped = java.util.EnumMap<StoryDedupe.Reason, Int>(StoryDedupe.Reason::class.java)
    @Volatile private var lastDropped: Map<StoryDedupe.Reason, Int> = emptyMap()

    /** The feed showed (the panel opened, the app resumed). Calling it again while shown changes nothing. */
    fun feedShown() {
        newViewJob?.cancel()
        newViewJob = null
        if (!viewLock.shown(SystemClock.elapsedRealtime())) return
        FeedDiagnostics.viewLock = viewLock.diagnostics()
    }

    /**
     * The feed closed ([panelClosed]), or went out of sight with the panel still open (false: the
     * launcher stopped, a story tab). After [FeedViewMemory.KEEP_MS] out of sight the next view is built (what you
     * saw goes below the new stories, held-back stories come in), so it is ready when the feed opens.
     */
    fun feedHidden(panelClosed: Boolean = true) {
        viewLock.hidden(SystemClock.elapsedRealtime())
        FeedDiagnostics.viewLock = viewLock.diagnostics()
        newViewJob?.cancel()
        newViewJob = null
        // Left open underneath (a story tab, the launcher stopped): you come back to the same list.
        if (!panelClosed) return
        newViewJob = scope.launch {
            delay(FeedViewMemory.KEEP_MS + 1_000L)
            if (viewLock.newViewDue(SystemClock.elapsedRealtime())) prepareNewView()
        }
    }

    /** Records what was on screen for a second ([FeedLearning.shown]): Top stories card or feed card. */
    fun noteShown(clusters: List<FeedCluster>) {
        for (c in clusters) {
            val into = if (c.topStories) shownInCard else shownInFeed
            c.items.forEach { item -> into += StoryDedupe.keys(item, FeedImages::knownArticle) }
        }
        trim(shownInCard)
        trim(shownInFeed)
    }

    private fun trim(set: MutableSet<String>) {
        synchronized(set) {
            val over = set.size - SHOWN_MAX
            if (over > 0) set.iterator().let { repeat(over) { _ -> it.next(); it.remove() } }
        }
    }

    /** The next view, built out of sight: seen stories go below the new ones; held-back stories come in. */
    private suspend fun prepareNewView() {
        viewLock.startNewView()
        seenAtView = store.seen.value
        FeedLearning.impressions.newView()
        shownInCard.clear()
        shownInFeed.clear()
        val items = raw
        if (items.isEmpty()) {
            applyPending()
            return
        }
        val ranked = withContext(Dispatchers.Default) { rerank(items) }
        if (!viewLock.onScreen) {
            _state.value = publish(ranked, force = true)
            saveView()
        }
        FeedDiagnostics.viewLock = viewLock.diagnostics()
    }

    /**
     * Stores what the feed shows next ([FeedPrefetch.encodeView]) so a process started fresh shows
     * it at once. Only a view free to show (nothing held back behind the pill).
     */
    private suspend fun saveView() {
        val s = _state.value
        if (pending != null || s.items.isEmpty()) return
        val json = FeedPrefetch.encodeView(s.items, s.seenIds, System.currentTimeMillis())
        withContext(Dispatchers.IO) { store.writeView(json) }
    }

    /** When a story was last opened from the feed ([SystemClock.elapsedRealtime]), or 0. */
    @Volatile private var storyOpenedAt = 0L

    /**
     * Whether the list must keep its order: the user has scrolled down, or opened a story in the
     * last [HOLD_AFTER_STORY_MS]. A held list never reorders under the user; new rankings wait in
     * [pending] behind the "New stories" pill.
     */
    fun isHeld(): Boolean =
        scrolledDown || (storyOpenedAt > 0 && SystemClock.elapsedRealtime() - storyOpenedAt < HOLD_AFTER_STORY_MS)

    /** Called just before a story opens, so the learning nudge it triggers doesn't reorder the list. */
    fun noteStoryOpened() {
        storyOpenedAt = SystemClock.elapsedRealtime()
    }

    /** Forgets the story hold (the feed was reset to the top after a long time away). */
    fun clearStoryHold() {
        storyOpenedAt = 0L
    }

    /**
     * Shows [ranked]: straight away when the list is free to change (or empty), else keeps the
     * current order, drops only what was hidden, muted or switched off, and holds [ranked] back.
     */
    private fun publish(
        result: FeedFreshness.Result,
        base: State = _state.value,
        force: Boolean = false,
        newIds: Set<String> = emptySet(),
    ): State {
        val ranked = result.items
        val current = base.items
        // While the feed is on screen (and for a while after it closes) the list never changes under you.
        val locked = viewLock.locked && current.isNotEmpty()
        if (force || current.isEmpty() || (!isHeld() && !locked)) {
            pending = null
            pendingNew = emptySet()
            heldOrder = null
            return base.copy(items = ranked, newStories = false, seenIds = result.seenIds)
        }
        pending = result
        if (newIds.isNotEmpty()) pendingNew = pendingNew + newIds
        val order = heldOrder ?: current.also { heldOrder = it }
        if (locked) {
            // Nothing on screen moves: only hidden or switched-off cards go; new stories wait behind the pill.
            val held = viewLock.hold(order, ranked, pendingNew, ::visible)
            FeedDiagnostics.viewLock = viewLock.diagnostics()
            return base.copy(items = held.items, newStories = held.newStories)
        }
        val kept = order.filter { visible(it) }
        // Only stories new to the feed count (a re-rank of the same stories reshuffles which cards
        // make the ranker's cut, and those are not new); re-checked on every publish, so a new story
        // since hidden or muted takes the pill away again. Like Discover, the pill is only for a list
        // scrolled down: at the top (held only because a story was just opened) the new cards go in
        // above the list in place, and what was there keeps its order.
        val fresh = PendingStories.hasFresh(ranked, pendingNew, kept)
        return when (PendingStories.arrival(fresh, atTop = !scrolledDown)) {
            PendingStories.Arrival.IN_PLACE -> base.copy(items = insertInPlace(ranked, order, kept), newStories = false)
            PendingStories.Arrival.PILL -> base.copy(items = kept, newStories = true)
            PendingStories.Arrival.NONE -> base.copy(items = kept, newStories = false)
        }
    }

    /**
     * Puts the cards led by the held-back new stories above [kept] (the held [order], hidden cards
     * dropped), keeps them in the held order so later re-ranks don't move them, and forgets them as
     * pending. The rest of the held-back ranking still waits in [pending].
     */
    private fun insertInPlace(ranked: List<FeedCluster>, order: List<FeedCluster>, kept: List<FeedCluster>): List<FeedCluster> {
        val inserted = PendingStories.toInsert(ranked, pendingNew, kept)
        pendingNew = emptySet()
        if (inserted.isEmpty()) return kept
        heldOrder = inserted + order
        return inserted + kept
    }

    /**
     * The list is at the top (the feed calls this while it sits there). If the "New stories" pill is
     * showing, the new stories appear in place and the pill goes, as when they arrive at the top.
     */
    fun onReachedTop() {
        val s = _state.value
        if (!s.newStories) return
        // While the view is locked the pill stays until you tap it.
        if (viewLock.locked) return
        val next = pending
        if (next == null) {
            _state.value = s.copy(newStories = false)
            return
        }
        val order = heldOrder ?: s.items.also { heldOrder = it }
        val kept = order.filter { visible(it) }
        _state.value = s.copy(items = insertInPlace(next.items, order, kept), newStories = false)
    }

    private var muteCache: Pair<List<MutedWord>, (String) -> Boolean>? = null

    /** The muted-words matcher for the current list, built once per change of the list. */
    private fun muteMatcher(): (String) -> Boolean {
        val words = store.mutedWords.value
        muteCache?.let { (w, m) -> if (w === words) return m }
        return MuteWords.matcher(words, System.currentTimeMillis()).also { muteCache = words to it }
    }

    /** The football pill's teams (names and short names) for [MatchReports]; null until first read. */
    @Volatile private var stripTeamNames: List<String>? = null

    private suspend fun readStripTeamNames(): List<String> {
        val prefs = FeedPrefs.get(context)
        return GlanceFootballTeams.decode(
            prefs.smartspaceFootballTeams.get(),
            prefs.smartspaceFootballTeamId.get(),
            prefs.smartspaceFootballLeague.get(),
        ).let { MatchReports.teamNames(it) }
    }

    private class FollowsMemo(val interests: InterestModel, val sources: List<FeedSource>, val teams: List<String>?, val follows: MatchReports.Follows)

    @Volatile private var followsMemo: FollowsMemo? = null

    /**
     * The teams you follow for Settings › Your feed › Match reports ([MatchReports.Follows]), or null
     * when that setting is off (every match report shows). Built once per change of the learning,
     * the sources or the football pill's teams.
     */
    private fun matchFollows(): MatchReports.Follows? = if (store.matchReportsFollowedOnly.value) teamFollows() else null

    /** The teams you follow ([MatchReports.followsOf]), whatever the match-reports setting: also for [SportTeams]. */
    private fun teamFollows(): MatchReports.Follows {
        val interests = store.interests.value
        val sources = store.sources.value
        val teams = stripTeamNames
        followsMemo?.let { m -> if (m.interests === interests && m.sources === sources && m.teams == teams) return m.follows }
        val follows = MatchReports.followsOf(interests, sources, teams.orEmpty(), System.currentTimeMillis())
        followsMemo = FollowsMemo(interests, sources, teams, follows)
        return follows
    }

    /** Whether a card already on screen may stay: not hidden, its source on, its outlet not muted. */
    private fun visible(cluster: FeedCluster): Boolean {
        val lead = cluster.lead
        // The Top stories card turned off (its menu, or Top stories off) goes at once, locked view or not.
        if (cluster.topStories && (!store.topStories.value || store.topStoriesCard.value == TopStories.CardChoice.OFF)) return false
        if (lead.id in store.hidden.value) return false
        if (MuteWords.mutes(muteMatcher(), lead.title, lead.summary)) return false
        val follows = matchFollows()
        if (follows != null && !cluster.topStories && cluster.items.all { MatchReports.hides(it, follows) }) return false
        if (!sourceOn(lead.sourceId)) return false
        return store.weight(FeedStore.publisherKey(lead.publisher)) > 0.0
    }

    /**
     * Whether stories from [sourceId] may show: a source switched on, Top stories while it is on, or
     * one of the related-topic hunt's searches in use ([RelatedHunt]) while Lighter feed is off.
     */
    private fun sourceOn(sourceId: String): Boolean = when {
        TopStories.isPool(sourceId) -> store.topStories.value
        RelatedTopics.isHunt(sourceId) -> huntOn(sourceId)
        else -> store.sources.value.any { it.id == sourceId && it.enabled }
    }

    private fun huntOn(sourceId: String): Boolean = !store.lighterFeed.value && store.relatedHunt().anchors.containsKey(sourceId)

    /** The sources a refresh fetches: those switched on, plus Top stories in the current edition when on. */
    private fun fetchSources(): List<FeedSource> =
        store.sources.value.filter { it.enabled } + if (store.topStories.value) TopStories.sources(store.edition.value) else emptyList()

    /**
     * Shows the held-back ranking. [promoteFresh] (a tap on the "New stories" pill): the cards led
     * by stories fetched while the list was held go to the top and are flagged in
     * [State.freshIds]; otherwise (the feed reset to the top after a long time away) the ranking
     * shows as it is.
     */
    fun applyPending(promoteFresh: Boolean = false) {
        val next = pending
        val newIds = pendingNew
        pending = null
        pendingNew = emptySet()
        heldOrder = null
        if (next != null) {
            val applied = if (promoteFresh) PendingStories.apply(next.items, newIds) else PendingStories.Applied(next.items, emptySet())
            _state.value = _state.value.copy(items = applied.items, newStories = false, freshIds = applied.freshIds, seenIds = next.seenIds - applied.freshIds)
        } else if (_state.value.newStories) {
            _state.value = _state.value.copy(newStories = false)
        }
    }

    /**
     * The feed opened after a long time away ([FeedViewMemory.takeExpired]): a new view, ranked with
     * what you have seen since, at the top. Replaces any held-back ranking.
     */
    fun startNewView() {
        // Usually built already, out of sight, after the feed closed (feedHidden): nothing to do.
        if (!viewLock.locked) return
        // Not built yet (the wait after closing didn't run): build it now, but a ranking that lands
        // once the feed shows is held back rather than swapped in under you (FeedViewLock).
        viewLock.startNewView()
        seenAtView = store.seen.value
        FeedLearning.impressions.newView()
        shownInCard.clear()
        shownInFeed.clear()
        val items = raw
        if (items.isEmpty()) {
            applyPending()
            return
        }
        scope.launch {
            val ranked = withContext(Dispatchers.Default) { rerank(items) }
            _state.value = publish(ranked, force = !viewLock.onScreen)
        }
    }

    /** The highlight on the cards a tap on the pill brought to the top has played. */
    fun clearFresh() {
        if (_state.value.freshIds.isNotEmpty()) _state.value = _state.value.copy(freshIds = emptySet())
    }

    private var stripJob: Job? = null

    /** When the strip was last loaded ([SystemClock.elapsedRealtime]), or 0 before the first load. */
    @Volatile private var stripLoadedAt = 0L

    init {
        // Pictures arriving can reveal a repeat the ranking couldn't see (StoryDedupe, dropLateRepeats).
        scope.launch {
            FeedImages.arrivals.drop(1).collectLatest {
                delay(LATE_DEDUPE_MS)
                dropLateRepeats()
            }
        }
        // The strip first: it is small, and it is what shows at the very top of the feed.
        scope.launch {
            val (time, cached) = withContext(Dispatchers.IO) { store.readStripCache() }
            val now = System.currentTimeMillis()
            // A weather card cached before it carried its own time counts as fetched when the cache was written.
            val usable = (if (now - time in 0..STRIP_CACHE_MAX_MS) stillRelevant(cached, now) else emptyList())
                .map { if (it is StripItem.Weather && it.fetchedAt == 0L) it.copy(fetchedAt = time) else it }
            Log.i(FEED_TAG, "strip: cache ${cached.size} items, ${(now - time) / 1000}s old, showing ${usable.size}")
            if (stripLoadedAt == 0L && _state.value.strip.isEmpty() && usable.isNotEmpty()) {
                _state.value = _state.value.copy(strip = usable)
            }
            // Fresh scores and weather straight away, not only after a pull to refresh. This first
            // load is often in a process the launcher has just bound (after an install or update),
            // where Android may give no location: the weather is then retried when the feed opens
            // (WeatherRules.stripStale), not left until a Refresh.
            refreshStrip()
        }
        scope.launch {
            val (time, cached) = withContext(Dispatchers.IO) { store.readCache() }
            Log.i(FEED_TAG, "stories: cache ${cached.size} items, ${(System.currentTimeMillis() - time) / 1000}s old")
            if (cached.isEmpty()) Log.w(FEED_TAG, "stories: no cached stories, the feed shows nothing until a refresh succeeds")
            if (stripTeamNames == null) stripTeamNames = runCatching { withContext(Dispatchers.IO) { readStripTeamNames() } }.getOrNull()
            if (raw.isEmpty() && cached.isNotEmpty()) {
                raw = cached
                Outlets.noteStories(cached)
                FeedDiagnostics.storiesCount = cached.size
                // The view the background refresh stored, as it was ranked: on screen at once, no
                // clustering first. Ranked again out of sight just after (what you saw since), which
                // keeps the cards in place if the feed is already showing (FeedViewLock).
                val stored = withContext(Dispatchers.IO) {
                    FeedPrefetch.decodeView(store.readView(), cached.associateBy { it.id })
                }
                if (stored != null && _state.value.items.isEmpty()) {
                    FeedDiagnostics.cardsCount = stored.items.size
                    _state.value = publish(FeedFreshness.Result(stored.items, stored.seenIds)).copy(updatedAt = time, loaded = true)
                }
                val ranked = withContext(Dispatchers.Default) { rerank(cached) }
                FeedDiagnostics.cardsCount = ranked.items.size
                _state.value = publish(ranked).copy(updatedAt = time, loaded = true)
            }
            cacheChecked = true
            // Opened before the cache was read, and there was nothing: the one fetch on open.
            if (fetchWhenChecked) {
                fetchWhenChecked = false
                fetchIfNoView()
            }
        }
        // Google refusing a Google News feed shows in the diagnostics header's pictures lines.
        GlanceNet.onRefused = { host, code -> if (GoogleNewsLinks.isGoogleNews("https://$host/")) FeedImages.noteFeedRefused(code) }
        // Pictures and article lookups ask for the edition's language (FeedImages).
        store.edition.onEach {
            FeedImages.acceptLanguage = it.acceptLanguage
            FeedImages.googleNewsParams = it.googleNewsParams
            FeedImages.bingMarket = PictureSources.Bing.market(it.language, it.country)
        }.launchIn(scope)
        // Learning, hidden stories or Top stories changed: re-rank what we have.
        combine(store.interests, store.hidden, store.sources, store.mutedWords, store.topStoriesCard) { _, _, _, _, _ -> }
            .drop(1)
            .onEach {
                val ranked = withContext(Dispatchers.Default) { rerank(raw) }
                _state.value = publish(ranked)
            }
            .launchIn(scope)
        // Match reports: the setting, or the football pill's teams (teams you follow), changed: re-rank.
        store.matchReportsFollowedOnly.drop(1).onEach {
            _state.value = publish(withContext(Dispatchers.Default) { rerank(raw) })
        }.launchIn(scope)
        val prefs = FeedPrefs.get(context)
        combine(prefs.smartspaceFootballTeams.flow, prefs.smartspaceFootballTeamId.flow, prefs.smartspaceFootballLeague.flow) { json, id, league ->
            MatchReports.teamNames(GlanceFootballTeams.decode(json, id, league))
        }.distinctUntilChanged().onEach { names ->
            val changed = stripTeamNames != null && stripTeamNames != names
            stripTeamNames = names
            if (changed && raw.isNotEmpty() && store.matchReportsFollowedOnly.value) {
                _state.value = publish(withContext(Dispatchers.Default) { rerank(raw) })
            }
        }.launchIn(scope)
        // Lighter feed switched: the related-topic hunt's stories go (or come back).
        store.lighterFeed.drop(1).onEach {
            _state.value = publish(withContext(Dispatchers.Default) { rerank(raw) })
        }.launchIn(scope)
        // Top stories in your feed switched: the same stories, ranked again.
        store.topStoriesFeed.drop(1).onEach {
            _state.value = publish(withContext(Dispatchers.Default) { rerank(raw) })
        }.launchIn(scope)
        // Sources changed in settings (or added from your reading): fetched in the background, not
        // when the feed next opens; while it shows, that waits until it doesn't (FeedPrefetch).
        store.sources.drop(1).onEach { FeedPrefetchJob.soon(context) }.launchIn(scope)
        // Top stories switched on fetches them in the background; switched off, their stories go at once.
        store.topStories.drop(1).onEach { on ->
            if (on) {
                FeedPrefetchJob.soon(context)
            } else {
                _state.value = publish(withContext(Dispatchers.Default) { rerank(raw) })
            }
        }.launchIn(scope)
        // Strip cards switched on or off: load the strip again now (cheap), not on the next full refresh.
        store.strip.drop(1).onEach {
            stripJob?.cancel()
            refreshStrip(force = true)
        }.launchIn(scope)
    }

    /** Cached pills that still make sense: a match is shown until 6 h after kick-off. */
    private fun stillRelevant(items: List<StripItem>, now: Long): List<StripItem> {
        val settings = store.strip.value
        return items.filter { item ->
            when (item) {
                is StripItem.Football -> settings.football && now - item.kickOff <= 6 * 60 * 60_000L
                is StripItem.F1 -> settings.f1
                is StripItem.Weather -> settings.weather
            }
        }
    }

    /**
     * Clustering compares every pair of stories, so this runs off the main thread. Then what you have
     * seen goes below what you haven't ([FeedFreshness], with the seen state of this view).
     */
    private fun rerank(fetched: List<FeedItem>): FeedFreshness.Result {
        // Google News stories without a picture borrow one (and the publisher's link) from a
        // publisher-feed story with the same headline, before any network (GoogleNewsLinks.borrow).
        val items = GoogleNewsLinks.borrow(fetched)
        val borrowed = items.indices.count { i -> fetched[i].imageUrl == null && items[i].imageUrl != null }
        val enabled = store.sources.value.filter { it.enabled }.mapTo(HashSet()) { it.id }
        val top = store.topStories.value
        val now = System.currentTimeMillis()
        // Settings › Your feed › Muted words: a story whose title or summary has one never shows.
        val muted = MuteWords.matcher(store.mutedWords.value, now)
        // The related-topic hunt's searches in use (none with Lighter feed on).
        val hunts = if (store.lighterFeed.value) emptyMap() else store.relatedHunt().anchors
        // A general sport topic ("Football", "F1") gives general news: a club's story of a team you don't follow stays out of it (SportTeams).
        val lanes = SportTeams.lanes(store.sources.value, store.followKindCache.value, store.followKindOverrides.value)
        val looked = store.sportTeams.value
        val teams = SportTeams.withSeed(looked)
        val teamFilter = if (lanes.isEmpty()) null else SportTeams.Filter(lanes, teams, teamFollows(), SportTeams.followedTeamIds(store.topicKinds()))
        var teamHidden = 0
        val shown = items.filter {
            (it.sourceId in enabled || (top && TopStories.isPool(it.sourceId)) || it.sourceId in hunts) && !MuteWords.mutes(muted, it.title, it.summary) &&
                !(teamFilter != null && teamFilter.hides(it)).also { hidden -> if (hidden) teamHidden++ }
        }
        FeedDiagnostics.sportTeams = SportTeams.summary(teamHidden, lanes.size, looked)
        // Generic news gives way as the feed learns you (LearningMaturity), but never goes: the Top
        // stories card on automatic shrinks and moves down (and stays); top stories in the feed that
        // match nothing you read count for less, yet keep one card in ten; exploring spreads out a little.
        val maturity = store.maturity(now)
        val choice = store.topStoriesCard.value
        val plan = TopStories.cardPlan(choice, maturity.progress)
        val genericWeight = TopStories.genericWeight(maturity.progress)
        val cards = FeedRanker.rank(
            shown,
            // Only the related searches' stories are adjacent; interest searches rank as your own.
            store.interests.value.scorer(now, maturityProgress = maturity.progress, graph = store.relatedGraph(), hunts = hunts.filterKeys(RelatedTopics::isRelated)),
            store.hidden.value,
            now,
            topStoriesCard = top && plan.show,
            topStoriesInFeed = top && store.topStoriesFeed.value,
            cardHeadlines = plan.headlines,
            cardPosition = plan.position,
            genericWeight = genericWeight,
            // A story you saw as a feed card this session never moves into the Top stories card.
            cardAvoid = cardAvoid(),
        )
        // Settings › Your feed › Match reports: a card of only match reports of teams you don't follow goes (MatchReports).
        val follows = matchFollows()
        val filtered = if (follows == null) cards else MatchReports.filter(cards, follows, TopStories.CARD_MIN).also {
            FeedDiagnostics.matchReportsHidden = it.hiddenStories
            FeedDiagnostics.matchReportCardsHidden = it.hiddenCards
        }.cards
        if (follows == null) {
            FeedDiagnostics.matchReportsHidden = -2
            FeedDiagnostics.matchReportCardsHidden = -2
        }
        // One story shows once: a repeat (same publisher article, Google News story, same or near-identical
        // headline) on a later card goes, and a story seen in the Top stories card never comes back as a feed card (StoryDedupe).
        val deduped = StoryDedupe.dedupe(
            filtered, TopStories.CARD_MIN, FeedImages::knownArticle,
            shownInCard = synchronized(shownInCard) { HashSet(shownInCard) }, picture = FeedImages::knownPicture,
        )
        val ranked = deduped.cards
        noteDedupes(deduped.dropped)
        FeedImages.noteShown(ranked.filter { !it.topStories }.map { it.lead }, borrowed)
        // The Top stories card isn't a story you've seen or not: it keeps its place among the new cards.
        val card = ranked.firstOrNull { it.topStories }
        noteMix(ranked, maturity, choice, plan, genericWeight)
        return TopStories.place(FeedFreshness.order(if (card == null) ranked else ranked - card, seenAtView), card, plan.position)
    }

    /** Stories the Top stories card must not take: those shown as feed cards this session. */
    private fun cardAvoid(): (FeedItem) -> Boolean {
        val feed = synchronized(shownInFeed) { HashSet(shownInFeed) }
        if (feed.isEmpty()) return { false }
        return { item -> StoryDedupe.keys(item, FeedImages::knownArticle).any { it in feed } }
    }

    /**
     * Pictures arrived (a Google News copy's lookup also learns its publisher URL): the cards showing
     * are checked for repeats again, since a Google News copy of a story from your own feed often
     * carries a different headline and is only recognised by its article or picture once known. A
     * repeat goes from the list like a hidden card, in place; nothing else moves.
     */
    private suspend fun dropLateRepeats() {
        val before = _state.value
        if (before.items.isEmpty()) return
        val result = withContext(Dispatchers.Default) {
            StoryDedupe.dedupe(before.items, TopStories.CARD_MIN, FeedImages::knownArticle, picture = FeedImages::knownPicture)
        }
        if (result.cards == before.items || _state.value !== before) return
        val after = HashMap<FeedCluster, FeedCluster?>()
        before.items.forEachIndexed { i, c -> after[c] = result.byInput[i] }
        heldOrder = heldOrder?.mapNotNull { c -> if (c in after) after[c] else c }
        _state.value = before.copy(items = result.cards)
        synchronized(lateDropped) { result.dropped.forEach { (r, n) -> lateDropped[r] = (lateDropped[r] ?: 0) + n } }
        noteDedupes(null)
        Log.i(FEED_TAG, "dedupe: ${before.items.size - result.cards.size} cards went as repeats after pictures arrived (${result.dropped})")
    }

    /** Settings › About › Copy feed diagnostics: repeats removed by the last ranking, by reason ([dropped] null: unchanged). */
    private fun noteDedupes(dropped: Map<StoryDedupe.Reason, Int>?) {
        if (dropped != null) {
            lastDropped = dropped
            synchronized(lateDropped) { lateDropped.clear() }
        }
        val late = synchronized(lateDropped) { HashMap(lateDropped) }
        val events = FeedRanker.lastEventDedupes
        fun partsOf(m: Map<StoryDedupe.Reason, Int>) = StoryDedupe.Reason.entries.mapNotNull { r -> m[r]?.takeIf { it > 0 }?.let { "${r.label} $it" } }
        val parts = partsOf(lastDropped) + listOfNotNull(events.takeIf { it > 0 }?.let { "same event $it cards" })
        val lateParts = partsOf(late)
        FeedDiagnostics.dedupes = "duplicates removed (last ranking): " + (if (parts.isEmpty()) "none" else parts.joinToString(", ")) +
            (if (lateParts.isEmpty()) "" else "; after pictures arrived: " + lateParts.joinToString(", "))
    }

    /** Settings › About › Copy feed diagnostics: how much of the feed is generic, exploring, related. */
    private fun noteMix(
        ranked: List<FeedCluster>,
        maturity: dev.dawnofwar911.enhancedfeed.learning.LearningMaturity.Reading,
        choice: TopStories.CardChoice,
        plan: TopStories.CardPlan,
        genericWeight: Double,
    ) {
        val first = ranked.take(GENERIC_WINDOW)
        val generic = first.count { c -> c.topStories || c.items.all { TopStories.isPool(it.sourceId) } }
        FeedDiagnostics.maturity = "learning maturity: ${"%.2f".format(java.util.Locale.US, maturity.score)} " +
            "(${maturity.stage.name.lowercase()}; ${maturity.strongInterests} strong interests, ${maturity.historyDays} days of history)"
        FeedDiagnostics.genericShare = "generic share: ${if (first.isEmpty()) 0 else generic * 100 / first.size}% of the first ${first.size} cards " +
            "(Top stories card: ${choice.key}, ${ranked.firstOrNull { it.topStories }?.let { "shown, ${it.items.size} headlines at ${plan.position}" } ?: "not shown"}; " +
            "generic weight ×${"%.2f".format(java.util.Locale.US, genericWeight)}; " +
            "top stories as feed cards: ${first.count { c -> !c.topStories && c.items.all { TopStories.isPool(it.sourceId) } }})"
        val explored = ranked.filter { it.exploring != null }
        FeedDiagnostics.exploration = "exploring: ${explored.size} cards (${explored.count { it.related != null }} adjacent, " +
            "${explored.count { it.related == null }} new for you)"
    }

    /**
     * The feed opened. It shows what is stored and fetches nothing, unless nothing is stored at all
     * (the first run, the cache cleared, every fetch so far failed): then it fetches once, shown as
     * it lands. Stories otherwise come from the background refresh ([prefetch]) or a pull.
     */
    fun fetchIfNoView() {
        if (!cacheChecked) {
            fetchWhenChecked = true
            return
        }
        if (raw.isNotEmpty() || refreshJob?.isActive == true) return
        startRefresh(userInitiated = false, showNow = true)
    }

    /**
     * The background refresh ([FeedPrefetchJob]): fetches, ranks and stores the next view, and gets
     * the top cards' pictures ready. Never while the feed is on screen; one landing after it opened
     * waits behind the "New stories" pill. Returns one line for the diagnostics.
     */
    suspend fun prefetch(): String {
        val job = withContext(Dispatchers.Main) {
            // The cache first, so what is new to the feed is counted against it.
            var waited = 0
            while (!cacheChecked && waited < 50) {
                delay(100)
                waited++
            }
            if (viewLock.onScreen) return@withContext null
            // Closed long enough for a new view: build it first, so the fetch lands in it unheld.
            if (viewLock.newViewDue(SystemClock.elapsedRealtime())) prepareNewView()
            val decision = viewLock.refresh(user = false, inFlight = refreshJob?.isActive == true)
            FeedDiagnostics.viewLock = viewLock.diagnostics()
            if (decision == FeedViewLock.Refresh.START) startRefresh(userInitiated = false, silent = true)
            refreshJob
        } ?: return SKIPPED_ON_SCREEN
        job.join()
        // The lookups the fetch started run before the job ends (Android may stop the process once it
        // does): follow kinds and the clubs in sport topics' headlines, paced and limited as ever.
        val clubNames = store.sportTeams.value.names.size
        withTimeoutOrNull(FeedPrefetch.LOOKUP_WAIT_MS) { lookupJob?.join() }
        val looked = store.sportTeams.value.names.size - clubNames
        val result = FeedDiagnostics.lastRefreshResult.removePrefix("(background) ").removePrefix("(pull) ") +
            if (looked > 0) "; $looked team names looked up" else ""
        if (store.lighterFeed.value) return result
        // The top cards' pictures, so they show at once (Coil's caches). Google lookups keep their lanes' limits.
        val s = _state.value
        val leads = s.items.filter { !it.topStories }.take(FeedPrefetch.WARM_CARDS).map { it.lead }
        val ready = FeedImages.warm(context, leads)
        FeedImages.persist(context)
        return "$result; pictures ready ${ready}/${leads.size}"
    }

    /**
     * [userInitiated]: pull to refresh or the Refresh menu item, which always shows the result (one
     * already running is joined, and shows its result when it lands).
     */
    fun refresh(userInitiated: Boolean = true) {
        val decision = viewLock.refresh(user = userInitiated, inFlight = refreshJob?.isActive == true)
        FeedDiagnostics.viewLock = viewLock.diagnostics()
        // A pull joining the background refresh (which shows no progress): the pull's spinner stays until it lands.
        if (userInitiated && decision == FeedViewLock.Refresh.COALESCE) _state.value = _state.value.copy(refreshing = true)
        if (decision != FeedViewLock.Refresh.START) return
        startRefresh(userInitiated)
    }

    /**
     * [showNow]: the result shows as it lands (the first fetch, nothing on screen to keep); [silent]:
     * the background refresh, which shows no progress (a feed opened meanwhile doesn't spin) and,
     * out of sight in a new view, puts the result straight in.
     */
    private fun startRefresh(userInitiated: Boolean, showNow: Boolean = false, silent: Boolean = false) {
        if (refreshJob?.isActive == true) return
        viewLock.userWaiting = false
        // Pulled to refresh: cards laid out as text whose pictures have since arrived take them now.
        if (userInitiated) FeedImages.reapplyPictures()
        if (!silent) _state.value = _state.value.copy(refreshing = true)
        refreshJob = scope.launch {
            val stripLoad = async { runCatching { FeedStrip.load(context, store.strip.value, previousWeather = shownWeather()) }.getOrNull() }
            val enabledSources = fetchSources()
            val failures = java.util.concurrent.ConcurrentHashMap<String, String>()
            val failedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            // A pull to refresh asks the sources again unless they answered in the last minute (the
            // 10-minute reuse made a pull soon after the last one return exactly the same stories).
            val maxAge = if (userInitiated) USER_REFRESH_MAX_AGE_MS else SOURCE_MAX_AGE_MS
            // Related topics and interests the feed is short of (RelatedHunt): a few Google News
            // searches, rate limited (6 h), none with Lighter feed on.
            val huntSources = runCatching { huntSources() }.getOrDefault(emptyList())
            val fetched = coroutineScope {
                val hunted = async { fetchAll(huntSources, failures, failedIds, RelatedTopics.CACHE_MS) }
                fetchAll(enabledSources, failures, failedIds, maxAge) + hunted.await()
            }
            // Top stories and the hunt's searches aren't in the sources list, so the health check doesn't track them.
            fun tracked(id: String) = !TopStories.isPool(id) && !RelatedTopics.isHunt(id)
            store.noteFetch(enabledSources.map { it.id }.filter(::tracked), failedIds.filter(::tracked))
            val strip = stripLoad.await()?.let { acceptStrip(it) }
            noteRefresh(enabledSources.size, fetched.size, failures, userInitiated)
            if (fetched.isNotEmpty()) FeedPrefetchJob.noteFetched(context)
            val newIds = if (fetched.isNotEmpty()) PendingStories.newStories(raw, fetched) else emptySet()
            // A refresh is a new view: what you have seen and opened so far goes down or out.
            seenAtView = store.seen.value
            if (userInitiated) FeedLearning.impressions.newView()
            if (fetched.isNotEmpty()) {
                raw = fetched
                // Websites carrying several outlets (BBC News and BBC Sport), for outlet-level mutes.
                Outlets.noteStories(fetched)
                withContext(Dispatchers.IO) { store.writeCache(fetched) }
            }
            val ranked = withContext(Dispatchers.Default) { rerank(raw) }
            FeedDiagnostics.cardsCount = ranked.items.size
            Log.i(FEED_TAG, "refresh: ${newIds.size} stories new to the feed, ${ranked.freshCount} cards not seen yet, ${ranked.seenIds.size} seen")
            // A pull made while this refresh ran joined it: it shows the result like its own. Out of
            // sight with no view in progress (the background refresh), the result is the next view.
            val shownNow = userInitiated || showNow || viewLock.userWaiting || (silent && !viewLock.locked && !viewLock.onScreen)
            viewLock.userWaiting = false
            _state.value = publish(ranked, force = shownNow, newIds = newIds).copy(
                strip = strip ?: _state.value.strip,
                refreshing = false,
                error = fetched.isEmpty() && (store.sources.value.any { it.enabled } || store.topStories.value),
                updatedAt = if (fetched.isNotEmpty()) System.currentTimeMillis() else _state.value.updatedAt,
                loaded = true,
            )
            if (fetched.isNotEmpty() && !viewLock.onScreen) saveView()
            // From your reading (ReadingAdds): only after a refresh, never on its own.
            if (fetched.isNotEmpty()) scope.launch(Dispatchers.IO) { ReadingAddsRunner.afterRefresh(context, store) }
            // What kind each followed topic is (FollowKinds): any name not looked up yet, once, then kept;
            // then the names in sport topics' headlines not looked up yet (SportTeams).
            if (fetched.isNotEmpty()) {
                val teamNames = teamCandidates(fetched)
                lookupJob = scope.launch(Dispatchers.IO) {
                    val clubs = store.sportTeams.value.clubs
                    FollowKindsRunner.run(context, store, FollowKinds.Trigger.REFRESH, teamNames)
                    if (store.sportTeams.value.clubs != clubs) withContext(Dispatchers.Main) { rerankOutOfSight() }
                }
            }
        }
    }

    /** The names in the sport topics' [fetched] headlines still to look up ([SportTeams.candidates]). */
    private fun teamCandidates(fetched: List<FeedItem>): List<String> {
        val lanes = SportTeams.lanes(store.sources.value, store.followKindCache.value, store.followKindOverrides.value)
        if (lanes.isEmpty()) return emptyList()
        return SportTeams.candidates(fetched.filter { it.sourceId in lanes }, SportTeams.withSeed(store.sportTeams.value))
    }

    /**
     * Newly known clubs ([SportTeams]) apply at once only out of sight: with the feed closed and no
     * view held, the stored view is ranked again; otherwise they wait for the next ranking, so
     * nothing on screen changes.
     */
    private suspend fun rerankOutOfSight() {
        if (viewLock.onScreen || viewLock.locked || raw.isEmpty()) return
        val ranked = withContext(Dispatchers.Default) { rerank(raw) }
        if (viewLock.onScreen || viewLock.locked) return
        _state.value = publish(ranked, force = true)
        saveView()
    }

    /**
     * Only the strip (live scores, weather), cheap: every page is cached for a couple of minutes.
     * Runs on its own, whatever the stories' age, so the pills never wait for a story refresh.
     * [force] loads even if a load finished less than [STRIP_FRESH_MS] ago.
     */
    fun refreshStrip(force: Boolean = true) {
        if (stripJob?.isActive == true) {
            // A forced load (location just allowed, cards switched) runs again once this one ends,
            // instead of being dropped.
            if (force) stripAgain = true
            return
        }
        // During a live match a strip older than Glance's live reuse window (10 s) is reloaded at once.
        val fresh = if (FeedStrip.liveWindow) GlanceFootball.LIVE_MAX_AGE_MS else STRIP_FRESH_MS
        // A strip that should show the weather but doesn't is tried again after WeatherRules.RETRY_MS.
        val stale = WeatherRules.stripStale(
            force = force,
            loadedAt = stripLoadedAt,
            now = SystemClock.elapsedRealtime(),
            freshMs = fresh,
            weatherOn = store.strip.value.weather,
            weatherLive = FeedStrip.weatherLive,
        )
        if (!stale) return
        stripAgain = false
        stripJob = scope.launch {
            val started = SystemClock.elapsedRealtime()
            val strip = try {
                FeedStrip.load(context, store.strip.value, previousWeather = shownWeather())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(FEED_TAG, "strip: load failed", e)
                null
            }
            Log.i(FEED_TAG, "strip: loaded ${strip?.size ?: -1} items in ${SystemClock.elapsedRealtime() - started}ms")
            val accepted = strip?.let { acceptStrip(it) }
            if (accepted != null) {
                FeedDiagnostics.stripCount = accepted.size
                _state.value = _state.value.copy(strip = accepted)
            }
        }.also { job ->
            job.invokeOnCompletion { cause ->
                if (cause == null && stripAgain) scope.launch { refreshStrip(force = true) }
            }
        }
    }

    /** Set when a forced strip load was asked for while one was running. */
    @Volatile private var stripAgain = false

    /** The weather card on screen now, kept by the next load if that can't get the weather. */
    private fun shownWeather(): StripItem.Weather? = _state.value.strip.filterIsInstance<StripItem.Weather>().firstOrNull()

    /**
     * The strip if it is older than [STRIP_FRESH_MS] (10 s during a live match), or has no fresh
     * weather and is older than [WeatherRules.RETRY_MS]: called whenever the feed opens, comes back
     * or changes screen.
     */
    fun refreshStripIfStale() = refreshStrip(force = false)

    /**
     * How long the on-screen timer waits before the next strip refresh: Enhanced Glance's live
     * poll (25 s) while a followed match is in its live window, else [normalMs], cut short so the
     * window is caught when it opens (5 min before kick-off). Only the feed's own on-screen timers
     * call this; nothing refreshes off screen.
     */
    fun stripRefreshDelayMs(normalMs: Long, now: Long = System.currentTimeMillis()): Long {
        if (FeedStrip.liveWindow && store.strip.value.football) return GlanceFootball.LIVE_POLL_MS
        val opens = FeedStrip.nextLiveWindowAt?.takeIf { store.strip.value.football } ?: return normalMs
        return (opens - now).coerceIn(1_000L, normalMs)
    }

    /**
     * Takes a freshly loaded strip: saved for the next start, and shown. An empty load while cards
     * are switched on usually means no network; the pills already shown stay (minus finished
     * matches) instead of disappearing.
     */
    private suspend fun acceptStrip(loaded: List<StripItem>): List<StripItem> {
        stripLoadedAt = SystemClock.elapsedRealtime()
        val settings = store.strip.value
        val anyOn = settings.football || settings.f1 || settings.weather
        if (loaded.isEmpty() && anyOn && _state.value.strip.isNotEmpty()) {
            return stillRelevant(_state.value.strip, System.currentTimeMillis())
        }
        withContext(Dispatchers.IO) { store.writeStripCache(loaded) }
        return loaded
    }

    /**
     * The related-topic hunt's searches for this refresh ([RelatedHunt.plan]), saved with what will
     * reach the network, for "Why this story?" and the diagnostics.
     */
    private fun huntSources(): List<FeedSource> {
        val now = System.currentTimeMillis()
        val budget = RelatedHunt.budget(context, store)
        val graphSize = store.relatedGraph().size
        if (budget.total == 0) {
            FeedDiagnostics.related = "related searches: none (Lighter feed on); graph $graphSize links"
            return emptyList()
        }
        val state = RelatedHunt.plan(store, raw, budget, now)
        val sources = state.queries.map { RelatedHunt.source(it, store.edition.value) }
        val network = RelatedHunt.networkCount(context, sources, now)
        store.saveRelatedHunt(state.copy(lastRun = sources.size, lastNetwork = network, lastRunAt = now))
        val related = state.queries.count { it.kind == RelatedTopics.Kind.RELATED }
        FeedDiagnostics.related = "related searches: $related related + ${sources.size - related} interest " +
            "($network from the network, the rest cached up to 6 h; budget ${budget.related}+${budget.volume}); graph $graphSize links"
        return sources
    }

    private suspend fun fetchAll(
        sources: List<FeedSource>,
        failures: MutableMap<String, String>,
        failedIds: MutableSet<String>,
        maxAgeMs: Long,
    ): List<FeedItem> = coroutineScope {
        val gate = Semaphore(4)
        sources.map { source ->
            async { gate.withPermit { fetch(source, failures, failedIds, maxAgeMs) } }
        }.awaitAll().flatten()
    }

    /** One FoldFeed line per refresh, and the reason when it brought no stories. */
    private fun noteRefresh(sources: Int, stories: Int, failures: Map<String, String>, userInitiated: Boolean) {
        val now = System.currentTimeMillis()
        FeedDiagnostics.lastRefreshAt = now
        val failed = if (failures.isEmpty()) "" else " ${failures.size} failed: " + failures.entries.take(8).joinToString { "${it.key} (${it.value})" }
        val result = when {
            sources == 0 -> "0 stories: no feed sources are switched on (Settings > Your feed)"
            stories == 0 && failures.isNotEmpty() && failures.values.all { isNetworkError(it) } -> "0 stories: network error, all $sources sources failed;$failed"
            stories == 0 && failures.values.any { isParseError(it) } -> "0 stories: parse error;$failed"
            stories == 0 -> "0 stories from $sources sources;$failed"
            else -> "$stories stories from $sources sources;$failed"
        }
        FeedDiagnostics.lastRefreshResult = "(${if (userInitiated) "pull" else "background"}) $result"
        FeedDiagnostics.storiesCount = stories
        if (stories == 0) {
            Log.w(FEED_TAG, "refresh: $result")
            FeedDiagnostics.error("refresh: $result")
        } else {
            Log.i(FEED_TAG, "refresh: $result")
        }
    }

    private fun isNetworkError(name: String) = name.contains("UnknownHost") || name.contains("Timeout") ||
        name.contains("Connect") || name.contains("SSL") || name.contains("Socket") || name.contains("IOException") ||
        name.contains("HTTP")

    private fun isParseError(name: String) = name.contains("Parse") || name.contains("XmlPull") || name.contains("Json") ||
        name.contains("NumberFormat")

    private suspend fun fetch(source: FeedSource, failures: MutableMap<String, String>, failedIds: MutableSet<String>, maxAgeMs: Long): List<FeedItem> = try {
        val xml = GlanceNet.get(context, source.url, maxAgeMs = maxAgeMs)
        val parsed = withContext(Dispatchers.Default) { FeedParser.parse(xml) }
        val now = System.currentTimeMillis()
        parsed.items.map { e -> toItem(source, parsed, e, now) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(FEED_TAG, "source ${source.title} failed: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
        failures[source.title] = e.javaClass.simpleName
        failedIds += source.id
        emptyList()
    }

    private fun toItem(source: FeedSource, parsed: FeedParser.Parsed, e: FeedParser.Entry, now: Long): FeedItem {
        val google = source.kind == FeedSource.Kind.GOOGLE_NEWS
        var title = e.title
        val publisher = when {
            google && !e.sourceName.isNullOrBlank() -> e.sourceName
            else -> source.title.substringBefore(" · ").ifBlank { parsed.title ?: source.title }
        }
        // Google News appends " - Outlet" to every headline.
        if (google && title.endsWith(" - $publisher")) title = title.removeSuffix(" - $publisher").trim()
        return FeedItem(
            id = FeedParser.stableId(e.link),
            sourceId = source.id,
            topic = source.topic,
            title = title,
            link = e.link,
            publisher = publisher,
            publisherSite = if (google) e.sourceUrl ?: source.siteUrl else source.siteUrl ?: parsed.siteUrl,
            // A story without a date counts as an hour old.
            publishedAt = e.publishedAt?.coerceAtMost(now) ?: (now - 3_600_000L),
            imageUrl = e.imageUrl,
            imageWidth = e.imageWidth,
            fromGoogleNews = google,
            // A Google News description is only the headline and the outlet again.
            summary = if (google) null else e.summary?.takeUnless { similar(it, title) },
            // Story menu Translate: the language the feed (or Google News edition) says it's in.
            language = StoryLanguage.feedLanguage(source.url, parsed.language),
        )
    }

    /** True when a snippet only repeats the headline. */
    private fun similar(summary: String, title: String): Boolean {
        val a = summary.lowercase().filter { it.isLetterOrDigit() }
        val b = title.lowercase().filter { it.isLetterOrDigit() }
        return b.isNotEmpty() && (a.startsWith(b.take(40)) && a.length < b.length + 40 || a == b)
    }

    companion object {
        private const val TAG = "FeedRepository"
        private const val FEED_TAG = FeedDiagnostics.FEED_TAG

        /** A strip loaded this recently isn't loaded again when the feed opens. */
        const val STRIP_FRESH_MS = 2 * 60_000L

        /** A cached strip older than this isn't shown at all (scores and weather would mislead). */
        const val STRIP_CACHE_MAX_MS = 12 * 60 * 60_000L

        /** [prefetch]'s answer when the feed turned out to be on screen. */
        const val SKIPPED_ON_SCREEN = "skipped: feed on screen"

        /** At most this many story keys remembered per kind as shown this session. */
        private const val SHOWN_MAX = 3_000

        /** Pictures that arrive together are checked for repeats once, this long after the last ([dropLateRepeats]). */
        private const val LATE_DEDUPE_MS = 1_500L

        /** The diagnostics' generic share counts the first this many cards. */
        private const val GENERIC_WINDOW = 20

        /** A source fetched this recently is read from the cache by a background refresh. */
        const val SOURCE_MAX_AGE_MS = 10 * 60_000L

        /** ...and by a pull to refresh (asked again after a minute, so a pull brings what is new). */
        const val USER_REFRESH_MAX_AGE_MS = 60_000L

        /** After opening a story the list keeps its order this long. */
        const val HOLD_AFTER_STORY_MS = 30 * 60_000L

        @Volatile private var instance: FeedRepository? = null

        fun get(context: Context): FeedRepository = instance ?: synchronized(this) {
            instance ?: FeedRepository(context.applicationContext).also { instance = it }
        }

        /** Fetches and parses a feed URL for the "Add a feed" box. Throws when it isn't a readable feed. */
        suspend fun validate(context: Context, url: String): FeedParser.Parsed {
            val xml = GlanceNet.get(context, url, maxAgeMs = 0L, diskCache = false, staleOk = false)
            val parsed = withContext(Dispatchers.Default) { FeedParser.parse(xml) }
            if (parsed.items.isEmpty()) throw IllegalArgumentException("No stories in this feed")
            return parsed
        }
    }
}
