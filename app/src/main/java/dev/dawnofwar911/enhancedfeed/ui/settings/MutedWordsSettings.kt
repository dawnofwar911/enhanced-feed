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

package dev.dawnofwar911.enhancedfeed.ui.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.MuteWords
import dev.dawnofwar911.enhancedfeed.feed.MutedWord
import java.util.Date

/**
 * "Mute words…" on a story opens Muted words with the story's title here: its names are offered as
 * chips and the first fills the field. Set by the settings activity from its intent, read once.
 */
object MutedWordsPrefill {
    @Volatile var title: String? = null

    fun take(): String? = title.also { title = null }
}

/**
 * Settings › Your feed › Muted words: add a word or phrase (case-insensitive, whole words) for a day,
 * a week or for good; stories whose title or summary has one are hidden from the feed. The list
 * shows when each ends, with a remove button ([MuteWords]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MutedWordsSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val words by store.mutedWords.collectAsState()
    val story = remember { MutedWordsPrefill.take() }
    val suggestions = remember(story) { story?.let { MuteWords.suggestions(it) }.orEmpty() }
    var phrase by rememberSaveable { mutableStateOf(suggestions.firstOrNull().orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(MuteWords.Duration.FOREVER) }
    val now = remember(words) { System.currentTimeMillis() }

    fun add() {
        if (MuteWords.normalize(phrase).isEmpty()) return
        store.addMutedWord(phrase, duration)
        phrase = ""
    }

    PreferenceLayout(label = stringResource(R.string.mute_heading), onBack = navigator.back) {
        PreferenceGroup(
            heading = stringResource(R.string.mute_add_heading),
            description = stringResource(R.string.mute_note),
        ) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.searchTarget(SettingsOption.MUTED_WORDS)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    OutlinedTextField(
                        value = phrase,
                        onValueChange = { phrase = it.take(MuteWords.MAX_LENGTH) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.mute_field)) },
                        placeholder = { Text(stringResource(R.string.mute_field_hint)) },
                        trailingIcon = {
                            IconButton(onClick = { add() }, enabled = phrase.isNotBlank()) {
                                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.mute_add))
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add() }),
                    )
                    if (suggestions.isNotEmpty()) {
                        Text(
                            stringResource(R.string.mute_from_story),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            suggestions.forEach { s -> SuggestionChip(onClick = { phrase = s }, label = { Text(s) }) }
                        }
                    }
                }
            }
            SegmentedPreference(
                label = stringResource(R.string.mute_for),
                entries = listOf(
                    ListPreferenceEntry(MuteWords.Duration.DAY, stringResource(R.string.mute_for_day)),
                    ListPreferenceEntry(MuteWords.Duration.WEEK, stringResource(R.string.mute_for_week)),
                    ListPreferenceEntry(MuteWords.Duration.FOREVER, stringResource(R.string.mute_for_ever)),
                ),
                value = duration,
                onValueChange = { duration = it },
            )
        }

        PreferenceGroup(heading = stringResource(R.string.mute_list_heading)) {
            if (words.isEmpty()) {
                PreferenceTemplate(title = { Text(stringResource(R.string.mute_none)) })
            }
            words.forEach { w -> MutedWordRow(w, now, onRemove = { store.removeMutedWord(w.phrase) }) }
        }
    }
}

@Composable
private fun MutedWordRow(word: MutedWord, now: Long, onRemove: () -> Unit) {
    val context = LocalContext.current
    val until = word.until
    val status = when {
        until == null -> stringResource(R.string.mute_until_forever)
        until <= now -> stringResource(R.string.mute_ended)
        else -> {
            val day = DateFormat.getMediumDateFormat(context).format(Date(until))
            val time = DateFormat.getTimeFormat(context).format(Date(until))
            stringResource(R.string.mute_until, "$day $time")
        }
    }
    PreferenceTemplate(
        title = { Text(word.phrase) },
        description = { Text(status) },
        startWidget = { PreferenceIcon(Icons.Rounded.VisibilityOff) },
        endWidget = {
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.mute_remove, word.phrase))
            }
        },
    )
}
