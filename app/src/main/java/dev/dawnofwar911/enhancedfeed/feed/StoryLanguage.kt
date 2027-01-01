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

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * A story's "Translate": when the story menu offers it, and what it hands over. There is no
 * translation in the app itself; the story goes to the phone's translation app, or Google
 * Translate's web page for the article. Pure Kotlin, unit tested in StoryLanguageTest.
 *
 * A story's language is its feed's declared one, read when the feed is fetched ([feedLanguage]):
 * a Google News feed's `hl` (or `ceid`), else an RSS `<language>` / Atom `xml:lang`. Nothing reads
 * the headline itself, so a story whose feed declares nothing never offers Translate.
 */
object StoryLanguage {
    /** The base language of a BCP-47 tag ("pt-BR" -> "pt"), or null for none / undetermined. */
    fun base(tag: String?): String? {
        val t = tag?.trim()?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_')
        return t?.takeIf { it.length in 2..3 && it.all { c -> c in 'a'..'z' } && it != "und" && it != "mul" }
    }

    /** "Translate" is offered when the story's language is known and isn't the app's language. */
    fun offer(storyLanguage: String?, appLanguage: String?): Boolean {
        val story = base(storyLanguage) ?: return false
        val app = base(appLanguage) ?: return false
        return story != app
    }

    /**
     * The language a feed's stories are in: a Google News feed's `hl` ("en-GB") or else its
     * `ceid` ("DE:de"), which say the edition it was asked for; any other feed's own declaration
     * ([declared]: RSS `<language>`, Atom `xml:lang`). Null when neither says.
     */
    fun feedLanguage(feedUrl: String?, declared: String?): String? {
        if (feedUrl != null && isGoogleNews(feedUrl)) {
            val query = feedUrl.substringAfter('?', "").substringBefore('#')
            val params = query.split('&').mapNotNull {
                val k = it.substringBefore('=')
                val v = it.substringAfter('=', "")
                if (k.isEmpty() || v.isEmpty()) null else k to runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
            }.toMap()
            base(params["hl"])?.let { return it }
            base(params["ceid"]?.substringAfter(':', ""))?.let { return it }
        }
        return base(declared)
    }

    private fun isGoogleNews(url: String): Boolean {
        val host = url.substringAfter("://", "").substringBefore('/').substringBefore('?').lowercase(Locale.ROOT)
        return host == "news.google.com" || host.endsWith(".news.google.com")
    }

    /** What a translation app is given: the headline, then the summary when there is one. */
    fun handOffText(title: String, summary: String?): String =
        listOfNotNull(title.trim(), summary?.trim()?.takeIf { it.isNotEmpty() }).joinToString("\n\n")

    /** Google Translate's code for the app's language ("pt-BR" -> "pt"; Chinese keeps its script). */
    fun translateTarget(appLanguage: String?): String {
        val tag = appLanguage?.replace('_', '-').orEmpty()
        val lang = base(tag) ?: return "en"
        if (lang == "zh") {
            val t = tag.lowercase(Locale.ROOT)
            return if ("hant" in t || t.endsWith("-tw") || t.endsWith("-hk") || t.endsWith("-mo")) "zh-TW" else "zh-CN"
        }
        return lang
    }

    /** The article through Google Translate's web page, into the app's language. */
    fun webTranslateUrl(articleUrl: String, appLanguage: String?): String =
        "https://translate.google.com/translate?sl=auto&tl=${translateTarget(appLanguage)}&u=" +
            URLEncoder.encode(articleUrl, "UTF-8")
}
