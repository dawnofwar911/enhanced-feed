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

import java.util.Locale

/**
 * Enhanced Feed: a gentle penalty for sensational and clickbait headlines, as in Google's February
 * 2026 Discover update ("reducing sensational content and clickbait"): withheld information ("you
 * won't believe…", "this is why…"), exaggeration ("shocking", "mind-blowing"), listicles, heavy
 * ALL CAPS, and headlines that end in "?" or "!". Pure Kotlin, on the phone, unit tested
 * (ClickbaitTest).
 *
 * [score] adds up points: a strong phrase counts [STRONG], a weaker cue counts 1. The ranker
 * multiplies a story's score by [multiplier]: 1 with no points, then ×0.85, ×0.78 and at least
 * [MIN_MULTIPLIER] (×0.7). It only lowers a story a little, so a big story with a "?" still shows.
 * The phrases are English; the punctuation and capitals cues work in every language.
 */
object Clickbait {
    const val MIN_MULTIPLIER = 0.7
    private const val STRONG = 2

    /** Withheld information and exaggeration: each counts [STRONG]. */
    private val STRONG_PHRASES = listOf(
        "you won't believe", "you wont believe", "you will not believe", "you'll never guess", "you will never guess",
        "what happened next", "what happens next", "will blow your mind", "blow your mind", "will shock you",
        "will leave you", "this is why", "here's why", "here is why", "here's what", "here is what",
        "the reason why", "the real reason", "the truth about", "nobody is talking about", "no one is talking about",
        "one weird trick", "doctors hate", "you need to see", "you have to see", "you need to know", "need to know about",
        "breaks the internet", "broke the internet", "the internet is losing", "fans are losing", "is going viral",
        "goes viral", "went viral", "jaw-dropping", "jaw dropping", "mind-blowing", "mind blowing", "shocking",
        "can't stop talking", "cant stop talking", "left speechless", "gone wrong", "insane", "unbelievable",
        "will change everything", "changes everything", "everyone is talking about", "can't believe", "cant believe",
    )

    /** "This is …" / "These are …" with the subject held back, at the start of a headline. */
    private val WITHHELD_START = Regex(
        "^(this|these|that) (one |simple |little |new )?(is|are|was|were|could|will|might|may|trick|hack|man|woman|guy|player|star|team|photo|video)\\b",
    )

    /** A number listicle: "10 things…", "7 reasons…", "15 best…". */
    private val LISTICLE = Regex(
        "^\\d{1,3} (things|reasons|ways|times|secrets|facts|signs|tricks|hacks|photos|pictures|celebrities|moments|mistakes|best|worst|of the best|of the most|incredible|amazing|surprising|crazy)\\b",
    )

    private val WORD = Regex("[\\p{L}\\p{N}']+")

    /** Points for [title]: 0 for a plain headline. */
    fun score(title: String): Int {
        val t = title.trim()
        if (t.isEmpty()) return 0
        val lower = t.lowercase(Locale.ROOT).replace('\u2019', '\'')
        var points = 0
        points += STRONG * STRONG_PHRASES.count { lower.contains(it) }.coerceAtMost(2)
        if (WITHHELD_START.containsMatchIn(lower)) points += 1
        if (LISTICLE.containsMatchIn(lower)) points += 1
        if (lower.startsWith("here's ") || lower.startsWith("here is ") || lower.startsWith("here are ")) points += 1
        if (t.endsWith("?")) points += 1
        if (t.endsWith("!") || t.contains("!!") || t.contains("?!")) points += 1
        if (shouting(t)) points += 1
        return points
    }

    /** What the ranker multiplies a story's score by: 1, 0.85, 0.78, then [MIN_MULTIPLIER]. */
    fun multiplier(title: String): Double = when (score(title)) {
        0 -> 1.0
        1 -> 0.85
        2 -> 0.78
        else -> MIN_MULTIPLIER
    }

    /**
     * Heavy capitals: three or more ALL-CAPS words of four letters or more making up at least half
     * the headline (a few acronyms like NASA or FIFA don't count), or most of its letters in capitals.
     */
    private fun shouting(title: String): Boolean {
        val words = WORD.findAll(title).map { it.value }.filter { w -> w.any { it.isLetter() } }.toList()
        if (words.size < 3) return false
        val caps = words.filter { w -> w.length >= 4 && w.none { it.isLowerCase() } && w.any { it.isUpperCase() } }
        if (caps.size >= 3 && caps.size * 2 >= words.size) return true
        val letters = title.filter { it.isLetter() }
        return letters.length >= 20 && letters.count { it.isUpperCase() } * 10 >= letters.length * 6
    }
}
