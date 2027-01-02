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

/**
 * What the debug report ([FeedDebugReport]) may say about the settings: every stored preference by
 * file and key, with secrets and anything that could place the user taken out. Pure Kotlin, unit
 * tested on the JVM (DebugRedactionTest).
 *
 * - A key that names a secret (token, password, key, auth, cookie, session, credential) never shows
 *   its value.
 * - A key that names a place (lat, lon, location, address, postcode, place, city, geo) never shows
 *   its value either; neither do coordinates, `latitude=` / `longitude=` query parameters or email
 *   addresses inside any value, or inside the log ([text]).
 * - Long values (the sources list, learning, saved stories, caches) show only their length: they
 *   describe what someone reads, and the report doesn't need them.
 * - What "From your reading" and related topics keep ([READING_KEYS]) shows only its length,
 *   however short: it is what someone reads, day by day.
 */
object DebugRedaction {
    const val SECRET = "[redacted]"
    const val LOCATION = "[location redacted]"
    const val EMAIL_MASK = "[email redacted]"

    /**
     * FeedStore's reading days and additions ([ReadingAdds]), related topics
     * ([dev.dawnofwar911.enhancedfeed.learning.RelatedGraph]), follow kinds ([FollowKinds], they
     * name your topics) and the teams read in your sport topics ([SportTeams]): never shown.
     */
    val READING_KEYS = setOf("reading_days", "reading_adds", "related_graph", "related_hunt", "follow_kinds", "follow_kind_overrides", "sport_teams")

    /** Values longer than this show as their length only. */
    const val MAX_VALUE_CHARS = 160

    private val SECRET_KEY = Regex(
        "(?i)(secret|token|passw|api[_-]?key|apikey|auth|cookie|credential|session|bearer|private[_-]?key|signature|pin\\b)",
    )
    private val LOCATION_KEY = Regex(
        "(?i)(^|[_.\\-])(lat|lng|lon|latitude|longitude|location|locations|address|postcode|postal|zip|geo|place|places|city|coords?)($|[_.\\-])",
    )
    private val CAMEL_LOCATION_KEY = Regex("(Latitude|Longitude|Location|Address|Postcode|Coords?)($|[A-Z_])")
    private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val COORDINATES = Regex("-?\\d{1,3}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}")
    private val QUERY_COORDINATE = Regex("(?i)\\b(lat|latitude|lon|lng|longitude)=-?[0-9.]+")

    fun isSecretKey(key: String): Boolean = SECRET_KEY.containsMatchIn(key)

    fun isLocationKey(key: String): Boolean = LOCATION_KEY.containsMatchIn(key) || CAMEL_LOCATION_KEY.containsMatchIn(key)

    /** Free text (a value, a log line) with emails and coordinates taken out. */
    fun text(s: String): String = s
        .replace(EMAIL, EMAIL_MASK)
        .replace(QUERY_COORDINATE) { "${it.groupValues[1]}=$LOCATION" }
        .replace(COORDINATES, LOCATION)

    /** One preference's value as the report shows it. */
    fun value(key: String, value: Any?): String {
        if (value == null) return "null"
        if (isSecretKey(key)) return SECRET
        if (isLocationKey(key)) return LOCATION
        if (key in READING_KEYS) return "(${value.toString().length} chars, not included)"
        val shown = when (value) {
            is Set<*> -> return "(set of ${value.size})"
            is String -> value
            else -> value.toString()
        }
        if (shown.length > MAX_VALUE_CHARS) return "(${shown.length} chars, not included)"
        return text(shown)
    }

    /** Every file's preferences, one "file: key = value" block per file, sorted, redacted. */
    fun dump(files: Map<String, Map<String, Any?>>): String = buildString {
        if (files.isEmpty()) {
            appendLine("(no stored settings)")
            return@buildString
        }
        for ((file, prefs) in files.toSortedMap()) {
            appendLine("[$file]")
            if (prefs.isEmpty()) appendLine("  (empty)")
            for ((key, v) in prefs.toSortedMap()) appendLine("  $key = ${value(key, v)}")
        }
    }
}
