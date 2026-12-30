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

import org.json.JSONArray
import org.json.JSONObject

/**
 * Settings › Your feed › Muted words: words and phrases whose stories are hidden (title or summary),
 * each for a day, a week or for good (spoilers). Case-insensitive, whole words: "f1" hides "F1
 * qualifying" but not "PF1000". Kept in FeedStore's "fold_feed" file as `muted_words`. Pure Kotlin,
 * unit tested on the JVM (MuteWordsTest).
 */
data class MutedWord(
    val phrase: String,
    /** When the mute ends (System.currentTimeMillis()), or null for good. */
    val until: Long? = null,
    val addedAt: Long = 0L,
)

object MuteWords {
    const val MAX_WORDS = 200
    const val MAX_LENGTH = 80

    enum class Duration(val key: String, val ms: Long?) {
        DAY("day", 24 * 60 * 60_000L),
        WEEK("week", 7 * 24 * 60 * 60_000L),
        FOREVER("forever", null),
        ;

        fun until(now: Long): Long? = ms?.let { now + it }
    }

    /** Trimmed, inner spaces collapsed, at most [MAX_LENGTH] characters; empty when nothing is left. */
    fun normalize(phrase: String): String = phrase.trim().replace(Regex("""\s+"""), " ").take(MAX_LENGTH).trim()

    fun isActive(word: MutedWord, now: Long): Boolean = word.until == null || word.until > now

    /** The words still muted at [now]. */
    fun active(words: List<MutedWord>, now: Long): List<MutedWord> = words.filter { isActive(it, now) }

    /**
     * [phrase] muted until [until] (null: for good). The same phrase in any case replaces its earlier
     * entry; newest first; at most [MAX_WORDS].
     */
    fun add(words: List<MutedWord>, phrase: String, until: Long?, now: Long): List<MutedWord> {
        val p = normalize(phrase)
        if (p.isEmpty()) return words
        return (listOf(MutedWord(p, until, now)) + words.filterNot { it.phrase.equals(p, ignoreCase = true) }).take(MAX_WORDS)
    }

    fun remove(words: List<MutedWord>, phrase: String): List<MutedWord> = words.filterNot { it.phrase.equals(phrase, ignoreCase = true) }

    /**
     * A matcher for the words muted at [now]: true when any of them appears as a whole word or phrase
     * (letters and digits around it don't count as a match; inner spaces match any whitespace).
     */
    fun matcher(words: List<MutedWord>, now: Long): (String) -> Boolean {
        val phrases = active(words, now).map { it.phrase }.filter { it.isNotBlank() }
        if (phrases.isEmpty()) return { false }
        val alternatives = phrases.sortedByDescending { it.length }.joinToString("|") { p ->
            p.split(' ').joinToString("""\s+""") { Regex.escape(it) }
        }
        val regex = Regex("""(?<![\p{L}\p{N}])(?:$alternatives)(?![\p{L}\p{N}])""", setOf(RegexOption.IGNORE_CASE))
        return { text -> text.isNotEmpty() && regex.containsMatchIn(text) }
    }

    /** Whether a story is muted: its title or summary matches. */
    fun mutes(match: (String) -> Boolean, title: String, summary: String?): Boolean = match(title) || (summary != null && match(summary))

    /** The words to keep: drops those that ended more than a day ago (the list shows recently ended ones). */
    fun pruned(words: List<MutedWord>, now: Long): List<MutedWord> =
        words.filter { it.until == null || it.until > now - Duration.DAY.ms!! }

    private val CONNECTORS = setOf("of", "the", "and", "de", "da", "van", "von", "der", "la", "le", "&")
    private val STOP = setOf(
        "The", "A", "An", "And", "But", "Or", "In", "On", "At", "To", "For", "Of", "With", "By", "From", "As", "Is",
        "Are", "Was", "Be", "It", "Its", "This", "That", "These", "Those", "How", "Why", "What", "When", "Who", "Where",
        "Will", "Can", "Could", "Should", "Would", "After", "Before", "Over", "Into", "New", "Not", "No", "Yes", "Watch",
        "Live", "Review", "Here", "Says", "We", "You", "I", "He", "She", "They", "His", "Her", "Their", "Our", "My",
    )

    /**
     * What "Mute words…" on a story suggests: the names in its title (runs of capitalised words, small
     * joining words allowed inside: "House of the Dragon"), longest first, then other long words. The
     * first one pre-fills the field.
     */
    fun suggestions(title: String, max: Int = 6): List<String> {
        val raw = title.split(Regex("""[\s\u00A0]+""")).filter { it.isNotEmpty() }
        val punct = charArrayOf('"', '\'', '‘', '’', '“', '”', ',', '.', ':', ';', '!', '?', '(', ')', '[', ']', '|', '-', '–', '—')
        val breaks = charArrayOf(',', '.', ':', ';', '!', '?', ')', ']', '|', '–', '—')
        fun isCap(t: String) = t.first().isUpperCase() || (t.first().isDigit() && t.any { it.isLetter() })
        val names = ArrayList<String>()
        var run = ArrayList<String>()
        fun flush() {
            while (run.isNotEmpty() && run.last().lowercase() in CONNECTORS) run.removeAt(run.size - 1)
            if (run.isNotEmpty() && !(run.size == 1 && run[0] in STOP)) names += run.joinToString(" ")
            run = ArrayList()
        }
        val tokens = ArrayList<String>()
        for (r in raw) {
            val t = r.trim(*punct)
            val endsClause = r.trimEnd('"', '\'', '’', '”').lastOrNull()?.let { it in breaks } == true
            if (t.isEmpty()) {
                flush()
                continue
            }
            tokens += t
            when {
                isCap(t) && !(run.isEmpty() && t in STOP) -> run += t
                run.isNotEmpty() && (t.lowercase() in CONNECTORS || t.all { it.isDigit() }) -> run += t
                else -> flush()
            }
            if (endsClause) flush()
        }
        flush()
        val words = tokens.filter { it.length >= 6 && !isCap(it) && it.all { c -> c.isLetter() || c == '-' } }
        return (names.sortedByDescending { it.split(' ').size } + words)
            .map { normalize(it) }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }.take(max)
    }

    fun encode(words: List<MutedWord>): String = JSONArray().apply {
        words.forEach { w ->
            put(JSONObject().put("phrase", w.phrase).put("until", w.until ?: JSONObject.NULL).put("addedAt", w.addedAt))
        }
    }.toString()

    fun decode(text: String?): List<MutedWord> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(text)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val p = normalize(o.optString("phrase"))
                if (p.isEmpty()) return@mapNotNull null
                val until = if (o.isNull("until")) null else o.optLong("until").takeIf { it > 0 }
                MutedWord(p, until, o.optLong("addedAt"))
            }.distinctBy { it.phrase.lowercase() }
        }.getOrDefault(emptyList())
    }
}
