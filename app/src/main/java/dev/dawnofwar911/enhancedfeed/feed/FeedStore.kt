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
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.dawnofwar911.enhancedfeed.blur.EffectiveGlass
import dev.dawnofwar911.enhancedfeed.learning.InterestCodec
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestMigration
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.LearningMaturity
import dev.dawnofwar911.enhancedfeed.learning.ReadingDays
import dev.dawnofwar911.enhancedfeed.learning.RelatedGraph
import dev.dawnofwar911.enhancedfeed.learning.RelatedTopics
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fold Launcher: everything the feed keeps on the device, in one small SharedPreferences file
 * ("fold_feed") plus the cached stories in filesDir. Nothing leaves the phone: the learning is
 * feed learning v2's interest model ([InterestModel], docs/LEARNING.md) under "learning_v2"; v1's
 * "weights" key is read once to migrate and then left as it was.
 *
 * Shared by the launcher (the -1 screen) and the settings screen, which run in one process, so
 * changes made in settings reach the feed through the flows here.
 */
class FeedStore private constructor(private val context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Which defaults this install lives with ([DefaultsGen]), decided before anything below reads
     * or writes a setting: an install that already had feed data keeps the old defaults; a new one
     * starts cold (docs/LEARNING.md, "Cold start"). Stored on first read.
     */
    val defaultsGen: DefaultsGen = loadDefaultsGen()

    private fun loadDefaultsGen(): DefaultsGen {
        val stored = if (prefs.contains(KEY_DEFAULTS_GEN)) prefs.getInt(KEY_DEFAULTS_GEN, 0) else null
        val gen = DefaultsGen.decide(stored, hadFeedData = EXISTING_MARKERS.any { prefs.contains(it) })
        if (stored == null) {
            prefs.edit {
                putInt(KEY_DEFAULTS_GEN, gen.value)
                // A new install's learning starts now: its maturity (LearningMaturity) counts from here.
                if (gen == DefaultsGen.NEUTRAL) putLong(KEY_LEARNING_SINCE, System.currentTimeMillis())
            }
        }
        return gen
    }

    /**
     * When the learning started (a new install, or Reset all learning), for how well the feed knows
     * you ([LearningMaturity], [maturity]); 0 on an install from before cold start.
     */
    fun learningSince(): Long = prefs.getLong(KEY_LEARNING_SINCE, 0L)

    private val _edition = MutableStateFlow(loadEdition())

    /** Settings › Your feed › Edition: the Google News edition and the region's built-ins. */
    val edition: StateFlow<Edition> = _edition.asStateFlow()

    private val _topStories = MutableStateFlow(loadNewInstallSwitch(KEY_TOP_STORIES))

    /**
     * Settings › Your feed › Topics › Top stories ([TopStories]): Google News headlines as the
     * exploration pool. On for a new install; off on an install from before it, until switched on.
     */
    val topStories: StateFlow<Boolean> = _topStories.asStateFlow()

    private val _topStoriesFeed = MutableStateFlow(prefs.getBoolean(KEY_TOP_STORIES_FEED, defaultsGen == DefaultsGen.NEUTRAL))

    /**
     * Settings › Your feed › Topics › Top stories in your feed: top stories rank as ordinary cards
     * instead of only exploring. On for a new install (its first feed is the edition's headlines and
     * sections); off on an install from before it.
     */
    val topStoriesFeed: StateFlow<Boolean> = _topStoriesFeed.asStateFlow()

    fun setTopStoriesFeed(on: Boolean) {
        prefs.edit { putBoolean(KEY_TOP_STORIES_FEED, on) }
        _topStoriesFeed.value = on
    }

    private val _topStoriesCard = MutableStateFlow(loadCardChoice())

    /**
     * Settings › Your feed › Topics › Top stories card: the biggest headlines in one card near the
     * top. [TopStories.CardChoice.AUTO] (the default) follows the learning: full while the feed is
     * cold, shorter and lower as it learns, kept as a compact card once it knows you (never hidden,
     * since January 2027; [TopStories.cardPlan]); On and Off are your own choice, which always wins.
     */
    val topStoriesCard: StateFlow<TopStories.CardChoice> = _topStoriesCard.asStateFlow()

    /**
     * The card choice, stored as "top_stories_card_choice". An install from before it had only the
     * on/off switch ("top_stories_card", saved on first read): on becomes automatic, off stays off
     * ([TopStories.CardChoice.migrate]). Saved on first read.
     */
    private fun loadCardChoice(): TopStories.CardChoice {
        TopStories.CardChoice.fromKey(prefs.getString(KEY_TOP_STORIES_CARD_CHOICE, null))?.let { return it }
        val old = if (prefs.contains(KEY_TOP_STORIES_CARD)) prefs.getBoolean(KEY_TOP_STORIES_CARD, true) else null
        val choice = TopStories.CardChoice.migrate(old)
        prefs.edit { putString(KEY_TOP_STORIES_CARD_CHOICE, choice.key) }
        return choice
    }

    /**
     * A switch that is on for a new install and off for an install that already had its sources
     * before the switch existed (so an update changes nothing). Saved on first read.
     */
    private fun loadNewInstallSwitch(key: String): Boolean {
        if (prefs.contains(key)) return prefs.getBoolean(key, false)
        val on = !prefs.contains(KEY_SOURCES)
        prefs.edit { putBoolean(key, on) }
        return on
    }

    fun setTopStories(on: Boolean) {
        prefs.edit { putBoolean(KEY_TOP_STORIES, on) }
        _topStories.value = on
    }

    /** Your own choice for the Top stories card (on or off), which wins over the automatic one. */
    fun setTopStoriesCard(on: Boolean) = setTopStoriesCardChoice(if (on) TopStories.CardChoice.ON else TopStories.CardChoice.OFF)

    fun setTopStoriesCardChoice(choice: TopStories.CardChoice) {
        // The old switch is kept in step, so an older version reads something sensible.
        prefs.edit {
            putString(KEY_TOP_STORIES_CARD_CHOICE, choice.key)
            putBoolean(KEY_TOP_STORIES_CARD, choice != TopStories.CardChoice.OFF)
        }
        _topStoriesCard.value = choice
    }

    private val _sources = MutableStateFlow(loadSources())
    val sources: StateFlow<List<FeedSource>> = _sources.asStateFlow()

    private val _interests = MutableStateFlow(loadInterests())

    /** What the feed has learned (feed learning v2). Change it with [learn]. */
    val interests: StateFlow<InterestModel> = _interests.asStateFlow()

    private val _hidden = MutableStateFlow(loadHidden())
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    private val _seen = MutableStateFlow(SeenStories.decode(prefs.getString(KEY_SEEN, null), System.currentTimeMillis()))

    /**
     * Stories seen (a second or more on screen) and opened, for Discover-style refreshes
     * ([FeedFreshness]); forgotten after 48 h. On the phone only: not in backups or debug reports.
     */
    val seen: StateFlow<SeenStories> = _seen.asStateFlow()

    private val _liked = MutableStateFlow(loadLiked())

    /** Stories whose heart is on ("More like this"). */
    val liked: StateFlow<Set<String>> = _liked.asStateFlow()

    private val _strip = MutableStateFlow(loadStrip())
    val strip: StateFlow<StripSettings> = _strip.asStateFlow()

    private val _saved = MutableStateFlow(SavedStories.decode(prefs.getString(KEY_SAVED, null)))

    /** Saved stories, newest first ([SavedStories]); kept offline until removed. */
    val saved: StateFlow<List<SavedStory>> = _saved.asStateFlow()

    private val _textSize = MutableStateFlow(TextSize.fromKey(prefs.getString(KEY_TEXT_SIZE, null)))

    /** Settings › Look › Text size: card titles and summaries. */
    val textSize: StateFlow<TextSize> = _textSize.asStateFlow()

    private val _lighterFeed = MutableStateFlow(prefs.getBoolean(KEY_LIGHTER_FEED, false))

    /** Settings › Look › Lighter feed: no pictures, compact cards. */
    val lighterFeed: StateFlow<Boolean> = _lighterFeed.asStateFlow()

    private val _haptics = MutableStateFlow(prefs.getBoolean(KEY_HAPTICS, true))

    /** Settings › Look › Vibrate on taps: haptics on switches, pills and chips. */
    val haptics: StateFlow<Boolean> = _haptics.asStateFlow()

    private fun loadReading() = ReadingStyle(
        size = TextSize.fromKey(prefs.getString(KEY_TEXT_SIZE, null)),
        font = ReadingFont.fromKey(prefs.getString(KEY_READING_FONT, null)),
        spacing = LineSpacing.fromKey(prefs.getString(KEY_LINE_SPACING, null)),
        highContrast = prefs.getBoolean(KEY_HIGH_CONTRAST, false),
    )

    private val _reading = MutableStateFlow(loadReading())

    /** Settings › Look › Reading & touch: text size, font, line spacing and high contrast ([ReadingStyle]). */
    val reading: StateFlow<ReadingStyle> = _reading.asStateFlow()

    fun setReadingFont(font: ReadingFont) {
        prefs.edit { putString(KEY_READING_FONT, font.key) }
        _reading.value = _reading.value.copy(font = font)
    }

    fun setLineSpacing(spacing: LineSpacing) {
        prefs.edit { putString(KEY_LINE_SPACING, spacing.key) }
        _reading.value = _reading.value.copy(spacing = spacing)
    }

    fun setHighContrast(on: Boolean) {
        prefs.edit { putBoolean(KEY_HIGH_CONTRAST, on) }
        _reading.value = _reading.value.copy(highContrast = on)
    }

    fun setTextSize(size: TextSize) {
        prefs.edit { putString(KEY_TEXT_SIZE, size.key) }
        _textSize.value = size
        _reading.value = _reading.value.copy(size = size)
    }

    fun setLighterFeed(on: Boolean) {
        prefs.edit { putBoolean(KEY_LIGHTER_FEED, on) }
        _lighterFeed.value = on
    }

    fun setHaptics(on: Boolean) {
        prefs.edit { putBoolean(KEY_HAPTICS, on) }
        _haptics.value = on
    }

    private fun loadUnits() = UnitsSettings(
        time = TimeFormat.fromKey(prefs.getString(KEY_TIME_FORMAT, null)),
        temperature = TemperatureUnit.fromKey(prefs.getString(KEY_TEMPERATURE_UNIT, null)),
    )

    private val _units = MutableStateFlow(loadUnits())

    /** Settings › Look › Units & formats: time format and temperature unit ([Units]). */
    val units: StateFlow<UnitsSettings> = _units.asStateFlow()

    fun setTimeFormat(format: TimeFormat) {
        prefs.edit { putString(KEY_TIME_FORMAT, format.key) }
        _units.value = _units.value.copy(time = format)
    }

    fun setTemperatureUnit(unit: TemperatureUnit) {
        prefs.edit { putString(KEY_TEMPERATURE_UNIT, unit.key) }
        _units.value = _units.value.copy(temperature = unit)
    }

    private val _mutedWords = MutableStateFlow(MuteWords.pruned(MuteWords.decode(prefs.getString(KEY_MUTED_WORDS, null)), System.currentTimeMillis()))

    /** Settings › Your feed › Muted words ([MuteWords]): stories with one of these are hidden. */
    val mutedWords: StateFlow<List<MutedWord>> = _mutedWords.asStateFlow()

    private fun saveMutedWords(words: List<MutedWord>) {
        synchronized(this) {
            prefs.edit { putString(KEY_MUTED_WORDS, MuteWords.encode(words)) }
            _mutedWords.value = words
        }
    }

    fun addMutedWord(phrase: String, duration: MuteWords.Duration) {
        val now = System.currentTimeMillis()
        saveMutedWords(MuteWords.add(MuteWords.pruned(_mutedWords.value, now), phrase, duration.until(now), now))
    }

    fun removeMutedWord(phrase: String) = saveMutedWords(MuteWords.remove(_mutedWords.value, phrase))

    private val _matchReportsFollowedOnly = MutableStateFlow(prefs.getBoolean(KEY_MATCH_REPORTS, true))

    /**
     * Settings › Your feed › Match reports: only teams you follow (on by default, [MatchReports]):
     * a football match report shows only when one of its teams is one you follow.
     */
    val matchReportsFollowedOnly: StateFlow<Boolean> = _matchReportsFollowedOnly.asStateFlow()

    fun setMatchReportsFollowedOnly(on: Boolean) {
        prefs.edit { putBoolean(KEY_MATCH_REPORTS, on) }
        _matchReportsFollowedOnly.value = on
    }

    private val _backupLinksOnly = MutableStateFlow(prefs.getString(KEY_BACKUP_SAVED, null) == "links")

    /** Settings › About › Backup & restore: saved stories go into a backup as links only. */
    val backupLinksOnly: StateFlow<Boolean> = _backupLinksOnly.asStateFlow()

    fun setBackupLinksOnly(on: Boolean) {
        prefs.edit { putString(KEY_BACKUP_SAVED, if (on) "links" else "full") }
        _backupLinksOnly.value = on
    }

    // ---- Backup & restore ([Backup]) ----

    /** The stored values a backup reads its whitelisted "fold_feed" settings from. */
    fun storedValues(): Map<String, Any?> = prefs.all.toMap()

    /**
     * Restores "fold_feed" settings from a backup (already whitelisted and typed by [Backup]) and
     * re-reads every flow they feed, so the feed and settings show them at once.
     */
    fun importSettings(values: Map<String, Any>) {
        if (values.isEmpty()) return
        prefs.edit(commit = true) {
            for ((key, v) in values) {
                when (v) {
                    is Boolean -> putBoolean(key, v)
                    is Int -> putInt(key, v)
                    is String -> putString(key, v)
                }
            }
        }
        _strip.value = loadStrip()
        _textSize.value = TextSize.fromKey(prefs.getString(KEY_TEXT_SIZE, null))
        _reading.value = loadReading()
        Edition.fromKey(prefs.getString(KEY_EDITION, null))?.let { _edition.value = it }
        _lighterFeed.value = prefs.getBoolean(KEY_LIGHTER_FEED, false)
        _haptics.value = prefs.getBoolean(KEY_HAPTICS, true)
        _topStories.value = prefs.getBoolean(KEY_TOP_STORIES, _topStories.value)
        _topStoriesCard.value = TopStories.CardChoice.fromKey(values[KEY_TOP_STORIES_CARD_CHOICE] as? String)
            ?: (values[KEY_TOP_STORIES_CARD] as? Boolean)?.let { TopStories.CardChoice.migrate(it) }?.also { c -> prefs.edit { putString(KEY_TOP_STORIES_CARD_CHOICE, c.key) } }
            ?: _topStoriesCard.value
        _topStoriesFeed.value = prefs.getBoolean(KEY_TOP_STORIES_FEED, _topStoriesFeed.value)
        _autoAdd.value = prefs.getBoolean(KEY_READING_AUTO_ADD, _autoAdd.value)
        _backgroundOpacity.value = prefs.getInt(KEY_BACKGROUND_OPACITY, -1)
        _units.value = loadUnits()
        _mutedWords.value = MuteWords.pruned(MuteWords.decode(prefs.getString(KEY_MUTED_WORDS, null)), System.currentTimeMillis())
        _matchReportsFollowedOnly.value = prefs.getBoolean(KEY_MATCH_REPORTS, true)
        _followKindOverrides.value = FollowKinds.decodeOverrides(prefs.getString(KEY_FOLLOW_KIND_OVERRIDES, null))
    }

    /** Adds a backup's saved stories to the current ones ([Backup.mergeSaved]). */
    fun importSaved(stories: List<SavedStory>) {
        if (stories.isEmpty()) return
        synchronized(this) { saveSaved(Backup.mergeSaved(_saved.value, stories)) }
    }

    private val _backgroundOpacity = MutableStateFlow(prefs.getInt(KEY_BACKGROUND_OPACITY, -1))

    /**
     * How opaque the feed's backdrop is over the blurred wallpaper, in percent (30-90), or -1 for
     * the default ([DEFAULT_OPACITY_DARK] / [DEFAULT_OPACITY_LIGHT]).
     */
    val backgroundOpacity: StateFlow<Int> = _backgroundOpacity.asStateFlow()

    fun setBackgroundOpacity(percent: Int) {
        val v = percent.coerceIn(MIN_OPACITY, MAX_OPACITY)
        prefs.edit().putInt(KEY_BACKGROUND_OPACITY, v).apply()
        _backgroundOpacity.value = v
    }

    /** The backdrop opacity to use, 0..1, for the dark or light theme. */
    fun backgroundOpacityFor(dark: Boolean): Float {
        return EffectiveGlass.ownOpacity(_backgroundOpacity.value, dark)
    }

    /**
     * The top strip: which pills show, and their [order] (null until the user orders them, which
     * keeps the original soonest-first order; see [StripOrder]).
     */
    data class StripSettings(
        val football: Boolean = true,
        val f1: Boolean = true,
        val weather: Boolean = true,
        val order: List<StripKind>? = null,
        /** The "Saved" pill (only while something is saved). */
        val savedPill: Boolean = true,
    ) {
        fun isOn(kind: StripKind) = when (kind) {
            StripKind.FOOTBALL -> football
            StripKind.F1 -> f1
            StripKind.WEATHER -> weather
        }

        fun with(kind: StripKind, on: Boolean) = when (kind) {
            StripKind.FOOTBALL -> copy(football = on)
            StripKind.F1 -> copy(f1 = on)
            StripKind.WEATHER -> copy(weather = on)
        }
    }

    /** What an action changed, so the feed can offer Undo. */
    data class Snapshot(val interests: InterestModel, val hidden: Set<String>, val sources: List<FeedSource>)

    fun snapshot() = Snapshot(_interests.value, _hidden.value, _sources.value)

    fun restore(snapshot: Snapshot) {
        saveInterests(snapshot.interests)
        saveHidden(snapshot.hidden)
        saveSources(snapshot.sources)
        // Undo on "Don't show stories from X": the feeds it switched off are on again.
        pruneStoryOff()
    }

    // ---- Sources ----

    /** The built-ins as this install's defaults ship them ([defaultsGen]). */
    private fun defaultSources(edition: Edition): List<FeedSource> =
        if (defaultsGen == DefaultsGen.LEGACY) FeedDefaults.legacySources(edition) else FeedDefaults.sources(edition)

    private fun loadSources(): List<FeedSource> {
        val edition = _edition.value
        val text = prefs.getString(KEY_SOURCES, null) ?: return defaultSources(edition).also { list ->
            // An install from before Jan 2027 that never saved its list keeps showing what it did:
            // the old defaults are saved once, so the new neutral ones never replace them.
            if (defaultsGen == DefaultsGen.LEGACY) {
                prefs.edit {
                    putString(KEY_SOURCES, JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())
                    putStringSet(KEY_KNOWN_DEFAULTS, FeedDefaults.ALL_IDS)
                }
            }
        }
        val stored = runCatching {
            val a = JSONArray(text)
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(FeedSource::fromJson) }
        }.getOrNull() ?: return FeedDefaults.sources(edition)
        // Built-in sources added in a later version appear (switched as shipped); removed ones stay gone.
        val known = prefs.getStringSet(KEY_KNOWN_DEFAULTS, emptySet()).orEmpty()
        val added = FeedDefaults.sources(edition).filter { it.id !in known && stored.none { s -> s.id == it.id } }
            .map(FeedDefaults::forExistingInstall)
        // Marked New in Topics and Publications until those pages have been seen ([markBuiltInsSeen]).
        if (added.isNotEmpty()) {
            val fresh = prefs.getStringSet(KEY_NEW_BUILTINS, emptySet()).orEmpty() + added.map { it.id }
            prefs.edit { putStringSet(KEY_NEW_BUILTINS, fresh) }
        }
        return stored + added
    }

    private val _newBuiltIns = MutableStateFlow(prefs.getStringSet(KEY_NEW_BUILTINS, emptySet()).orEmpty().toSet())

    /**
     * Built-ins an update added to this install (ids), shown as New in Your feed › Topics and
     * Publications until that page has been left once. A new install and an edition switch add none.
     */
    val newBuiltIns: StateFlow<Set<String>> = _newBuiltIns.asStateFlow()

    /** Clears New from [ids] (a page with them was seen) and settles the list they arrived in. */
    fun markBuiltInsSeen(ids: Collection<String>) {
        synchronized(this) {
            val current = _newBuiltIns.value
            if (ids.none { it in current }) return
            val left = current - ids.toSet()
            prefs.edit { putStringSet(KEY_NEW_BUILTINS, left) }
            _newBuiltIns.value = left
            // Saves the list with them in it, so they're not offered as new again.
            saveSources(_sources.value)
        }
    }

    // ---- Edition ([Edition]) ----

    /**
     * The stored edition; else, on an install that already has its sources, the legacy one (so an
     * update changes nothing); else (a new install) the phone's locale. Saved on first read.
     */
    private fun loadEdition(): Edition {
        Edition.fromKey(prefs.getString(KEY_EDITION, null))?.let { return it }
        val e = if (prefs.contains(KEY_SOURCES)) {
            Edition.LEGACY
        } else {
            val locale = java.util.Locale.getDefault()
            Edition.fromLocale(locale.language, locale.country)
        }
        prefs.edit { putString(KEY_EDITION, e.key) }
        return e
    }

    /** Switches edition ([Edition.switch]); your own publications are untouched. */
    fun setEdition(edition: Edition) {
        synchronized(this) {
            if (edition == _edition.value) return
            prefs.edit { putString(KEY_EDITION, edition.key) }
            _edition.value = edition
            saveSources(Edition.switch(_sources.value, edition, ::defaultSources))
        }
    }

    fun saveSources(list: List<FeedSource>) {
        val clean = list.distinctBy { it.id }
        prefs.edit()
            .putString(KEY_SOURCES, JSONArray().apply { clean.forEach { put(it.toJson()) } }.toString())
            .putStringSet(KEY_KNOWN_DEFAULTS, FeedDefaults.ALL_IDS)
            .apply()
        _sources.value = clean
        Outlets.noteSources(clean)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        // Switching off a source added from your reading counts as removing it ([readingRemoved]).
        if (!enabled) _sources.value.firstOrNull { it.id == id && it.enabled }?.fromReading?.let(::readingRemoved)
        saveSources(_sources.value.map { if (it.id == id) it.copy(enabled = enabled) else it })
        // A publication muted from a story switched back on: the site is unmuted too, so its
        // stories show again and Publications never shows it both on and muted.
        if (enabled) storyOff()[id]?.let { keys -> unmute(keys) }
    }

    /** Adds a source, or switches it back on when it is already there. Returns false if it was already on. */
    fun addSource(source: FeedSource): Boolean {
        val existing = _sources.value.firstOrNull { it.id == source.id || it.url == source.url }
        if (existing != null) {
            if (existing.enabled) return false
            setEnabled(existing.id, true)
            return true
        }
        saveSources(_sources.value + source)
        return true
    }

    /** Adds several sources at once (OPML import), skipping any already there by id or URL; returns how many were added. */
    fun addSources(list: List<FeedSource>): Int {
        synchronized(this) {
            val current = _sources.value
            val fresh = list.filter { s -> current.none { it.id == s.id || it.url == s.url } }.distinctBy { it.id }
            if (fresh.isNotEmpty()) saveSources(current + fresh)
            return fresh.size
        }
    }

    fun removeSource(id: String) {
        _sources.value.firstOrNull { it.id == id && !it.builtIn }?.fromReading?.let(::readingRemoved)
        saveSources(_sources.value.filterNot { it.id == id && !it.builtIn })
    }

    // ---- From your reading ([ReadingAdds], docs/LEARNING.md) ----

    @Volatile private var readingDays: ReadingDays = ReadingDays.decode(prefs.getString(KEY_READING_DAYS, null))

    private val _readingAdds = MutableStateFlow(ReadingAdds.State.decode(prefs.getString(KEY_READING_ADDS, null)))

    /** What "From your reading" added, declined and is suggesting ([ReadingAdds.State]). */
    val readingAdds: StateFlow<ReadingAdds.State> = _readingAdds.asStateFlow()

    private val _autoAdd = MutableStateFlow(prefs.getBoolean(KEY_READING_AUTO_ADD, true))

    /** Settings › Interests & learning › Add from your reading: on adds for you, off suggests. */
    val autoAdd: StateFlow<Boolean> = _autoAdd.asStateFlow()

    fun setAutoAdd(on: Boolean) {
        prefs.edit { putBoolean(KEY_READING_AUTO_ADD, on) }
        _autoAdd.value = on
    }

    /** A story was really read (or hearted, saved, shared): [marks] count today ([ReadingDays]). */
    fun noteReading(marks: List<ReadingDays.Mark>) {
        if (marks.isEmpty()) return
        synchronized(this) {
            readingDays = readingDays.record(marks, System.currentTimeMillis())
            prefs.edit { putString(KEY_READING_DAYS, readingDays.encode()) }
        }
    }

    /**
     * How well the feed knows you now ([LearningMaturity]): the learned interests, the days you read
     * and when the learning started.
     */
    fun maturity(now: Long = System.currentTimeMillis()): LearningMaturity.Reading =
        LearningMaturity.of(_interests.value, readingDays.distinctDays(now), learningSince(), now)

    // ---- Related topics ([RelatedGraph], [RelatedTopics], docs/LEARNING.md) ----

    @Volatile private var relatedGraph: RelatedGraph = RelatedGraph.decode(prefs.getString(KEY_RELATED_GRAPH, null)).pruned(System.currentTimeMillis())

    /** Which subjects turn up together in what you read, for adjacent exploration and the hunt. */
    fun relatedGraph(): RelatedGraph = relatedGraph

    /** A story you engaged with: its subjects [story] and the names of its related coverage [coverage]. */
    fun noteRelated(story: List<RelatedGraph.Node>, coverage: List<RelatedGraph.Node>) {
        if (story.isEmpty()) return
        synchronized(this) {
            relatedGraph = relatedGraph.record(story, coverage, System.currentTimeMillis())
            prefs.edit { putString(KEY_RELATED_GRAPH, relatedGraph.encode()) }
        }
    }

    @Volatile private var relatedHunt: RelatedTopics.State = RelatedTopics.State.decode(prefs.getString(KEY_RELATED_HUNT, null))

    /** The related-topic and interest searches in use, and what the last refresh ran ([RelatedHunt]). */
    fun relatedHunt(): RelatedTopics.State = relatedHunt

    fun saveRelatedHunt(state: RelatedTopics.State) {
        synchronized(this) {
            relatedHunt = state
            prefs.edit { putString(KEY_RELATED_HUNT, state.encode()) }
        }
    }

    /** What you read a lot and don't follow yet, strongest first ([ReadingAdds.candidates]). */
    fun readingCandidates(now: Long = System.currentTimeMillis()): List<ReadingAdds.Candidate> =
        ReadingAdds.candidates(readingDays, _interests.value, _sources.value, _readingAdds.value, now)

    private fun saveReadingAdds(state: ReadingAdds.State) {
        synchronized(this) {
            prefs.edit { putString(KEY_READING_ADDS, state.encode()) }
            _readingAdds.value = state
        }
    }

    private fun changeReadingAdds(change: (ReadingAdds.State) -> ReadingAdds.State) {
        synchronized(this) {
            val old = _readingAdds.value
            val next = change(old)
            if (next != old) saveReadingAdds(next)
        }
    }

    /**
     * Adds [candidate] as a topic (a Google News search) or a publication (its found feed), marked
     * "Added from your reading", and follows (pins) what it is about. [auto]: added for you, so the
     * feed says so once with Undo. Returns false when there was nothing to add.
     */
    fun addFromReading(candidate: ReadingAdds.Candidate, auto: Boolean, feedSite: String? = null): Boolean {
        val source = ReadingAdds.sourceFor(candidate, _edition.value, feedSite) ?: return false
        val now = System.currentTimeMillis()
        synchronized(this) {
            val current = _sources.value
            val existing = current.firstOrNull { it.id == source.id || it.url == source.url }
            when {
                existing == null -> saveSources(current + source)
                !existing.enabled -> saveSources(current.map { if (it === existing) it.copy(enabled = true, fromReading = candidate.key) else it })
                else -> return false
            }
            learn { m -> ReadingAdds.interestKeys(candidate.key).fold(m) { acc, key -> acc.pin(key, true, now, candidate.label) } }
            val added = ReadingAdds.Added(candidate.kind, candidate.key, candidate.label, existing?.id ?: source.id, now, auto)
            changeReadingAdds { st ->
                val log = (st.added + added).let { all -> (all.filter { it.auto } + all.filterNot { it.auto }.takeLast(MAX_READING_LOG)).sortedBy { it.at } }
                st.copy(
                    added = log,
                    suggestion = st.suggestion?.takeIf { it.key != candidate.key },
                    notice = if (auto) added else st.notice,
                )
            }
        }
        return true
    }

    /** Undo on "Added X to your topics": the source goes, and X isn't added again for 90 days. */
    fun undoReadingAdd(added: ReadingAdds.Added) {
        changeReadingAdds { if (it.notice == added) it.copy(notice = null) else it }
        removeSource(added.sourceId)
        // A source that was switched back on rather than created is switched off instead.
        if (_sources.value.any { it.id == added.sourceId && it.enabled }) setEnabled(added.sourceId, false)
    }

    /** A source added from your reading was removed or switched off: not again for [ReadingAdds.REMOVED_MS], and unfollowed. */
    private fun readingRemoved(key: String) {
        val now = System.currentTimeMillis()
        changeReadingAdds { it.decline(key, now + ReadingAdds.REMOVED_MS, now).let { st -> if (st.notice?.key == key) st.copy(notice = null) else st } }
        learn { m -> ReadingAdds.interestKeys(key).fold(m) { acc, k -> if (acc[k]?.pinned == true) acc.pin(k, false, now) else acc } }
    }

    /** Shows [candidate] as the suggestion (feed card and Settings); at most one a day. */
    fun suggestFromReading(candidate: ReadingAdds.Candidate) {
        val now = System.currentTimeMillis()
        changeReadingAdds { it.copy(suggestion = candidate, lastSuggestedDay = ReadingDays.day(now)) }
    }

    /** "Not now": not suggested again for [ReadingAdds.NOT_NOW_MS]. */
    fun readingNotNow(key: String) {
        val now = System.currentTimeMillis()
        changeReadingAdds { it.decline(key, now + ReadingAdds.NOT_NOW_MS, now) }
    }

    /** "Never": never suggested or added again (until Reset all learning). */
    fun readingNever(key: String) {
        val now = System.currentTimeMillis()
        changeReadingAdds { it.decline(key, ReadingAdds.NEVER, now) }
    }

    /** No feed was found for an outlet: it isn't looked for again for [ReadingAdds.NO_FEED_MS] (the learning still boosts it). */
    fun readingNoFeed(key: String) {
        val now = System.currentTimeMillis()
        changeReadingAdds { it.decline(key, now + ReadingAdds.NO_FEED_MS, now) }
    }

    /** The suggestion no longer applies (followed, muted or added another way). */
    fun clearReadingSuggestion() = changeReadingAdds { it.copy(suggestion = null) }

    /** The feed has shown the notice of an automatic addition. */
    fun clearReadingNotice() = changeReadingAdds { it.copy(notice = null) }

    // ---- Learning ----

    /** v1's weights (key to multiplier, 0 = muted), as Enhanced Feed kept them before v2. */
    private fun loadV1Weights(): Map<String, Double> = runCatching {
        val o = JSONObject(prefs.getString(KEY_WEIGHTS, null) ?: return emptyMap())
        o.keys().asSequence().associateWith { o.optDouble(it, 1.0) }
    }.getOrDefault(emptyMap())

    /**
     * The v2 model; on the first run after the update, migrated from v1's weights. Once v2 has been
     * saved and read back, v1's "weights" (and anything the retired Origami import left there) is
     * deleted: nothing reads it any more.
     */
    private fun loadInterests(): InterestModel {
        val now = System.currentTimeMillis()
        prefs.getString(KEY_LEARNING, null)?.let { text ->
            InterestCodec.decode(text)?.let { model ->
                if (prefs.contains(KEY_WEIGHTS)) prefs.edit { remove(KEY_WEIGHTS) }
                return model.pruned(now, weakToo = true)
            }
        }
        val migrated = InterestMigration.fromV1(loadV1Weights(), now)
        prefs.edit { putString(KEY_LEARNING, InterestCodec.encode(migrated)) }
        return migrated
    }

    private fun saveInterests(model: InterestModel) {
        synchronized(this) {
            prefs.edit { putString(KEY_LEARNING, InterestCodec.encode(model)) }
            _interests.value = model
        }
    }

    /** Changes the learning: [change] gets the current model and returns the new one. */
    fun learn(change: (InterestModel) -> InterestModel) {
        synchronized(this) {
            val old = _interests.value
            val next = change(old)
            if (next !== old) saveInterests(next)
        }
    }

    /** One key's multiplier now (1 when unknown, 0 when muted). */
    fun weight(key: String): Double = _interests.value.multiplier(key, System.currentTimeMillis())

    fun mute(key: String, label: String? = null) = learn { it.mute(key, true, System.currentTimeMillis(), label) }

    fun unmute(key: String) = learn { it.mute(key, false, System.currentTimeMillis()) }

    // ---- Follows and mutes ([FollowsAndMutes], docs/SETTINGS.md) ----

    /**
     * "Don't show stories from X" on a story: the outlet is muted everywhere, by name and by website,
     * so its Google News stories go too, and any publication of it that is on is switched off
     * (remembered, so switching it back on or Unmute undo both). Marked "Muted from a story". On a
     * website with several outlets (BBC News and BBC Sport on bbc.co.uk) only this outlet's section
     * is muted ([Outlets]); you mute another section separately.
     */
    fun muteFromStory(item: FeedItem) {
        val now = System.currentTimeMillis()
        val source = _sources.value.firstOrNull { it.id == item.sourceId }
        val name = item.publisher.trim().ifBlank { source?.title?.substringBefore(" · ")?.trim().orEmpty() }
        synchronized(this) {
            val multi = Outlets.multiHosts(_sources.value)
            val outlet = Outlets.of(
                name,
                listOf(item.publisherSite, source?.siteUrl, Outlets.articleUrl(item), item.link.takeUnless { item.fromGoogleNews }),
                multi,
            )
            val keys = Outlets.muteKeys(outlet)
            val label = Outlets.label(outlet)
            if (keys.isNotEmpty()) learn { m -> keys.fold(m) { acc, k -> acc.mute(k, true, now, label, fromStory = true) } }
            val feeds = FollowsAndMutes.matchingFeeds(_sources.value, item.sourceId.takeIf { !item.fromGoogleNews }, outlet, multi)
            if (feeds.isNotEmpty()) {
                saveStoryOff(storyOff() + feeds.associate { it.id to keys })
                feeds.forEach { setEnabled(it.id, false) }
            }
        }
    }

    /**
     * Once, after the update that made mutes outlet-level: whole-website mutes on a multi-outlet
     * website become the outlet they were muted from where that is known ([Outlets.migrate]);
     * the rest stay as they were.
     */
    internal fun migrateOutletMutes() {
        if (prefs.getBoolean(KEY_OUTLET_MUTES, false)) return
        synchronized(this) {
            val off = storyOff()
            val plan = Outlets.migrate(_interests.value, off, _sources.value, Outlets.multiHosts(_sources.value), System.currentTimeMillis())
            if (plan.model != _interests.value) saveInterests(plan.model)
            if (plan.storyOff != off) saveStoryOff(plan.storyOff)
            prefs.edit { putBoolean(KEY_OUTLET_MUTES, true) }
        }
    }

    /** Unmutes every key of one muted thing; publications its mute switched off are switched on again. */
    fun unmute(keys: List<String>) {
        if (keys.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(this) {
            learn { m -> keys.fold(m) { acc, k -> if (acc.isMuted(k)) acc.mute(k, false, now) else acc } }
            val off = storyOff()
            val back = off.filterValues { v -> v.any { it in keys } }.keys
            if (back.isNotEmpty()) {
                saveStoryOff(off - back)
                saveSources(_sources.value.map { if (it.id in back) it.copy(enabled = true) else it })
            }
        }
    }

    /** Mutes one thing from Your interests' menu. */
    fun muteKeys(keys: List<String>, label: String) {
        val now = System.currentTimeMillis()
        learn { m -> keys.fold(m) { acc, k -> acc.mute(k, true, now, label) } }
    }

    /** Follows (or stops following) a person, team, place or outlet: pins every key behind it. */
    fun followKeys(keys: List<String>, label: String, on: Boolean) {
        val now = System.currentTimeMillis()
        learn { m -> keys.fold(m) { acc, k -> if (on || acc[k]?.pinned == true) acc.pin(k, on, now, label) else acc } }
    }

    /**
     * Follows a topic, one kind of follow wherever it's done (Topics, a card's menu, Your
     * interests): the Google News topic is added (or switched back on) and the topic is followed in
     * the learning too.
     */
    fun followTopic(name: String) {
        val q = name.trim()
        if (q.isEmpty()) return
        synchronized(this) {
            val existing = TopicChips.find(_sources.value, q)
            if (existing != null) {
                if (!existing.enabled) setEnabled(existing.id, true)
            } else {
                addSource(FeedSource.googleNews(q, edition = _edition.value))
            }
            val now = System.currentTimeMillis()
            learn { it.pin(topicKey(q), true, now, q) }
        }
        // A person or team you followed before, or already looked up, is followed by name again.
        syncFollowEntities()
        // What kind it is, looked up now (one name) so its chip shows in the right section.
        FollowKindsRunner.lookUpNow(context, q)
    }

    /**
     * Stops following a topic wherever it's done: its Google News topic is switched off (a built-in
     * or preset, so it stays a suggestion) or removed (one you typed), and it is unfollowed in the
     * learning, with a name followed under the same label.
     */
    fun unfollowTopic(name: String) {
        val q = name.trim()
        if (q.isEmpty()) return
        synchronized(this) {
            TopicChips.find(_sources.value, q)?.takeIf { it.enabled }?.let { source ->
                when (TopicChips.unfollow(source, FeedDefaults.PRESET_TOPICS)) {
                    TopicChips.Unfollow.SWITCH_OFF -> setEnabled(source.id, false)
                    TopicChips.Unfollow.REMOVE -> removeSource(source.id)
                }
            }
            val now = System.currentTimeMillis()
            learn { m ->
                m.interests.filter { (key, i) ->
                    i.pinned && (key == topicKey(q) || (InterestKeys.kind(key) == InterestKeys.Kind.ENTITY && i.label.trim().equals(q, ignoreCase = true)))
                }.keys.fold(m) { acc, k -> acc.pin(k, false, now) }
            }
        }
    }

    // ---- Follow kinds (FollowKinds): which topics are people or teams ----

    private val _followKindCache = MutableStateFlow(FollowKinds.Cache.decode(prefs.getString(KEY_FOLLOW_KINDS, null)))

    /** Wikidata's answers, kept for good: each followed name's kind and each class's ([FollowKinds.Cache]). */
    val followKindCache: StateFlow<FollowKinds.Cache> = _followKindCache.asStateFlow()

    private val _followKindOverrides = MutableStateFlow(FollowKinds.decodeOverrides(prefs.getString(KEY_FOLLOW_KIND_OVERRIDES, null)))

    private val _sportTeams = MutableStateFlow(SportTeams.Cache.decode(prefs.getString(KEY_SPORT_TEAMS, null)))

    /**
     * The names read in sport topics' headlines that have been looked up ([SportTeams]): club,
     * national team or neither, kept ([SportTeams.MAX_NAMES] at most). Changes take effect at the
     * next ranking; nothing re-ranks because of them.
     */
    val sportTeams: StateFlow<SportTeams.Cache> = _sportTeams.asStateFlow()

    /** Keeps what team lookups found, by [SportTeams.key]. */
    fun recordSportTeams(entries: Map<String, SportTeams.Entry>) {
        if (entries.isEmpty()) return
        synchronized(this) {
            val next = _sportTeams.value.plus(entries)
            prefs.edit { putString(KEY_SPORT_TEAMS, next.encode()) }
            _sportTeams.value = next
        }
    }

    /** Your corrections ("Move to Topics" / "Move to People & teams"), by [FollowKinds.key]; they always win. */
    val followKindOverrides: StateFlow<Map<String, FollowKinds.Group>> = _followKindOverrides.asStateFlow()

    /** Each topic you follow, with what kind it is and where that came from. */
    fun topicKinds(): List<FollowKinds.Classification> =
        FollowsAndMutes.topicKinds(_interests.value, _sources.value, _followKindCache.value, _followKindOverrides.value)

    /** Keeps what a lookup found: [verdicts] by [FollowKinds.key], and the classes worked out on the way. */
    fun recordFollowKinds(verdicts: Map<String, FollowKinds.Verdict>, classes: Map<String, FollowKinds.Kind>) {
        synchronized(this) {
            val old = _followKindCache.value
            val next = FollowKinds.Cache(old.names + verdicts, old.classes + classes)
            if (next != old) {
                prefs.edit { putString(KEY_FOLLOW_KINDS, next.encode()) }
                _followKindCache.value = next
            }
        }
        if (verdicts.isNotEmpty()) syncFollowEntities()
    }

    /** "Move to Topics" / "Move to People & teams" on a chip: your choice, kept and always first. */
    fun setFollowKindOverride(name: String, group: FollowKinds.Group) {
        val key = FollowKinds.key(name)
        if (key.isEmpty()) return
        synchronized(this) {
            val next = _followKindOverrides.value + (key to group)
            prefs.edit { putString(KEY_FOLLOW_KIND_OVERRIDES, FollowKinds.encodeOverrides(next)) }
            _followKindOverrides.value = next
        }
        syncFollowEntities()
    }

    /**
     * Follows each person, team (and company) among your topics as an entity too, so the learning
     * and the match-report filter know them by name ([FollowKinds.Classification.followsEntity]);
     * one you moved to Topics stops being followed as an entity. What is fetched never changes.
     */
    fun syncFollowEntities() {
        val now = System.currentTimeMillis()
        val kinds = topicKinds()
        learn { m ->
            kinds.fold(m) { acc, c ->
                val keys = FollowKinds.entityKeys(c.name)
                when {
                    keys.isEmpty() -> acc
                    c.followsEntity -> keys.fold(acc) { a, k -> if (a[k]?.pinned == true) a else a.pin(k, true, now, c.name) }
                    c.source == FollowKinds.Source.OVERRIDE ->
                        keys.fold(acc) { a, k -> if (a[k]?.pinned == true && a[k]?.label?.trim().equals(c.name.trim(), ignoreCase = true)) a.pin(k, false, now) else a }
                    else -> acc
                }
            }
        }
    }

    /** Whether [name] is a topic you follow: its Google News topic is on, or it's followed in the learning. */
    fun followsTopic(name: String): Boolean =
        TopicChips.find(_sources.value, name)?.enabled == true || _interests.value[topicKey(name)]?.pinned == true

    /** Publications a story's mute switched off: source id to the mute's keys. */
    private fun storyOff(): Map<String, List<String>> = runCatching {
        val o = JSONObject(prefs.getString(KEY_STORY_OFF, null) ?: return emptyMap())
        o.keys().asSequence().associateWith { k -> o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty() }
    }.getOrDefault(emptyMap())

    private fun saveStoryOff(map: Map<String, List<String>>) {
        if (map.isEmpty()) {
            prefs.edit { remove(KEY_STORY_OFF) }
        } else {
            prefs.edit { putString(KEY_STORY_OFF, JSONObject().apply { map.forEach { (k, v) -> put(k, JSONArray(v)) } }.toString()) }
        }
    }

    /** Forgets switched-off publications that are on again or gone (after Undo, or removed). */
    private fun pruneStoryOff() {
        val off = storyOff()
        if (off.isEmpty()) return
        val kept = off.filterKeys { id -> _sources.value.any { it.id == id && !it.enabled } }
        if (kept.size != off.size) saveStoryOff(kept)
    }

    /** Your follows and mutes as a backup carries them ([Backup.Choice]); learned scores stay out. */
    fun choices(): List<Backup.Choice> =
        _interests.value.interests.mapNotNull { (key, i) ->
            when {
                i.muted -> Backup.Choice(key, i.label, follow = false, fromStory = i.fromStory)
                i.pinned -> Backup.Choice(key, i.label, follow = true)
                else -> null
            }
        }

    /** Restores a backup's follows and mutes on top of what the feed has learned (nothing is lost). */
    fun importChoices(choices: List<Backup.Choice>) {
        if (choices.isEmpty()) return
        val now = System.currentTimeMillis()
        learn { m ->
            choices.fold(m) { acc, c ->
                if (c.follow) acc.pin(c.key, true, now, c.label) else acc.mute(c.key, true, now, c.label, c.fromStory)
            }
        }
    }

    /**
     * "Reset all learning": every learned interest, plus hidden, liked and seen stories. Your follows
     * and mutes are choices, so they stay ([InterestModel.keepChoices]).
     */
    fun resetLearning() {
        // The learning starts again (its maturity from zero, LearningMaturity), and what you read is forgotten
        // (what was added from it stays; the count of automatic additions too).
        prefs.edit { putLong(KEY_LEARNING_SINCE, System.currentTimeMillis()) }
        synchronized(this) {
            readingDays = ReadingDays()
            relatedGraph = RelatedGraph()
            relatedHunt = RelatedTopics.State()
            prefs.edit {
                remove(KEY_READING_DAYS)
                remove(KEY_RELATED_GRAPH)
                remove(KEY_RELATED_HUNT)
            }
        }
        changeReadingAdds { ReadingAdds.State(added = it.added) }
        synchronized(this) { saveInterests(_interests.value.keepChoices(System.currentTimeMillis())) }
        saveHidden(emptySet())
        clearSeen()
        prefs.edit().remove(KEY_LIKED).apply()
        _liked.value = emptySet()
    }

    // ---- Seen stories (Discover-style refreshes) ----

    private fun saveSeen(change: (SeenStories) -> SeenStories) {
        synchronized(this) {
            val old = _seen.value
            val next = change(old)
            if (next === old) return
            prefs.edit().putString(KEY_SEEN, next.encode()).apply()
            _seen.value = next
        }
    }

    /** Each card of [cards] (its story ids) was on screen for a second or more. */
    fun recordSeen(cards: Collection<Collection<String>>) =
        saveSeen { it.recordImpressions(cards, System.currentTimeMillis()) }

    /** [ids] were opened. */
    fun recordOpened(ids: Collection<String>) = saveSeen { it.recordOpened(ids, System.currentTimeMillis()) }

    fun clearSeen() {
        synchronized(this) {
            prefs.edit().remove(KEY_SEEN).apply()
            _seen.value = SeenStories()
        }
    }

    // ---- Hidden stories ----

    private fun loadHidden(): Set<String> = runCatching {
        val a = JSONArray(prefs.getString(KEY_HIDDEN, null) ?: return emptySet())
        (0 until a.length()).map { a.optString(it) }.toCollection(LinkedHashSet())
    }.getOrDefault(emptySet())

    private fun saveHidden(set: Set<String>) {
        val trimmed = set.toList().takeLast(MAX_HIDDEN).toCollection(LinkedHashSet())
        prefs.edit().putString(KEY_HIDDEN, JSONArray(trimmed.toList()).toString()).apply()
        _hidden.value = trimmed
    }

    fun hide(id: String) = saveHidden(_hidden.value + id)

    /** Hides every story of a card at once. */
    fun hideAll(ids: Collection<String>) = saveHidden(_hidden.value + ids)

    // ---- Liked stories (the heart) ----

    private fun loadLiked(): Set<String> = runCatching {
        val a = JSONArray(prefs.getString(KEY_LIKED, null) ?: return emptySet())
        (0 until a.length()).map { a.optString(it) }.toCollection(LinkedHashSet())
    }.getOrDefault(emptySet())

    fun setLiked(id: String, liked: Boolean) {
        val set = (if (liked) _liked.value + id else _liked.value - id).toList().takeLast(MAX_HIDDEN).toCollection(LinkedHashSet())
        prefs.edit().putString(KEY_LIKED, JSONArray(set.toList()).toString()).apply()
        _liked.value = set
    }

    /** Turns the heart off for every story of a card (its lead may have changed since it was liked). */
    fun unlikeAll(ids: Collection<String>) {
        val set = (_liked.value - ids.toSet()).toCollection(LinkedHashSet())
        prefs.edit().putString(KEY_LIKED, JSONArray(set.toList()).toString()).apply()
        _liked.value = set
    }

    // ---- Strip ----

    /** A strip pill's default: on for an install from before Jan 2027, off for a new one (setup asks). */
    private val stripDefault: Boolean get() = defaultsGen == DefaultsGen.LEGACY

    private fun loadStrip() = StripSettings(
        football = prefs.getBoolean(KEY_STRIP_FOOTBALL, stripDefault),
        f1 = prefs.getBoolean(KEY_STRIP_F1, stripDefault),
        weather = prefs.getBoolean(KEY_STRIP_WEATHER, stripDefault),
        order = StripOrder.decode(prefs.getString(KEY_STRIP_ORDER, null)),
        savedPill = prefs.getBoolean(KEY_STRIP_SAVED, true),
    )

    fun saveStrip(settings: StripSettings) {
        prefs.edit {
            putBoolean(KEY_STRIP_FOOTBALL, settings.football)
            putBoolean(KEY_STRIP_F1, settings.f1)
            putBoolean(KEY_STRIP_WEATHER, settings.weather)
            putBoolean(KEY_STRIP_SAVED, settings.savedPill)
            if (settings.order == null) remove(KEY_STRIP_ORDER) else putString(KEY_STRIP_ORDER, StripOrder.encode(settings.order))
        }
        _strip.value = settings
    }

    // ---- Saved stories ----

    private fun saveSaved(list: List<SavedStory>) {
        synchronized(this) {
            prefs.edit { putString(KEY_SAVED, SavedStories.encode(list)) }
            _saved.value = list
        }
    }

    fun isSaved(item: FeedItem): Boolean = SavedStories.contains(_saved.value, item.id, item.link)

    /** Saves [item] (or moves it to the top); returns false when it was already saved. */
    fun save(item: FeedItem): Boolean {
        synchronized(this) {
            val was = isSaved(item)
            saveSaved(SavedStories.add(_saved.value, SavedStory.of(item, System.currentTimeMillis())))
            return !was
        }
    }

    /** Saves a story shared from another app (Share to Feed); false when that link was already saved. */
    fun saveShared(story: SavedStory): Boolean {
        synchronized(this) {
            if (SavedStories.contains(_saved.value, story.id, story.link)) return false
            saveSaved(SavedStories.add(_saved.value, story))
            return true
        }
    }

    fun unsave(id: String, link: String = id) {
        synchronized(this) { saveSaved(SavedStories.remove(_saved.value, id, link)) }
    }

    /** Undo of [unsave]: the story goes back where it was. */
    fun restoreSaved(story: SavedStory) {
        synchronized(this) { saveSaved(SavedStories.restore(_saved.value, story)) }
    }

    // ---- Source health (Settings home's health check) ----

    private val _sourceFailures = MutableStateFlow(SourceHealth.decode(prefs.getString(KEY_SOURCE_FAILURES, null)))

    /** Failures in a row per source id ([SourceHealth]). */
    val sourceFailures: StateFlow<Map<String, Int>> = _sourceFailures.asStateFlow()

    /** After a refresh: which sources were tried and which of them failed. */
    fun noteFetch(tried: Collection<String>, failed: Collection<String>) {
        val next = SourceHealth.update(_sourceFailures.value, tried, failed)
        if (next == _sourceFailures.value) return
        prefs.edit { putString(KEY_SOURCE_FAILURES, SourceHealth.encode(next)) }
        _sourceFailures.value = next
    }

    /** The switched-on sources that keep failing to fetch. */
    fun failingSources(): List<FeedSource> {
        val ids = SourceHealth.failing(_sourceFailures.value, _sources.value.filter { it.enabled }.map { it.id }).toSet()
        return _sources.value.filter { it.id in ids }
    }

    // ---- Launcher (Settings > Launcher) ----

    /**
     * The launcher that last bound the feed as its -1 page (its package, from the bind intent), and
     * when, so Settings > Launcher can say the feed is set up after the overlay's process is gone.
     */
    fun noteLauncher(packageName: String) {
        if (packageName.isBlank()) return
        prefs.edit {
            putString(KEY_LAST_LAUNCHER, packageName)
            putLong(KEY_LAST_LAUNCHER_AT, System.currentTimeMillis())
        }
    }

    fun lastLauncher(): Pair<String, Long>? =
        prefs.getString(KEY_LAST_LAUNCHER, null)?.let { it to prefs.getLong(KEY_LAST_LAUNCHER_AT, 0L) }

    // ---- Offline cache ----

    private val cacheFile get() = File(context.filesDir, "fold_feed_cache.json")

    fun readCache(): Pair<Long, List<FeedItem>> = runCatching {
        val file = cacheFile
        if (!file.exists()) return 0L to emptyList()
        file.lastModified() to FeedItem.listFromJson(file.readText())
    }.getOrDefault(0L to emptyList())

    fun writeCache(items: List<FeedItem>) {
        runCatching {
            val tmp = File(context.filesDir, "fold_feed_cache.json.tmp")
            tmp.writeText(FeedItem.listToJson(items))
            tmp.renameTo(cacheFile)
        }
    }

    // ---- Stored view (FeedPrefetch) ----

    private val viewFile get() = File(context.filesDir, "feed_view_v1.json")

    /** The view stored by the last background refresh or out-of-sight rebuild ([FeedPrefetch.encodeView]), or null. */
    fun readView(): String? = runCatching { viewFile.takeIf { it.exists() }?.readText() }.getOrNull()

    fun writeView(json: String) {
        runCatching {
            val tmp = File(context.filesDir, "feed_view_v1.json.tmp")
            tmp.writeText(json)
            tmp.renameTo(viewFile)
        }
    }

    // ---- Strip cache ----

    private val stripCacheFile get() = File(context.filesDir, "fold_feed_strip.json")

    /** The last strip loaded and when ([System.currentTimeMillis]), or 0 and nothing. */
    fun readStripCache(): Pair<Long, List<StripItem>> = runCatching {
        val file = stripCacheFile
        if (!file.exists()) return 0L to emptyList()
        file.lastModified() to StripJson.fromJson(file.readText())
    }.getOrDefault(0L to emptyList())

    fun writeStripCache(items: List<StripItem>) {
        runCatching {
            val tmp = File(context.filesDir, "fold_feed_strip.json.tmp")
            tmp.writeText(StripJson.toJson(items))
            tmp.renameTo(stripCacheFile)
        }
    }

    companion object {
        private const val PREFS = "fold_feed"
        private const val KEY_SOURCES = "sources"
        private const val KEY_KNOWN_DEFAULTS = "known_defaults"
        private const val KEY_NEW_BUILTINS = "new_builtins"
        private const val KEY_EDITION = "edition"
        private const val KEY_WEIGHTS = "weights"
        private const val KEY_LEARNING = "learning_v2"
        private const val KEY_HIDDEN = "hidden"
        private const val KEY_SEEN = "seen_stories"
        private const val KEY_LIKED = "liked"
        private const val KEY_STRIP_FOOTBALL = "strip_football"
        private const val KEY_STRIP_F1 = "strip_f1"
        private const val KEY_STRIP_WEATHER = "strip_weather"
        private const val KEY_STRIP_ORDER = "strip_order"
        private const val KEY_STRIP_SAVED = "strip_saved"
        private const val KEY_SAVED = "saved_stories"
        private const val KEY_SOURCE_FAILURES = "source_failures"
        private const val KEY_TEXT_SIZE = "text_size"
        private const val KEY_READING_FONT = "reading_font"
        private const val KEY_LINE_SPACING = "line_spacing"
        private const val KEY_HIGH_CONTRAST = "high_contrast"
        private const val KEY_LIGHTER_FEED = "lighter_feed"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_TOP_STORIES = "top_stories"
        private const val KEY_TOP_STORIES_CARD = "top_stories_card"
        private const val KEY_MATCH_REPORTS = "match_reports_followed_only"
        private const val KEY_TIME_FORMAT = "time_format"
        private const val KEY_TEMPERATURE_UNIT = "temperature_unit"
        private const val KEY_BACKUP_SAVED = "backup_saved_content"
        private const val KEY_MUTED_WORDS = "muted_words"
        private const val KEY_LAST_LAUNCHER = "last_launcher"
        private const val KEY_LAST_LAUNCHER_AT = "last_launcher_at"
        private const val KEY_DEFAULTS_GEN = "defaults_gen"
        private const val KEY_LEARNING_SINCE = "learning_since"
        private const val KEY_TOP_STORIES_FEED = "top_stories_feed"
        private const val KEY_READING_DAYS = "reading_days"
        private const val KEY_READING_ADDS = "reading_adds"
        const val KEY_FOLLOW_KINDS = "follow_kinds"
        const val KEY_SPORT_TEAMS = "sport_teams"
        const val KEY_FOLLOW_KIND_OVERRIDES = "follow_kind_overrides"
        private const val KEY_READING_AUTO_ADD = "reading_auto_add"
        private const val KEY_TOP_STORIES_CARD_CHOICE = "top_stories_card_choice"
        private const val KEY_RELATED_GRAPH = "related_graph"
        private const val KEY_RELATED_HUNT = "related_hunt"
        private const val KEY_STORY_OFF = "story_muted_sources"
        private const val KEY_OUTLET_MUTES = "outlet_mutes_migrated"

        /** Additions you accepted yourself kept in the log (automatic ones are all kept, for the cap). */
        private const val MAX_READING_LOG = 20

        /** Any of these in "fold_feed" means the install had feed data before ([DefaultsGen]). */
        private val EXISTING_MARKERS = listOf(
            KEY_SOURCES, KEY_LEARNING, KEY_WEIGHTS, KEY_EDITION, KEY_TOP_STORIES, KEY_HIDDEN, KEY_LIKED,
            KEY_STRIP_FOOTBALL, KEY_STRIP_F1, KEY_STRIP_WEATHER, KEY_LAST_LAUNCHER, KEY_SAVED,
        )
        internal const val MAX_HIDDEN = 500

        private const val KEY_BACKGROUND_OPACITY = "background_opacity"
        const val MIN_OPACITY = EffectiveGlass.MIN_OPACITY
        const val MAX_OPACITY = EffectiveGlass.MAX_OPACITY
        const val DEFAULT_OPACITY_DARK = EffectiveGlass.DEFAULT_OPACITY_DARK
        const val DEFAULT_OPACITY_LIGHT = EffectiveGlass.DEFAULT_OPACITY_LIGHT

        /** v1's weight range; v2 keeps it as e^±[InterestModel.MAX_LOG]. */
        const val MIN_WEIGHT = 0.25
        const val MAX_WEIGHT = 4.0

        const val TOPIC = "t:"
        const val SOURCE = "s:"
        const val PUBLISHER = "p:"

        fun topicKey(topic: String) = InterestKeys.topic(topic)
        fun sourceKey(sourceId: String) = InterestKeys.source(sourceId)
        fun publisherKey(publisher: String) = InterestKeys.publisher(publisher)

        @Volatile
        private var instance: FeedStore? = null

        fun get(context: Context): FeedStore = instance ?: synchronized(this) {
            instance ?: FeedStore(context.applicationContext).also {
                instance = it
                Outlets.noteSources(it.sources.value)
                it.migrateOutletMutes()
            }
        }
    }
}

/**
 * Fold Launcher: the built-in sources. Since Jan 2027 (cold start, docs/LEARNING.md) a new install
 * follows nothing: its first feed is Top stories ([TopStories], a setting rather than a source: the
 * edition's Google News headlines and sections, in the feed as ordinary cards) plus whatever broad
 * topics ([PRESET_TOPICS]) and publications the first-run setup switches on. Every built-in
 * publication ships switched off, as a suggestion; no topic, outlet or interest is pre-followed,
 * pinned or boosted. Every URL checked with curl.
 *
 * Installs from before that keep what they had: a saved list is never changed, and an install that
 * had never saved its list gets the old defaults frozen ([legacySources], [DefaultsGen]).
 *
 * Changed in Dec 2026 from a personal list: the sources added by that change ([ADDED_DEC_2026])
 * appear switched OFF on an install that already has a saved list, so an update never changes
 * what an existing feed shows.
 */
object FeedDefaults {
    /**
     * Broad topics the first-run setup and Topics offer as suggestion chips (Google News searches
     * in the edition). Named like Top stories' sections where there is one, so the learning shares
     * what it knows. Nothing here is followed until you tap it.
     */
    val PRESET_TOPICS = listOf(
        "World news",
        "Business",
        "Technology",
        "Science",
        "Sport",
        "Entertainment",
        "Health",
    )

    private val BBC_FOOTBALL = FeedSource.rss(
        "https://feeds.bbci.co.uk/sport/football/rss.xml",
        "BBC Sport · Football",
        "Football",
        "https://www.bbc.co.uk/sport/football",
        builtIn = true,
        enabled = false,
    )
    private val BBC_SCIENCE = FeedSource.rss(
        "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml",
        "BBC News · Science",
        "Science",
        "https://www.bbc.co.uk/news/science_and_environment",
        builtIn = true,
        enabled = false,
    )

    private val UK_ONLY = setOf(Edition.UK)

    /** The topic names the Film & TV and Gaming built-ins count towards. */
    const val FILM_TV = "Film & TV"
    const val GAMING = "Gaming"

    /**
     * Built-in publications with their region tags: null is every edition (international sites),
     * else the editions that ship it. All ship switched off (suggestions in setup and Publications).
     */
    private val PUBLICATIONS: List<Pair<FeedSource, Set<Edition>?>> = listOf(
        FeedSource.rss("https://feeds.bbci.co.uk/news/rss.xml", "BBC News", "UK news", "https://www.bbc.co.uk/news", builtIn = true, enabled = false) to UK_ONLY,
        BBC_FOOTBALL to UK_ONLY,
        FeedSource.rss("https://feeds.bbci.co.uk/news/technology/rss.xml", "BBC News · Technology", "Technology", "https://www.bbc.co.uk/news/technology", builtIn = true, enabled = false) to UK_ONLY,
        BBC_SCIENCE to UK_ONLY,
        FeedSource.rss("https://www.theverge.com/rss/index.xml", "The Verge", "Technology", "https://www.theverge.com", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://feeds.arstechnica.com/arstechnica/index", "Ars Technica", "Technology", "https://arstechnica.com", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://collider.com/feed/", "Collider", FILM_TV, "https://collider.com", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://feeds.feedburner.com/ign/movies-articles", "IGN · Movies", FILM_TV, "https://www.ign.com/movies", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://rss.onebauer.media/api/feed-aggregator?hostname=https://www.empireonline.com", "Empire", FILM_TV, "https://www.empireonline.com", builtIn = true, enabled = false) to UK_ONLY,
        FeedSource.rss("https://deadline.com/feed/", "Deadline", FILM_TV, "https://deadline.com", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://variety.com/feed/", "Variety", FILM_TV, "https://variety.com", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://www.hollywoodreporter.com/feed/", "The Hollywood Reporter", FILM_TV, "https://www.hollywoodreporter.com", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://screenrant.com/feed/", "Screen Rant", FILM_TV, "https://screenrant.com", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://www.slashfilm.com/feed/", "/Film", FILM_TV, "https://www.slashfilm.com", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml", "BBC News · Entertainment & Arts", FILM_TV, "https://www.bbc.co.uk/news/entertainment_and_arts", builtIn = true, enabled = false) to UK_ONLY,
        FeedSource.rss("https://www.bbc.com/culture/feed.rss", "BBC Culture", FILM_TV, "https://www.bbc.com/culture", builtIn = true, enabled = false) to UK_ONLY,
        FeedSource.rss("https://www.theguardian.com/uk/film/rss", "The Guardian · Film", FILM_TV, "https://www.theguardian.com/uk/film", builtIn = true, enabled = false) to UK_ONLY,
        FeedSource.rss("https://feeds.feedburner.com/ign/games-all", "IGN · Games", GAMING, "https://www.ign.com/games", builtIn = true, enabled = false) to null,
        FeedSource.rss("https://www.eurogamer.net/feed", "Eurogamer", GAMING, "https://www.eurogamer.net", builtIn = true, enabled = false) to UK_ONLY,
        FeedSource.rss("https://www.videogameschronicle.com/feed/", "VGC", GAMING, "https://www.videogameschronicle.com", builtIn = true, enabled = false) to null,
        // Regional editions (Dec 2026): each edition's national news. Every URL checked with curl.
        FeedSource.rss("https://www.rte.ie/feeds/rss/?index=/news/", "RTÉ News", "Ireland news", "https://www.rte.ie/news", builtIn = true, enabled = false) to setOf(Edition.IE),
        FeedSource.rss("https://feeds.npr.org/1001/rss.xml", "NPR News", "US news", "https://www.npr.org", builtIn = true, enabled = false) to setOf(Edition.US),
        FeedSource.rss("https://www.cbc.ca/webfeed/rss/rss-topstories", "CBC News", "Canada news", "https://www.cbc.ca/news", builtIn = true, enabled = false) to setOf(Edition.CA),
        FeedSource.rss("https://www.abc.net.au/news/feed/51120/rss.xml", "ABC News", "Australia news", "https://www.abc.net.au/news", builtIn = true, enabled = false) to setOf(Edition.AU),
        FeedSource.rss("https://www.thehindu.com/news/national/feeder/default.rss", "The Hindu", "India news", "https://www.thehindu.com", builtIn = true, enabled = false) to setOf(Edition.IN),
        FeedSource.rss("https://www.tagesschau.de/index~rss2.xml", "tagesschau", "Nachrichten", "https://www.tagesschau.de", builtIn = true, enabled = false) to setOf(Edition.DE),
        FeedSource.rss("https://www.heise.de/rss/heise-atom.xml", "heise online", "Technik", "https://www.heise.de", builtIn = true, enabled = false) to setOf(Edition.DE),
        FeedSource.rss("https://www.lemonde.fr/rss/une.xml", "Le Monde", "Actualités", "https://www.lemonde.fr", builtIn = true, enabled = false) to setOf(Edition.FR),
        FeedSource.rss("https://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/portada", "El País", "Noticias", "https://elpais.com", builtIn = true, enabled = false) to setOf(Edition.ES),
        FeedSource.rss("https://www.ansa.it/sito/ansait_rss.xml", "ANSA", "Notizie", "https://www.ansa.it", builtIn = true, enabled = false) to setOf(Edition.IT),
        FeedSource.rss("https://g1.globo.com/rss/g1/", "g1", "Notícias", "https://g1.globo.com", builtIn = true, enabled = false) to setOf(Edition.BR),
        FeedSource.rss("https://feeds.nos.nl/nosnieuwsalgemeen", "NOS Nieuws", "Nieuws", "https://nos.nl", builtIn = true, enabled = false) to setOf(Edition.NL),
        FeedSource.rss("https://tvn24.pl/najnowsze.xml", "TVN24", "Wiadomości", "https://tvn24.pl", builtIn = true, enabled = false) to setOf(Edition.PL),
    )

    /**
     * Built-ins no longer shipped (Jan 2027: niche picks taken out of the neutral catalogue). An
     * install that has them keeps them; their region tags still decide what an edition switch keeps.
     */
    private val RETIRED_REGIONS: Map<String, Set<Edition>?> = mapOf(
        "rss:https://feeds.bbci.co.uk/sport/formula1/rss.xml" to UK_ONLY,
        "rss:https://www.autocar.co.uk/rss" to UK_ONLY,
        "rss:https://www.gamedeveloper.com/rss.xml" to null,
        "rss:https://www.gamesindustry.biz/feed" to null,
        "rss:https://electrek.co/feed/" to null,
        "rss:https://www.androidpolice.com/feed/" to null,
        "rss:https://www.motorsport.com/rss/f1/news/" to null,
    )

    /**
     * The built-ins that were switched on in the defaults before Jan 2027 (the general news,
     * technology, science and football starter set, and each edition's national news), for
     * [legacySources] only.
     */
    private val LEGACY_ON: Set<String> = PUBLICATIONS.map { it.first }
        .filter { it.topic !in setOf(FILM_TV, GAMING) }
        .mapTo(HashSet()) { it.id }

    /** The editions a built-in ships in (its region tags), or null for every edition / not built in. */
    fun regionsOf(id: String): Set<Edition>? = PUBLICATIONS.firstOrNull { it.first.id == id }?.second ?: RETIRED_REGIONS[id]

    /** Whether a built-in (by id) belongs in [edition]: international ones and Google News topics always do. */
    fun availableIn(id: String, edition: Edition): Boolean = regionsOf(id)?.contains(edition) ?: true

    /** The built-ins a new install in [edition] starts with: its publications, all switched off. */
    fun sources(edition: Edition = Edition.LEGACY): List<FeedSource> =
        PUBLICATIONS.filter { (_, regions) -> regions == null || edition in regions }.map { it.first }

    /**
     * What an install from before Jan 2027 that never saved its list was showing: the same
     * publications with the old starter set switched on. Saved once ([FeedStore]) so it never moves.
     */
    fun legacySources(edition: Edition = Edition.LEGACY): List<FeedSource> =
        sources(edition).map { if (it.id in LEGACY_ON) it.copy(enabled = true) else it }

    /** Every built-in id in any edition (so one switched away isn't mistaken for a new built-in). */
    val ALL_IDS: Set<String> by lazy { Edition.entries.flatMapTo(HashSet()) { e -> sources(e).map { it.id } } + RETIRED_REGIONS.keys }

    /** The built-ins the Dec 2026 neutral set added; on an existing install they arrive switched off. */
    val ADDED_DEC_2026: Set<String> = setOf(
        BBC_FOOTBALL.id,
        BBC_SCIENCE.id,
    )

    /** A built-in that appears on an install with a saved list: switched off if [ADDED_DEC_2026]. */
    fun forExistingInstall(source: FeedSource): FeedSource =
        if (source.id in ADDED_DEC_2026) source.copy(enabled = false) else source
}

/**
 * Which defaults an install lives with, decided once at the first start of this version and
 * stored ("defaults_gen"): [LEGACY] for an install that already had feed data (its settings keep
 * the old defaults: strip pills on, the old starter publications), [NEUTRAL] for a new one (cold
 * start: nothing followed, strip pills off until setup turns them on, Top stories in the feed, a
 * learning that starts cold, LearningMaturity). Pure, unit tested (FeedDefaultsTest).
 */
enum class DefaultsGen(val value: Int) {
    LEGACY(1),
    NEUTRAL(2),
    ;

    companion object {
        /** The stored generation, else [LEGACY] when [hadFeedData], else [NEUTRAL]. */
        fun decide(stored: Int?, hadFeedData: Boolean): DefaultsGen =
            entries.firstOrNull { it.value == stored } ?: if (hadFeedData) LEGACY else NEUTRAL
    }
}
