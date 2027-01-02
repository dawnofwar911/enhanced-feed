/*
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

import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import org.json.JSONArray
import org.json.JSONObject

/**
 * Settings › About › Backup & restore: the backup file's schema, as pure functions (BackupTest).
 *
 * A backup is one JSON object:
 * ```
 * {
 *   "format": "enhanced-feed-backup", "version": 1,
 *   "app": { "versionName": "1.0.0-abc1234", "versionCode": 150 }, "exportedAt": 1767119400000,
 *   "settings": { "fold_feed": { "text_size": "large", ... }, "feed_prefs": { ... }, ... },
 *   "sources": [ FeedSource ... ],            // topics (Google News) and publications (RSS/Atom)
 *   "footballTeams": [ team ... ],            // GlanceFootballTeams' stored form
 *   "savedStories": { "content": "full" | "links", "items": [ ... ] },
 *   "choices": [ { "key": "t:formula 1", "label": "Formula 1", "state": "follow" | "mute", "story": true } ]
 * }
 * ```
 * Only the settings in [SETTINGS] are written or read back, each with its type, so a backup never
 * carries a secret, a location, the learned scores, caches or the update state, and a hand-edited
 * file can't set anything else. Your follows and mutes are choices, not learning, so they go in
 * [Content.choices] (muted words are a setting); restoring adds them to what is there. A newer [VERSION] than this app knows is refused rather than guessed at;
 * an older one is read with today's rules (fields it lacks are left as they are).
 */
object Backup {
    const val FORMAT = "enhanced-feed-backup"
    const val VERSION = 1

    const val FILE_FEED = "fold_feed"
    const val FILE_PREFS = "feed_prefs"
    const val FILE_UPDATES = "app_updates"
    const val FILE_SETUP = "app_setup"

    enum class Type { BOOL, INT, STRING }

    data class Key(val file: String, val key: String, val type: Type)

    /** Every setting a backup carries (docs/SETTINGS.md, "Backup & restore"). */
    val SETTINGS: List<Key> = listOf(
        Key(FILE_FEED, "edition", Type.STRING),
        Key(FILE_FEED, "strip_football", Type.BOOL),
        Key(FILE_FEED, "strip_f1", Type.BOOL),
        Key(FILE_FEED, "strip_weather", Type.BOOL),
        Key(FILE_FEED, "strip_saved", Type.BOOL),
        Key(FILE_FEED, "strip_order", Type.STRING),
        Key(FILE_FEED, "text_size", Type.STRING),
        Key(FILE_FEED, "reading_font", Type.STRING),
        Key(FILE_FEED, "line_spacing", Type.STRING),
        Key(FILE_FEED, "high_contrast", Type.BOOL),
        Key(FILE_FEED, "lighter_feed", Type.BOOL),
        Key(FILE_FEED, "haptics", Type.BOOL),
        Key(FILE_FEED, "top_stories", Type.BOOL),
        Key(FILE_FEED, "top_stories_card", Type.BOOL),
        Key(FILE_FEED, "top_stories_card_choice", Type.STRING),
        Key(FILE_FEED, "top_stories_feed", Type.BOOL),
        Key(FILE_FEED, "reading_auto_add", Type.BOOL),
        Key(FILE_FEED, "background_opacity", Type.INT),
        Key(FILE_FEED, "time_format", Type.STRING),
        Key(FILE_FEED, "temperature_unit", Type.STRING),
        Key(FILE_FEED, "muted_words", Type.STRING),
        Key(FILE_FEED, "match_reports_followed_only", Type.BOOL),
        // Your "Move to Topics / People & teams" corrections (FollowKinds); Wikidata's answers are looked up again.
        Key(FILE_FEED, "follow_kind_overrides", Type.STRING),
        Key(FILE_PREFS, "pref_glassBlurEnabled", Type.BOOL),
        Key(FILE_PREFS, "pref_glassBlurStyle", Type.STRING),
        Key(FILE_PREFS, "pref_glassBlurRadius", Type.INT),
        Key(FILE_PREFS, "pref_colourSource", Type.STRING),
        Key(FILE_PREFS, "pref_glassLiveWallpaperCapture", Type.BOOL),
        Key(FILE_PREFS, "pref_glassLiveWallpaperFps", Type.INT),
        Key(FILE_UPDATES, "update_channel", Type.STRING),
        Key(FILE_UPDATES, "auto_check", Type.BOOL),
        Key(FILE_SETUP, "whats_new_enabled", Type.BOOL),
        Key(FILE_SETUP, "health_card", Type.BOOL),
    )

    /** What a backup holds. [settings]: file to key to value (Boolean, Int or String). */
    data class Content(
        val settings: Map<String, Map<String, Any>>,
        /** Topics and publications; null when the file has none (they are then left as they are). */
        val sources: List<FeedSource>?,
        /** The football pill's teams; null when the file has none. */
        val footballTeams: List<GlanceFootballTeams.Team>?,
        val saved: List<SavedStory>,
        /** Saved stories as links only (no title, source or picture). */
        val savedLinksOnly: Boolean = false,
        /** Follows and mutes (topics, people, outlets, sites); null when the file has none. */
        val choices: List<Choice>? = null,
    )

    /** One follow or mute: an interest key ([InterestKeys]), its name, and whether it was muted from a story. */
    data class Choice(val key: String, val label: String, val follow: Boolean, val fromStory: Boolean = false)

    private val CHOICE_PREFIXES = listOf(InterestKeys.TOPIC, InterestKeys.ENTITY, InterestKeys.PUBLISHER, InterestKeys.SITE, InterestKeys.SOURCE)
    private val CONTROL = Regex("[\\t\\r\\n]+")
    private const val MAX_CHOICES = 2_000

    /** A choice read from a file: a known kind of key, cleaned, with a sane name, or null. */
    private fun choiceFrom(o: JSONObject): Choice? {
        val key = CONTROL.replace(o.optString("key"), " ").trim().take(200)
        if (CHOICE_PREFIXES.none { key.startsWith(it) } || key.length <= 2) return null
        val follow = when (o.optString("state")) {
            "follow" -> true
            "mute" -> false
            else -> return null
        }
        val label = CONTROL.replace(o.optString("label"), " ").trim().take(120)
        return Choice(key, label, follow, fromStory = !follow && o.optBoolean("story"))
    }

    data class Meta(val versionName: String, val versionCode: Int, val exportedAt: Long)

    sealed interface Parsed {
        data class Ok(val content: Content, val meta: Meta, val version: Int, val skippedSettings: Int) : Parsed

        data class Error(val reason: Reason) : Parsed
    }

    enum class Reason { NOT_JSON, NOT_A_BACKUP, NEWER_VERSION }

    /** What the import preview lists before anything changes. */
    data class Preview(
        val settings: Int,
        val topics: Int,
        val publications: Int,
        val teams: Int,
        val saved: Int,
        val savedLinksOnly: Boolean,
        val appVersion: String,
        val exportedAt: Long,
        val follows: Int = 0,
        val mutes: Int = 0,
    )

    /** Only the whitelisted settings, each of its declared type; anything else is dropped. */
    fun filterSettings(raw: Map<String, Map<String, Any?>>): Map<String, Map<String, Any>> {
        val out = LinkedHashMap<String, MutableMap<String, Any>>()
        for (k in SETTINGS) {
            val v = raw[k.file]?.get(k.key) ?: continue
            val typed: Any = when (k.type) {
                Type.BOOL -> v as? Boolean ?: continue
                Type.INT -> when (v) {
                    is Int -> v
                    is Long -> v.toInt()
                    is Number -> v.toInt()
                    else -> continue
                }
                Type.STRING -> v as? String ?: continue
            }
            out.getOrPut(k.file) { LinkedHashMap() }[k.key] = typed
        }
        return out
    }

    fun encode(content: Content, meta: Meta): String {
        val settings = JSONObject()
        for ((file, values) in filterSettings(content.settings)) {
            val o = JSONObject()
            for ((key, v) in values) o.put(key, v)
            settings.put(file, o)
        }
        val saved = JSONArray()
        for (s in content.saved) {
            saved.put(
                if (content.savedLinksOnly) {
                    JSONObject().put("link", s.link).put("savedAt", s.savedAt)
                } else {
                    s.toJson()
                },
            )
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("app", JSONObject().put("versionName", meta.versionName).put("versionCode", meta.versionCode))
            .put("exportedAt", meta.exportedAt)
            .put("settings", settings)
            .put("sources", JSONArray().apply { content.sources.orEmpty().distinctBy { it.id }.forEach { put(it.toJson()) } })
            .put("footballTeams", JSONArray(GlanceFootballTeams.encode(content.footballTeams.orEmpty())))
            .put("savedStories", JSONObject().put("content", if (content.savedLinksOnly) "links" else "full").put("items", saved))
            .put(
                "choices",
                JSONArray().apply {
                    content.choices.orEmpty().distinctBy { it.key }.forEach { c ->
                        put(
                            JSONObject().put("key", c.key).put("label", c.label).put("state", if (c.follow) "follow" else "mute")
                                .apply { if (!c.follow && c.fromStory) put("story", true) },
                        )
                    }
                },
            )
            .toString(2)
    }

    fun decode(text: String): Parsed {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return Parsed.Error(Reason.NOT_JSON)
        if (o.optString("format") != FORMAT) return Parsed.Error(Reason.NOT_A_BACKUP)
        val version = o.optInt("version", 0)
        if (version < 1) return Parsed.Error(Reason.NOT_A_BACKUP)
        if (version > VERSION) return Parsed.Error(Reason.NEWER_VERSION)

        val raw = LinkedHashMap<String, Map<String, Any?>>()
        var total = 0
        o.optJSONObject("settings")?.let { s ->
            for (file in s.keys()) {
                val f = s.optJSONObject(file) ?: continue
                val m = LinkedHashMap<String, Any?>()
                for (key in f.keys()) {
                    m[key] = f.opt(key)
                    total++
                }
                raw[file] = m
            }
        }
        val settings = filterSettings(raw)
        val kept = settings.values.sumOf { it.size }

        val sources = o.optJSONArray("sources")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(FeedSource::fromJson) }.distinctBy { it.id }
        }?.takeIf { it.isNotEmpty() }
        val teams = o.optJSONArray("footballTeams")?.let { GlanceFootballTeams.decode(it.toString(), null, null) }

        val savedObj = o.optJSONObject("savedStories")
        val linksOnly = savedObj?.optString("content") == "links"
        val saved = savedObj?.optJSONArray("items")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::savedFrom) }
        }.orEmpty()

        val choices = o.optJSONArray("choices")?.let { a ->
            (0 until minOf(a.length(), MAX_CHOICES)).mapNotNull { i -> a.optJSONObject(i)?.let(::choiceFrom) }.distinctBy { it.key }
        }?.takeIf { it.isNotEmpty() }

        val app = o.optJSONObject("app")
        val meta = Meta(app?.optString("versionName").orEmpty(), app?.optInt("versionCode", 0) ?: 0, o.optLong("exportedAt", 0L))
        return Parsed.Ok(Content(settings, sources, teams, SavedStories.decode(SavedStories.encode(saved)), linksOnly, choices), meta, version, total - kept)
    }

    /** A saved story from a backup: full details, or a link alone (its title is then the link). */
    private fun savedFrom(o: JSONObject): SavedStory? {
        SavedStory.fromJson(o)?.let { return it }
        val link = o.optString("link").trim().ifEmpty { return null }
        if (!link.startsWith("http://") && !link.startsWith("https://")) return null
        return SavedStory(id = link, title = link, source = "", imageUrl = null, link = link, savedAt = o.optLong("savedAt"))
    }

    fun preview(parsed: Parsed.Ok): Preview = Preview(
        settings = parsed.content.settings.values.sumOf { it.size },
        topics = parsed.content.sources.orEmpty().count { it.kind == FeedSource.Kind.GOOGLE_NEWS },
        publications = parsed.content.sources.orEmpty().count { it.kind == FeedSource.Kind.RSS },
        teams = parsed.content.footballTeams?.size ?: 0,
        saved = parsed.content.saved.size,
        savedLinksOnly = parsed.content.savedLinksOnly,
        appVersion = parsed.meta.versionName,
        exportedAt = parsed.meta.exportedAt,
        follows = parsed.content.choices.orEmpty().count { it.follow },
        mutes = parsed.content.choices.orEmpty().count { !it.follow },
    )

    /**
     * The sources after an import: the backup's list in its order, then any built-in this app ships
     * that the backup doesn't mention (a newer built-in), as it would arrive on an existing install.
     */
    fun mergeSources(backup: List<FeedSource>, defaults: List<FeedSource>, forExisting: (FeedSource) -> FeedSource): List<FeedSource> {
        val ids = backup.map { it.id }.toSet()
        val urls = backup.map { it.url }.toSet()
        return backup + defaults.filter { it.id !in ids && it.url !in urls }.map(forExisting)
    }

    /** Saved stories after an import: the backup's added to the current ones, one per story, newest first. */
    fun mergeSaved(current: List<SavedStory>, backup: List<SavedStory>): List<SavedStory> =
        backup.fold(current) { list, s -> SavedStories.restore(list, s) }
}
