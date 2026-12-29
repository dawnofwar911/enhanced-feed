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
import dev.dawnofwar911.enhancedfeed.learning.InterestCodec
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestMigration
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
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

    private val _sources = MutableStateFlow(loadSources())
    val sources: StateFlow<List<FeedSource>> = _sources.asStateFlow()

    private val _interests = MutableStateFlow(loadInterests())

    /** What the feed has learned (feed learning v2). Change it with [learn]. */
    val interests: StateFlow<InterestModel> = _interests.asStateFlow()

    private val _hidden = MutableStateFlow(loadHidden())
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    private val _liked = MutableStateFlow(loadLiked())

    /** Stories whose heart is on ("More like this"). */
    val liked: StateFlow<Set<String>> = _liked.asStateFlow()

    private val _strip = MutableStateFlow(loadStrip())
    val strip: StateFlow<StripSettings> = _strip.asStateFlow()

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
        val v = _backgroundOpacity.value
        return (if (v < 0) (if (dark) DEFAULT_OPACITY_DARK else DEFAULT_OPACITY_LIGHT) else v) / 100f
    }

    data class StripSettings(val football: Boolean = true, val f1: Boolean = true, val weather: Boolean = true)

    /** What an action changed, so the feed can offer Undo. */
    data class Snapshot(val interests: InterestModel, val hidden: Set<String>, val sources: List<FeedSource>)

    fun snapshot() = Snapshot(_interests.value, _hidden.value, _sources.value)

    fun restore(snapshot: Snapshot) {
        saveInterests(snapshot.interests)
        saveHidden(snapshot.hidden)
        saveSources(snapshot.sources)
    }

    // ---- Sources ----

    private fun loadSources(): List<FeedSource> {
        val text = prefs.getString(KEY_SOURCES, null) ?: return FeedDefaults.sources()
        val stored = runCatching {
            val a = JSONArray(text)
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(FeedSource::fromJson) }
        }.getOrNull() ?: return FeedDefaults.sources()
        // Built-in sources added in a later version appear (switched as shipped); removed ones stay gone.
        val known = prefs.getStringSet(KEY_KNOWN_DEFAULTS, emptySet()).orEmpty()
        val added = FeedDefaults.sources().filter { it.id !in known && stored.none { s -> s.id == it.id } }
        return stored + added
    }

    fun saveSources(list: List<FeedSource>) {
        val clean = list.distinctBy { it.id }
        prefs.edit()
            .putString(KEY_SOURCES, JSONArray().apply { clean.forEach { put(it.toJson()) } }.toString())
            .putStringSet(KEY_KNOWN_DEFAULTS, FeedDefaults.sources().map { it.id }.toSet())
            .apply()
        _sources.value = clean
    }

    fun setEnabled(id: String, enabled: Boolean) =
        saveSources(_sources.value.map { if (it.id == id) it.copy(enabled = enabled) else it })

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

    fun removeSource(id: String) = saveSources(_sources.value.filterNot { it.id == id && !it.builtIn })

    // ---- Learning ----

    /** v1's weights (key to multiplier, 0 = muted), as Origami and Enhanced Feed before v2 kept them. */
    private fun loadV1Weights(): Map<String, Double> = runCatching {
        val o = JSONObject(prefs.getString(KEY_WEIGHTS, null) ?: return emptyMap())
        o.keys().asSequence().associateWith { o.optDouble(it, 1.0) }
    }.getOrDefault(emptyMap())

    /** The v2 model; on the first run after the update, migrated from v1's weights (kept as they were). */
    private fun loadInterests(): InterestModel {
        val now = System.currentTimeMillis()
        prefs.getString(KEY_LEARNING, null)?.let { text ->
            InterestCodec.decode(text)?.let { return it.pruned(now, weakToo = true) }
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

    fun mutedPublishers(): List<String> = _interests.value.interests
        .filter { it.key.startsWith(PUBLISHER) && it.value.muted }
        .map { (key, i) -> i.label.ifBlank { key.removePrefix(PUBLISHER) } }
        .sorted()

    /** "Reset all learning": every interest, pin and mute, plus hidden and liked stories. */
    fun resetLearning() {
        saveInterests(InterestModel())
        saveHidden(emptySet())
        prefs.edit().remove(KEY_LIKED).apply()
        _liked.value = emptySet()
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

    private fun loadStrip() = StripSettings(
        football = prefs.getBoolean(KEY_STRIP_FOOTBALL, true),
        f1 = prefs.getBoolean(KEY_STRIP_F1, true),
        weather = prefs.getBoolean(KEY_STRIP_WEATHER, true),
    )

    fun saveStrip(settings: StripSettings) {
        prefs.edit()
            .putBoolean(KEY_STRIP_FOOTBALL, settings.football)
            .putBoolean(KEY_STRIP_F1, settings.f1)
            .putBoolean(KEY_STRIP_WEATHER, settings.weather)
            .apply()
        _strip.value = settings
    }

    // ---- Import from Origami (importer/FeedImporter, docs/LAUNCHER_INTEGRATION.md section 6) ----

    /** Whether [key] of "fold_feed" was ever written (the import fills only keys that were not). */
    internal fun hasKey(key: String): Boolean = prefs.contains(key)

    /** Sources from Origami's "sources" JSON (and its "known_defaults"); false when unreadable. */
    internal fun importSources(json: String, knownDefaults: Set<String>?): Boolean {
        val parsed = runCatching {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(FeedSource::fromJson) }
        }.getOrNull() ?: return false
        val clean = parsed.distinctBy { it.id }
        prefs.edit()
            .putString(KEY_SOURCES, JSONArray().apply { clean.forEach { put(it.toJson()) } }.toString())
            .putStringSet(KEY_KNOWN_DEFAULTS, knownDefaults ?: FeedDefaults.sources().map { it.id }.toSet())
            .apply()
        _sources.value = loadSources()
        return true
    }

    /** The raw string stored under [key], or null when never set. */
    internal fun rawString(key: String): String? = prefs.getString(key, null)

    /** The model after Origami's v1 weights were merged in (FeedImportPlan.planInterests). */
    internal fun importInterests(model: InterestModel) = saveInterests(model)

    /** The backdrop opacity as Origami stored it: 30-90, or -1 for the default. */
    internal fun importOpacity(percent: Int) {
        val v = if (percent < 0) -1 else percent.coerceIn(MIN_OPACITY, MAX_OPACITY)
        prefs.edit().putInt(KEY_BACKGROUND_OPACITY, v).apply()
        _backgroundOpacity.value = v
    }

    internal fun hiddenList(): List<String> = _hidden.value.toList()

    internal fun likedList(): List<String> = _liked.value.toList()

    internal fun importHidden(ids: List<String>) = saveHidden(ids.toCollection(LinkedHashSet()))

    internal fun importLiked(ids: List<String>) {
        val set = ids.takeLast(MAX_HIDDEN).toCollection(LinkedHashSet())
        prefs.edit().putString(KEY_LIKED, JSONArray(set.toList()).toString()).apply()
        _liked.value = set
    }

    /** The stored strip switch [key] (one of [STRIP_KEYS]), or null when never set. */
    internal fun storedStrip(key: String): Boolean? = if (prefs.contains(key)) prefs.getBoolean(key, true) else null

    internal fun importStrip(key: String, on: Boolean) {
        prefs.edit().putBoolean(key, on).apply()
        _strip.value = loadStrip()
    }

    /** The stored backdrop opacity, or null when never set (or -1, the default). */
    internal fun storedOpacity(): Int? = prefs.getInt(KEY_BACKGROUND_OPACITY, -1).takeIf { it >= 0 }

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
        private const val KEY_WEIGHTS = "weights"
        private const val KEY_LEARNING = "learning_v2"
        private const val KEY_HIDDEN = "hidden"
        private const val KEY_LIKED = "liked"
        private const val KEY_STRIP_FOOTBALL = "strip_football"
        private const val KEY_STRIP_F1 = "strip_f1"
        private const val KEY_STRIP_WEATHER = "strip_weather"
        internal const val MAX_HIDDEN = 500

        /** Origami's "fold_feed" key names, the same here (import_settings). */
        internal const val IMPORT_KEY_SOURCES = KEY_SOURCES
        internal const val IMPORT_KEY_KNOWN_DEFAULTS = KEY_KNOWN_DEFAULTS
        internal const val IMPORT_KEY_WEIGHTS = KEY_WEIGHTS
        internal const val IMPORT_KEY_HIDDEN = KEY_HIDDEN
        internal const val IMPORT_KEY_LIKED = KEY_LIKED
        internal const val IMPORT_KEY_BACKGROUND_OPACITY = "background_opacity"
        internal val STRIP_KEYS = listOf(KEY_STRIP_FOOTBALL, KEY_STRIP_F1, KEY_STRIP_WEATHER)
        private const val KEY_BACKGROUND_OPACITY = "background_opacity"
        const val MIN_OPACITY = 30
        const val MAX_OPACITY = 90
        const val DEFAULT_OPACITY_DARK = 58
        const val DEFAULT_OPACITY_LIGHT = 65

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
            instance ?: FeedStore(context.applicationContext).also { instance = it }
        }
    }
}

/** Fold Launcher: the sources a new install starts with, from a neutral starter set. Every URL checked with curl. */
object FeedDefaults {
    val PRESET_TOPICS = listOf(
        "McLaren F1",
        "Formula 1",
        "Tottenham Hotspur",
        "England football",
        "Premier League",
        "Game development",
        "Godot Engine",
        "Unreal Engine",
        "Electric cars",
        "Technology",
        "Cycling",
        "Android",
        "Samsung Galaxy",
        "Engineering",
        "UK news",
        "Oxford",
    )

    fun sources(): List<FeedSource> = listOf(
        FeedSource.googleNews("McLaren F1", builtIn = true),
        FeedSource.googleNews("Tottenham Hotspur", builtIn = true),
        FeedSource.googleNews("England football", builtIn = true),
        FeedSource.googleNews("Game development", builtIn = true),
        FeedSource.googleNews("Electric cars", builtIn = true),
        FeedSource.googleNews("Technology", builtIn = true),
        FeedSource.googleNews("Cycling", builtIn = true, enabled = false),
        FeedSource.googleNews("Android", builtIn = true),
        FeedSource.rss("https://feeds.bbci.co.uk/news/rss.xml", "BBC News", "UK news", "https://www.bbc.co.uk/news", builtIn = true),
        FeedSource.rss("https://feeds.bbci.co.uk/sport/formula1/rss.xml", "BBC Sport · Formula 1", "Formula 1", "https://www.bbc.co.uk/sport/formula1", builtIn = true),
        FeedSource.rss(
            "https://feeds.bbci.co.uk/sport/football/teams/tottenham-hotspur/rss.xml",
            "BBC Sport · Tottenham Hotspur",
            "Tottenham Hotspur",
            "https://www.bbc.co.uk/sport/football/teams/tottenham-hotspur",
            builtIn = true,
        ),
        FeedSource.rss("https://feeds.bbci.co.uk/news/technology/rss.xml", "BBC News · Technology", "Technology", "https://www.bbc.co.uk/news/technology", builtIn = true),
        FeedSource.rss("https://www.theverge.com/rss/index.xml", "The Verge", "Technology", "https://www.theverge.com", builtIn = true),
        FeedSource.rss("https://feeds.arstechnica.com/arstechnica/index", "Ars Technica", "Technology", "https://arstechnica.com", builtIn = true),
        FeedSource.rss("https://www.gamedeveloper.com/rss.xml", "Game Developer", "Game development", "https://www.gamedeveloper.com", builtIn = true),
        FeedSource.rss("https://www.gamesindustry.biz/feed", "GamesIndustry.biz", "Game development", "https://www.gamesindustry.biz", builtIn = true, enabled = false),
        FeedSource.rss("https://www.autocar.co.uk/rss", "Autocar", "Cars", "https://www.autocar.co.uk", builtIn = true),
        FeedSource.rss("https://electrek.co/feed/", "Electrek", "Electric cars", "https://electrek.co", builtIn = true, enabled = false),
        FeedSource.rss("https://www.androidpolice.com/feed/", "Android Police", "Android", "https://www.androidpolice.com", builtIn = true),
        FeedSource.rss("https://www.motorsport.com/rss/f1/news/", "Motorsport.com · F1", "Formula 1", "https://www.motorsport.com/f1", builtIn = true, enabled = false),
    )
}
