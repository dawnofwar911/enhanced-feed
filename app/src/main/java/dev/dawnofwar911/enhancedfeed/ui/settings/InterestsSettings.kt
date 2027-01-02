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

package dev.dawnofwar911.enhancedfeed.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.FollowsAndMutes
import dev.dawnofwar911.enhancedfeed.feed.MuteWords
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import kotlin.math.abs

/**
 * Feed learning v2: "Your interests" (docs/LEARNING.md). What the feed worked out by itself, on this
 * phone only, strongest first, each with a strength bar: Follow promotes one into Your feed (a
 * topic becomes one of your topics; a person, team, place or outlet is followed there), and the
 * menu has Less, Mute and Reset. Follows and mutes live in Your feed, so they aren't listed here
 * ([FollowsAndMutes]). "Fresh start" and "Reset all learning" are on [InterestsLearningSettings].
 */
@Composable
fun InterestsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val model by store.interests.collectAsState()
    val sources by store.sources.collectAsState()
    val now = remember(model) { System.currentTimeMillis() }
    val rows = remember(model, sources, now) { FollowsAndMutes.learned(model, sources, now) }
    fun group(kind: InterestKeys.Kind) = rows.filter { it.kind == kind }.take(MAX_ROWS)
    val groups = listOf(
        R.string.feed_interests_entities to group(InterestKeys.Kind.ENTITY),
        R.string.feed_interests_topics to group(InterestKeys.Kind.TOPIC),
        R.string.feed_interests_outlets to group(InterestKeys.Kind.PUBLISHER),
    ).filter { it.second.isNotEmpty() }

    PreferenceScaffold(
        label = stringResource(R.string.feed_your_interests),
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        PreferenceLazyColumn(padding) {
            item {
                WarningPreference(text = stringResource(R.string.feed_interests_intro_learned), info = true, modifier = CARD)
            }
            if (groups.isEmpty()) {
                item {
                    WarningPreference(text = stringResource(R.string.feed_interests_empty), info = true, modifier = CARD.padding(top = 8.dp))
                }
            }
            groups.forEach { (heading, list) ->
                preferenceGroupItems(
                    items = list,
                    isFirstChild = false,
                    heading = { stringResource(heading) },
                    key = { _, row -> "$heading-${row.kind}-${row.label}" },
                ) { _, row ->
                    InterestRow(
                        row = row,
                        canFollow = FollowsAndMutes.canFollow(row, sources),
                        onFollow = {
                            if (row.kind == InterestKeys.Kind.TOPIC) store.followTopic(row.label) else store.followKeys(row.keys, row.label, on = true)
                        },
                        onLess = { store.learn { m -> m.less(row.keys, row.label, System.currentTimeMillis()) } },
                        onMute = { store.muteKeys(row.keys, row.label) },
                        onReset = { store.learn { m -> row.keys.fold(m) { acc, k -> acc.reset(k) } } },
                    )
                }
            }
        }
    }
}

/**
 * Settings > Interests & learning: what the feed worked out by itself. A link to Your follows and
 * mutes (they are choices, so they live in Your feed), Your interests, Add from your reading (moved
 * here from Topics: it's learning behaviour), how "Why this story?" explains a story, and starting
 * over (Fresh start keeps the last 7 days; Reset forgets everything learned, but keeps your
 * follows and mutes).
 */
@Composable
fun InterestsLearningSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val model by store.interests.collectAsState()
    val sources by store.sources.collectAsState()
    val words by store.mutedWords.collectAsState()
    val autoAdd by store.autoAdd.collectAsState()
    val rows = remember(model, sources) { FollowsAndMutes.learned(model, sources, System.currentTimeMillis()) }
    val strongest = remember(rows) { FollowsAndMutes.strongest(rows) }
    val followed = remember(model, sources) { FollowsAndMutes.followedCount(model, sources) }
    val muted = remember(model, words) { FollowsAndMutes.mutedCount(model, MuteWords.active(words, System.currentTimeMillis()).size) }
    var confirmFresh by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    PreferenceLayout(label = stringResource(R.string.settings_interests_learning), onBack = navigator.back) {
        PreferenceGroup {
            PagePreference(
                label = stringResource(R.string.settings_follows_and_mutes),
                summary = stringResource(R.string.settings_follows_and_mutes_summary, followed, muted),
                icon = Icons.Rounded.SwapHoriz,
                onClick = { navigator.open(SettingsRoute.YOUR_FEED) },
                modifier = Modifier.searchTarget(SettingsOption.FOLLOWS_AND_MUTES),
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_learned_heading)) {
            ClickablePreference(
                label = stringResource(R.string.feed_your_interests),
                subtitle = if (rows.isEmpty()) {
                    stringResource(R.string.settings_interests_summary_empty)
                } else {
                    pluralStringResource(R.plurals.settings_learned_count, rows.size, rows.size) +
                        if (strongest.isEmpty()) "" else " · " + stringResource(R.string.settings_learned_strongest, strongest.joinToString(", "))
                },
                icon = Icons.Rounded.Favorite,
                onClick = { navigator.open(SettingsRoute.YOUR_INTERESTS) },
                modifier = Modifier.searchTarget(SettingsOption.YOUR_INTERESTS),
            )
            SwitchPreference(
                checked = autoAdd,
                onCheckedChange = { store.setAutoAdd(it) },
                label = stringResource(R.string.reading_auto_add),
                description = stringResource(R.string.reading_auto_add_description),
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier.searchTarget(SettingsOption.READING_AUTO_ADD),
            )
            PreferenceTemplate(
                modifier = Modifier.searchTarget(SettingsOption.WHY_THIS_STORY),
                title = { Text(stringResource(R.string.feed_why_this_story)) },
                description = { Text(stringResource(R.string.settings_why_this_story_description)) },
                startWidget = { PreferenceIcon(Icons.AutoMirrored.Rounded.HelpOutline) },
            )
        }
        PreferenceGroup(heading = stringResource(R.string.feed_interests_start_over)) {
            ClickablePreference(
                label = stringResource(R.string.feed_fresh_start),
                subtitle = stringResource(R.string.feed_fresh_start_description),
                icon = Icons.Rounded.Refresh,
                onClick = { confirmFresh = true },
                modifier = Modifier.searchTarget(SettingsOption.FRESH_START),
            )
            ClickablePreference(
                label = stringResource(R.string.feed_reset_all_learning),
                subtitle = stringResource(R.string.settings_reset_keeps_description),
                icon = Icons.Rounded.RestartAlt,
                onClick = { confirmReset = true },
                modifier = Modifier.searchTarget(SettingsOption.RESET_LEARNING),
            )
        }
    }

    if (confirmFresh) {
        AlertDialog(
            onDismissRequest = { confirmFresh = false },
            text = { Text(stringResource(R.string.feed_fresh_start_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    store.learn { it.freshStart(System.currentTimeMillis()) }
                    confirmFresh = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmFresh = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            text = { Text(stringResource(R.string.feed_reset_learning_keeps_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    store.resetLearning()
                    confirmReset = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

private const val MAX_ROWS = 40

/** A note on its own: inset like a group, with a group's corners. */
private val CARD = Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))

@Composable
private fun InterestRow(
    row: InterestModel.Row,
    canFollow: Boolean,
    onFollow: () -> Unit,
    onLess: () -> Unit,
    onMute: () -> Unit,
    onReset: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val state = when {
        row.score < 0 -> stringResource(R.string.feed_interest_less)
        row.recent -> stringResource(R.string.feed_interest_growing)
        else -> stringResource(R.string.feed_interest_long_term)
    }
    PreferenceTemplate(
        title = { Text(row.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = {
            Column(Modifier.fillMaxWidth()) {
                Text(state, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(
                    progress = { abs(row.strength).toFloat().coerceIn(0.03f, 1f) },
                    color = if (row.score < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
        },
        endWidget = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canFollow) TextButton(onClick = onFollow) { Text(stringResource(R.string.feed_interest_follow)) }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.fold_feed_more_options))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.feed_interest_less_action)) },
                            leadingIcon = { Icon(Icons.Rounded.ThumbDown, null) },
                            onClick = {
                                menu = false
                                onLess()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.feed_interest_mute)) },
                            leadingIcon = { Icon(Icons.Rounded.Block, null) },
                            onClick = {
                                menu = false
                                onMute()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.feed_interest_reset)) },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                            onClick = {
                                menu = false
                                onReset()
                            },
                        )
                    }
                }
            }
        },
        onClick = { menu = true },
    )
}
