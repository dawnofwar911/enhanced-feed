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

package dev.dawnofwar911.enhancedfeed.importer

import android.content.Context
import android.os.Bundle
import android.util.Log
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.importer.FeedImportPlan.Outcome
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * import_settings (docs/LAUNCHER_INTEGRATION.md, section 6): Origami hands over its built-in feed's
 * state, so the move to Enhanced Feed keeps the sources, the on-device learning and the hidden and
 * liked stories. Called by [FeedImportProvider] once the caller's signing certificate checked out.
 *
 * "fold_feed" keeps Origami's file and key names ([FeedStore]); glass and teams use Origami's
 * PreferenceManager keys ([FeedPrefs]). Enhanced Feed's own values win unless overwrite
 * ([FeedImportPlan]). Never logs a value.
 */
object FeedImporter {
    private const val TAG = "FeedImport"

    const val METHOD_IMPORT_SETTINGS = "import_settings"
    const val IMPORT_VERSION = 1

    private const val P = "dev.dawnofwar911.feed.import."
    const val EXTRA_VERSION = P + "version"
    const val EXTRA_OVERWRITE = P + "overwrite"
    const val EXTRA_FOLD_FEED = P + "fold_feed"
    const val EXTRA_FOLD_FEED_JSON = P + "fold_feed_json"
    const val EXTRA_FEED_PREFS = P + "feed_prefs"
    const val EXTRA_FEED_PREFS_JSON = P + "feed_prefs_json"

    // The report Bundle call() returns
    const val REPORT_VERSION = "version"
    const val REPORT_RESULT = "result"
    const val REPORT_APPLIED = "applied"
    const val REPORT_UNCHANGED = "unchanged"
    const val REPORT_KEPT = "kept"
    const val REPORT_UNKNOWN = "unknown"
    const val REPORT_INVALID = "invalid"
    const val REPORT_COUNTS = "counts"
    const val RESULT_IMPORTED = 1
    const val RESULT_REFUSED = 0

    /** Report name prefixes: which store a name belongs to. */
    const val PREFIX_FOLD_FEED = "fold_feed."
    const val PREFIX_FEED_PREFS = "feed_prefs."

    private const val LOG_FILE = "feed_import"
    private const val LOG_LAST = "last"

    @Synchronized
    fun import(context: Context, callerPackage: String, extras: Bundle): FeedImportPlan.Report {
        val overwrite = extras.getBoolean(EXTRA_OVERWRITE, false)
        val report = FeedImportPlan.Report()
        importFoldFeed(FeedStore.get(context), incoming(extras, EXTRA_FOLD_FEED, EXTRA_FOLD_FEED_JSON), overwrite, report)

        val prefs = FeedPrefs.get(context)
        val schema = prefs.importable.associate { it.key.name to (it.default ?: error("no default")) }
        val stored = runBlocking { prefs.storedByName() }
        val writes = FeedImportPlan.planSettings(
            incoming(extras, EXTRA_FEED_PREFS, EXTRA_FEED_PREFS_JSON),
            schema,
            stored,
            overwrite,
            report,
            PREFIX_FEED_PREFS,
        )
        runBlocking { prefs.writeImported(writes) }

        remember(context, callerPackage, overwrite, report)
        Log.i(
            TAG,
            "import_settings from $callerPackage: applied ${report.names(Outcome.APPLIED)}, kept ${report.names(Outcome.KEPT)}, " +
                "unknown ${report.names(Outcome.UNKNOWN)}, invalid ${report.names(Outcome.INVALID)}, counts ${report.counts}",
        )
        return report
    }

    private fun importFoldFeed(store: FeedStore, values: Map<String, Any?>, overwrite: Boolean, report: FeedImportPlan.Report) {
        val known: Set<String>? = (FeedImportPlan.coerce(values[FeedStore.IMPORT_KEY_KNOWN_DEFAULTS], emptySet<String>()) as? Set<*>)
            ?.filterIsInstance<String>()?.toSet()
        for ((key, raw) in values) {
            val name = PREFIX_FOLD_FEED + key
            when (key) {
                FeedStore.IMPORT_KEY_SOURCES -> {
                    val json = raw as? String
                    if (json == null) {
                        report.record(name, Outcome.INVALID)
                        continue
                    }
                    val stored = store.rawString(key)
                    if (FeedImportPlan.planValue(name, stored, UNSET, json, overwrite, report) != null &&
                        !store.importSources(json, known)
                    ) {
                        report.record(name, Outcome.INVALID)
                    }
                }
                // Travels with "sources" (which built-in sources Origami had already offered)
                FeedStore.IMPORT_KEY_KNOWN_DEFAULTS -> if (known == null) report.record(name, Outcome.INVALID)
                FeedStore.IMPORT_KEY_WEIGHTS -> {
                    val map = (raw as? String)?.let { parseWeights(it) }
                    if (map == null) {
                        report.record(name, Outcome.INVALID)
                        continue
                    }
                    // Feed learning v2: Origami's v1 weights go into the long-term layer
                    FeedImportPlan.planInterests(store.interests.value, map, overwrite, report, name, System.currentTimeMillis())
                        ?.let { store.importInterests(it) }
                }
                FeedStore.IMPORT_KEY_HIDDEN, FeedStore.IMPORT_KEY_LIKED -> {
                    val ids = (raw as? String)?.let { parseIds(it) }
                    if (ids == null) {
                        report.record(name, Outcome.INVALID)
                        continue
                    }
                    val hidden = key == FeedStore.IMPORT_KEY_HIDDEN
                    val current = if (hidden) store.hiddenList() else store.likedList()
                    FeedImportPlan.planUnion(name, current, ids, FeedStore.MAX_HIDDEN, report)?.let {
                        if (hidden) store.importHidden(it) else store.importLiked(it)
                    }
                }
                FeedStore.IMPORT_KEY_BACKGROUND_OPACITY -> {
                    val v = FeedImportPlan.coerce(raw, 0) as? Int
                    if (v == null || (v != -1 && v !in FeedStore.MIN_OPACITY..FeedStore.MAX_OPACITY)) {
                        report.record(name, Outcome.INVALID)
                        continue
                    }
                    FeedImportPlan.planValue(name, store.storedOpacity(), -1, v, overwrite, report)?.let { store.importOpacity(it) }
                }
                in FeedStore.STRIP_KEYS -> {
                    val on = raw as? Boolean
                    if (on == null) {
                        report.record(name, Outcome.INVALID)
                        continue
                    }
                    FeedImportPlan.planValue(name, store.storedStrip(key), true, on, overwrite, report)?.let { store.importStrip(key, it) }
                }
                else -> report.record(name, Outcome.UNKNOWN)
            }
        }
    }

    /** A store's values from its Bundle and JSON extras; the Bundle wins on a clash. */
    @Suppress("DEPRECATION") // Bundle.get: the values' types are the point
    private fun incoming(extras: Bundle, bundleKey: String, jsonKey: String): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        extras.getString(jsonKey)?.let { text ->
            runCatching {
                val json = JSONObject(text)
                json.keys().forEach { key -> map[key] = fromJson(json.opt(key)) }
            }.onFailure { Log.w(TAG, "$jsonKey is not a JSON object") }
        }
        val bundle = runCatching { extras.getBundle(bundleKey) }.getOrNull()
        bundle?.keySet()?.forEach { key -> map[key] = bundle.get(key) }
        return map
    }

    private fun fromJson(value: Any?): Any? = when (value) {
        is JSONArray -> (0 until value.length()).map { value.opt(it) }.takeIf { list -> list.all { it is String } }
        JSONObject.NULL -> null
        else -> value
    }

    private fun parseWeights(json: String): Map<String, Double>? = runCatching {
        val o = JSONObject(json)
        o.keys().asSequence().associateWith { o.getDouble(it) }
    }.getOrNull()

    private fun parseIds(json: String): List<String>? = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { a.getString(it) }
    }.getOrNull()

    fun reportBundle(report: FeedImportPlan.Report): Bundle = Bundle().apply {
        putInt(REPORT_VERSION, IMPORT_VERSION)
        putInt(REPORT_RESULT, RESULT_IMPORTED)
        putStringArrayList(REPORT_APPLIED, ArrayList(report.names(Outcome.APPLIED)))
        putStringArrayList(REPORT_UNCHANGED, ArrayList(report.names(Outcome.UNCHANGED)))
        putStringArrayList(REPORT_KEPT, ArrayList(report.names(Outcome.KEPT)))
        putStringArrayList(REPORT_UNKNOWN, ArrayList(report.names(Outcome.UNKNOWN)))
        putStringArrayList(REPORT_INVALID, ArrayList(report.names(Outcome.INVALID)))
        putBundle(REPORT_COUNTS, Bundle().apply { report.counts.forEach { (k, v) -> putInt(k, v) } })
    }

    fun refusedBundle(): Bundle = Bundle().apply {
        putInt(REPORT_VERSION, IMPORT_VERSION)
        putInt(REPORT_RESULT, RESULT_REFUSED)
    }

    /** The last import (time, caller, names per outcome, counts; no values), for the debug report. */
    private fun remember(context: Context, caller: String, overwrite: Boolean, report: FeedImportPlan.Report) {
        val json = JSONObject().put("at", System.currentTimeMillis()).put("caller", caller).put("overwrite", overwrite)
        Outcome.entries.forEach { json.put(it.name.lowercase(), JSONArray(report.names(it))) }
        json.put("counts", JSONObject(report.counts.mapValues { it.value }))
        context.getSharedPreferences(LOG_FILE, Context.MODE_PRIVATE).edit().putString(LOG_LAST, json.toString()).apply()
    }

    fun lastImport(context: Context): String? =
        context.getSharedPreferences(LOG_FILE, Context.MODE_PRIVATE).getString(LOG_LAST, null)

    /** "sources" never stored: any import fills it. */
    private const val UNSET = "\u0000unset"
}
