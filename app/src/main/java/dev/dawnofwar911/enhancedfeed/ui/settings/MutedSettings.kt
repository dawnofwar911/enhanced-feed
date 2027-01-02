/*
 * Copyright (C) 2027 dawnofwar911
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.FollowsAndMutes
import dev.dawnofwar911.enhancedfeed.feed.MuteWords
import java.util.Date

/**
 * Settings › Your feed › Muted: everything hidden from the feed, in one list you manage: muted
 * publications (their name and website, so Google News stories from them go too), topics, people,
 * teams and places, and muted words, each with Unmute. "Mute a word or phrase" opens Muted words
 * (a story's "Mute words…" still opens that page on its own). The same store backs Publications ›
 * Muted and the counts in Interests & learning ([FollowsAndMutes]).
 */
@Composable
fun MutedSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val model by store.interests.collectAsState()
    val words by store.mutedWords.collectAsState()
    val muted = remember(model) { FollowsAndMutes.muted(model) }
    val now = remember(words) { System.currentTimeMillis() }
    val activeWords = remember(words, now) { MuteWords.active(words, now) }

    PreferenceLayout(label = stringResource(R.string.settings_muted), onBack = navigator.back) {
        WarningPreference(
            text = stringResource(R.string.settings_muted_intro),
            info = true,
            modifier = Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)).searchTarget(SettingsOption.MUTED),
        )
        listOf(
            FollowsAndMutes.MuteKind.PUBLICATION to R.string.settings_publications,
            FollowsAndMutes.MuteKind.TOPIC to R.string.fold_feed_topics_heading,
            FollowsAndMutes.MuteKind.PERSON to R.string.settings_followed_people,
        ).forEach { (kind, heading) ->
            val list = muted.filter { it.kind == kind }
            if (list.isNotEmpty()) {
                PreferenceGroup(heading = stringResource(heading)) {
                    list.forEach { m -> MutedRow(m, onUnmute = { store.unmute(m.keys) }) }
                }
            }
        }
        PreferenceGroup(heading = stringResource(R.string.settings_muted_words_heading)) {
            activeWords.forEach { w ->
                val until = w.until
                val status = if (until == null) {
                    stringResource(R.string.mute_until_forever)
                } else {
                    val day = DateFormat.getMediumDateFormat(context).format(Date(until))
                    val time = DateFormat.getTimeFormat(context).format(Date(until))
                    stringResource(R.string.mute_until, "$day $time")
                }
                PreferenceTemplate(
                    title = { Text(w.phrase, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    description = { Text(status) },
                    startWidget = { PreferenceIcon(Icons.Rounded.VisibilityOff) },
                    endWidget = {
                        TextButton(onClick = { store.removeMutedWord(w.phrase) }) { Text(stringResource(R.string.fold_feed_unmute)) }
                    },
                )
            }
            PagePreference(
                label = stringResource(R.string.settings_mute_word_add),
                summary = stringResource(R.string.settings_mute_word_add_summary),
                icon = Icons.Rounded.Add,
                onClick = { navigator.open(SettingsRoute.MUTED_WORDS) },
            )
        }
    }
}

/**
 * One muted publication, topic or person with Unmute (Muted, and Publications › Muted). A mute
 * made from a story's menu says so; [everywhere] adds that a publication's Google News stories are
 * hidden too.
 */
@Composable
internal fun MutedRow(muted: FollowsAndMutes.Muted, onUnmute: () -> Unit, everywhere: Boolean = false) {
    val notes = listOfNotNull(
        stringResource(R.string.settings_muted_everywhere).takeIf { everywhere && muted.kind == FollowsAndMutes.MuteKind.PUBLICATION },
        stringResource(R.string.settings_muted_from_story).takeIf { muted.fromStory },
    )
    PreferenceTemplate(
        title = { Text(muted.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = notes.takeIf { it.isNotEmpty() }?.joinToString(" · ")?.let { { Text(it) } },
        startWidget = {
            PreferenceIcon(
                when (muted.kind) {
                    FollowsAndMutes.MuteKind.PUBLICATION -> Icons.Rounded.Newspaper
                    FollowsAndMutes.MuteKind.TOPIC -> Icons.Rounded.Sell
                    FollowsAndMutes.MuteKind.PERSON -> Icons.Rounded.Person
                },
            )
        },
        endWidget = {
            TextButton(onClick = onUnmute) { Text(stringResource(R.string.fold_feed_unmute)) }
        },
    )
}
