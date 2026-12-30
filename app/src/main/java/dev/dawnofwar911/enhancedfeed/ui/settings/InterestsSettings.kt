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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import kotlin.math.abs

/**
 * Feed learning v2: "Your interests" (docs/LEARNING.md). Everything the feed has learned, on this
 * phone only, strongest first, each with a strength bar and follow, mute and reset; muted
 * publishers, topics and entities are in its Muted group. "Fresh start" and "Reset all learning"
 * are on [InterestsLearningSettings], the page above it.
 */
@Composable
fun InterestsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val model by store.interests.collectAsState()
    val now = remember(model) { System.currentTimeMillis() }
    val rows = remember(model, now) { model.overview(now) }
    val shown = rows.filter { it.kind == InterestKeys.Kind.TOPIC || it.kind == InterestKeys.Kind.ENTITY || it.kind == InterestKeys.Kind.PUBLISHER }
    val following = shown.filter { it.pinned }
    val muted = rows.filter { it.muted }
    fun group(kind: InterestKeys.Kind) = shown.filter { it.kind == kind && !it.pinned && !it.muted }.take(MAX_ROWS)
    val groups = listOf(
        R.string.feed_interests_following to following,
        R.string.feed_interests_entities to group(InterestKeys.Kind.ENTITY),
        R.string.feed_interests_topics to group(InterestKeys.Kind.TOPIC),
        R.string.feed_interests_outlets to group(InterestKeys.Kind.PUBLISHER),
        R.string.feed_interests_muted to muted,
    ).filter { it.second.isNotEmpty() }

    PreferenceScaffold(
        label = stringResource(R.string.feed_your_interests),
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        PreferenceLazyColumn(padding) {
            item {
                WarningPreference(text = stringResource(R.string.feed_interests_intro), info = true, modifier = CARD)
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
                        onPin = { on -> store.learn { m -> row.keys.fold(m) { acc, k -> acc.pin(k, on, System.currentTimeMillis()) } } },
                        onMute = { on -> store.learn { m -> row.keys.fold(m) { acc, k -> acc.mute(k, on, System.currentTimeMillis()) } } },
                        onReset = { store.learn { m -> row.keys.fold(m) { acc, k -> acc.reset(k) } } },
                    )
                }
            }
        }
    }
}

/**
 * Settings > Interests & learning: what the feed has learned ("Your interests"), how "Why this
 * story?" explains a story, and starting over (Fresh start keeps the last 7 days; Reset forgets
 * everything, including hidden and liked stories). Before, Reset sat both here and in Your
 * interests, and muted publishers were listed twice; each is in one place now.
 */
@Composable
fun InterestsLearningSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val model by store.interests.collectAsState()
    val rows = remember(model) { model.overview(System.currentTimeMillis()) }
    val learned = rows.count { !it.muted }
    val following = rows.count { it.pinned }
    val muted = rows.count { it.muted }
    var confirmFresh by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    PreferenceLayout(label = stringResource(R.string.settings_interests_learning), onBack = navigator.back) {
        PreferenceGroup(heading = stringResource(R.string.settings_learned_heading)) {
            ClickablePreference(
                label = stringResource(R.string.feed_your_interests),
                subtitle = if (rows.isEmpty()) {
                    stringResource(R.string.settings_interests_summary_empty)
                } else {
                    pluralStringResource(R.plurals.settings_learned_count, learned, learned) + " · " +
                        pluralStringResource(R.plurals.settings_following_count, following, following) + " · " +
                        pluralStringResource(R.plurals.settings_muted_count, muted, muted)
                },
                icon = Icons.Rounded.Favorite,
                onClick = { navigator.open(SettingsRoute.YOUR_INTERESTS) },
                modifier = Modifier.searchTarget(SettingsOption.YOUR_INTERESTS),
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
                subtitle = stringResource(R.string.settings_reset_all_description),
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
            text = { Text(stringResource(R.string.fold_feed_reset_learning_confirm)) },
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
    onPin: (Boolean) -> Unit,
    onMute: (Boolean) -> Unit,
    onReset: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val state = when {
        row.muted -> stringResource(R.string.feed_interest_muted)
        row.pinned -> stringResource(R.string.feed_interest_following)
        row.score < 0 -> stringResource(R.string.feed_interest_less)
        row.recent -> stringResource(R.string.feed_interest_growing)
        else -> stringResource(R.string.feed_interest_long_term)
    }
    PreferenceTemplate(
        title = { Text(row.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = {
            Column(Modifier.fillMaxWidth()) {
                Text(state, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!row.muted) {
                    LinearProgressIndicator(
                        progress = { abs(row.strength).toFloat().coerceIn(0.03f, 1f) },
                        color = if (row.score < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
        },
        startWidget = if (row.pinned) {
            { Icon(Icons.Rounded.PushPin, contentDescription = null, modifier = Modifier.size(20.dp)) }
        } else {
            null
        },
        endWidget = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.fold_feed_more_options))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (row.pinned) R.string.feed_interest_unfollow else R.string.feed_interest_follow)) },
                        leadingIcon = { Icon(Icons.Rounded.PushPin, null) },
                        onClick = {
                            menu = false
                            onPin(!row.pinned)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(if (row.muted) R.string.fold_feed_unmute else R.string.feed_interest_mute)) },
                        leadingIcon = { Icon(Icons.Rounded.Block, null) },
                        onClick = {
                            menu = false
                            onMute(!row.muted)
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
        },
        onClick = { menu = true },
    )
}
