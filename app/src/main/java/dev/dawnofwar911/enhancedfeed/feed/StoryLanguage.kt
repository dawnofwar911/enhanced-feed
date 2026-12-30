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
 * A story's "Translate" (on-device ML Kit, [StoryTranslator]): when it is offered, what text the
 * language is identified on, and what a card shows. Pure Kotlin, unit tested in StoryLanguageTest.
 */
object StoryLanguage {
    /** Language identification reads at most this much of the title and summary. */
    const val SAMPLE_CHARS = 400

    /** The base language of a BCP-47 tag ("pt-BR" -> "pt"), or null for none / undetermined. */
    fun base(tag: String?): String? {
        val t = tag?.trim()?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_')
        return t?.takeIf { it.isNotEmpty() && it != "und" }
    }

    /** "Translate" is offered when the story's language is known and isn't the app's language. */
    fun offer(storyLanguage: String?, appLanguage: String?): Boolean {
        val story = base(storyLanguage) ?: return false
        val app = base(appLanguage) ?: return false
        return story != app
    }

    /** What language identification reads: the title, then the summary, capped. */
    fun sample(title: String, summary: String?): String =
        listOfNotNull(title.trim(), summary?.trim()?.takeIf { it.isNotEmpty() }).joinToString(". ").take(SAMPLE_CHARS)

    /** A card's translation, shown in place of the title and summary until "Show original". */
    data class Translated(val title: String, val summary: String?, val from: String, val to: String)

    /** Where a card's translation stands. */
    sealed interface State {
        data class Working(val from: String) : State

        data class Done(val translated: Translated, val showingOriginal: Boolean = false) : State
    }

    /** The title and summary a card shows for [state] (the story's own when not translated). */
    fun shown(title: String, summary: String?, state: State?): Pair<String, String?> = when (state) {
        is State.Done -> if (state.showingOriginal) title to summary else state.translated.title to (state.translated.summary ?: summary)
        else -> title to summary
    }
}
