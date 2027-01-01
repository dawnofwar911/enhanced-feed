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
 * Settings › Your feed › Edition: the country and language the feed is for. It sets the Google News
 * edition every topic is searched in (`hl`, `gl`, `ceid`) and which region-tagged built-in
 * publications ship ([FeedDefaults]). Stored by [key] ("edition"). A new install starts from the
 * phone's locale ([fromLocale]); an install from before editions is [LEGACY] (what it always had),
 * so an update never changes its publications. Pure Kotlin, unit tested in EditionsTest.
 */
enum class Edition(val key: String, val country: String, val language: String, val hl: String, val ceid: String) {
    UK("gb", "GB", "en", "en-GB", "GB:en"),
    IE("ie", "IE", "en", "en-IE", "IE:en"),
    US("us", "US", "en", "en-US", "US:en"),
    CA("ca", "CA", "en", "en-CA", "CA:en"),
    AU("au", "AU", "en", "en-AU", "AU:en"),
    IN("in", "IN", "en", "en-IN", "IN:en"),
    DE("de", "DE", "de", "de", "DE:de"),
    FR("fr", "FR", "fr", "fr", "FR:fr"),
    ES("es", "ES", "es", "es", "ES:es"),
    IT("it", "IT", "it", "it", "IT:it"),
    BR("br", "BR", "pt", "pt-BR", "BR:pt-419"),
    NL("nl", "NL", "nl", "nl", "NL:nl"),
    PL("pl", "PL", "pl", "pl", "PL:pl"),
    ;

    /** The Google News RSS query parameters for this edition. */
    val googleNewsParams: String get() = "hl=$hl&gl=$country&ceid=$ceid"

    /**
     * The Accept-Language header for picture and article lookups: the edition first, English after
     * ("en-GB,en;q=0.8" for the UK, "de,en;q=0.5" for Germany, "pt-BR,pt;q=0.8,en;q=0.5" for Brazil).
     */
    val acceptLanguage: String get() {
        val first = if (hl.equals(language, ignoreCase = true)) language else "$hl,$language;q=0.8"
        return if (language == "en") first else "$first,en;q=0.5"
    }

    companion object {
        /** Installs from before editions: Google News UK in English and the BBC built-ins. */
        val LEGACY = UK

        fun fromKey(key: String?): Edition? = entries.firstOrNull { it.key == key }

        /**
         * The edition for a phone locale: its country when there's an edition for it (Austria and
         * Switzerland in German read the German one, and so on, through the language), else the
         * first edition in its language, else [UK] (English).
         */
        fun fromLocale(language: String?, country: String?): Edition {
            val lang = language?.lowercase()?.substringBefore('-').orEmpty()
            val ctry = country?.uppercase().orEmpty()
            entries.firstOrNull { it.country == ctry && it.language == lang }?.let { return it }
            entries.firstOrNull { it.language == lang }?.let { return it }
            entries.firstOrNull { it.country == ctry }?.let { return it }
            return UK
        }

        /**
         * The sources after switching from [from] to [to]: Google News topics (built-in or yours)
         * move to the new edition, built-ins tagged only for other regions go, and the new edition's
         * built-ins arrive as shipped ([defaults]: [FeedDefaults.sources], or the old defaults for an
         * install from before Jan 2027, [FeedDefaults.legacySources]). Your own publications are
         * left exactly as they are.
         */
        fun switch(sources: List<FeedSource>, to: Edition, defaults: (Edition) -> List<FeedSource> = FeedDefaults::sources): List<FeedSource> {
            val kept = sources.filter { !it.builtIn || FeedDefaults.availableIn(it.id, to) }
                .map { if (it.kind == FeedSource.Kind.GOOGLE_NEWS && it.query != null) it.copy(url = FeedSource.googleNewsUrl(it.query, to)) else it }
            val added = defaults(to).filter { d -> kept.none { it.id == d.id } }
            return kept + added
        }
    }
}
