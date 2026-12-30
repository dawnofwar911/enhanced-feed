/*
 * Copyright (c) 2024, Lawnchair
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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedDefaults
import dev.dawnofwar911.enhancedfeed.feed.FeedParser
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedSource
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.TopicChips
import dev.dawnofwar911.enhancedfeed.ui.rememberFeedHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Settings > Your feed ("What you follow"; Customise in the feed opens it). Topics (Google News
 * searches) as chips: the ones you follow, then suggestions (presets and topics you switched off),
 * then a field to add any topic. Below, the publications (RSS/Atom feeds) with an on/off switch,
 * removing your own, and adding any feed by URL (fetched and parsed first, so only a real feed is
 * added). Topics used to be listed again among the sources; now each lives in one place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YourFeedSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val scope = rememberCoroutineScope()
    val chips = remember(sources) { TopicChips.split(sources, FeedDefaults.PRESET_TOPICS) }
    val feeds = sources.filter { it.kind == FeedSource.Kind.RSS }

    var topic by rememberSaveable { mutableStateOf("") }
    var feedUrl by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var feedMessage by remember { mutableStateOf<String?>(null) }

    fun follow(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        val existing = TopicChips.find(store.sources.value, q)
        if (existing != null) store.setEnabled(existing.id, true) else store.addSource(FeedSource.googleNews(q))
        topic = ""
    }

    fun unfollow(source: FeedSource) {
        when (TopicChips.unfollow(source, FeedDefaults.PRESET_TOPICS)) {
            TopicChips.Unfollow.SWITCH_OFF -> store.setEnabled(source.id, false)
            TopicChips.Unfollow.REMOVE -> store.removeSource(source.id)
        }
    }

    fun addFeed() {
        var url = feedUrl.trim()
        if (url.isEmpty() || checking) return
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
        checking = true
        feedMessage = null
        scope.launch {
            feedMessage = try {
                val parsed = FeedRepository.validate(context, url)
                val title = parsed.title?.takeIf { it.isNotBlank() } ?: FeedParser.host(url) ?: url
                val added = store.addSource(FeedSource.rss(url = url, title = title, topic = title, siteUrl = parsed.siteUrl ?: url))
                if (added) {
                    feedUrl = ""
                    context.getString(R.string.fold_feed_added, title)
                } else {
                    context.getString(R.string.fold_feed_already_added)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.getString(R.string.fold_feed_not_a_feed)
            }
            checking = false
        }
    }

    val saved by store.saved.collectAsState()
    val haptics = rememberFeedHaptics()

    PreferenceLayout(label = stringResource(R.string.settings_your_feed), onBack = navigator.back) {
        PreferenceGroup {
            ClickablePreference(
                label = stringResource(R.string.feed_saved_title),
                subtitle = if (saved.isEmpty()) {
                    stringResource(R.string.feed_saved_empty)
                } else {
                    pluralStringResource(R.plurals.feed_saved_count, saved.size, saved.size)
                },
                icon = Icons.Rounded.Bookmarks,
                onClick = { navigator.open(SettingsRoute.SAVED) },
            )
        }
        PreferenceGroup(
            heading = stringResource(R.string.fold_feed_topics_heading),
            description = stringResource(R.string.fold_feed_topics_description),
        ) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    InlineHeading(stringResource(R.string.settings_topics_following))
                    if (chips.following.isEmpty()) {
                        Text(
                            stringResource(R.string.settings_topics_following_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    FlowRow(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        chips.following.forEach { source ->
                            val name = source.query ?: source.title
                            InputChip(
                                selected = true,
                                onClick = {
                                    haptics.tap()
                                    unfollow(source)
                                },
                                label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingIcon = {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.settings_topic_unfollow, name),
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (chips.suggested.isNotEmpty()) {
                        InlineHeading(stringResource(R.string.settings_topics_suggested), Modifier.padding(top = 12.dp))
                        FlowRow(
                            modifier = Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            chips.suggested.forEach { name ->
                                SuggestionChip(
                                    onClick = {
                                        haptics.tap()
                                        follow(name)
                                    },
                                    label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    icon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it.take(80) },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        singleLine = true,
                        label = { Text(stringResource(R.string.fold_feed_add_topic)) },
                        placeholder = { Text(stringResource(R.string.fold_feed_add_topic_hint)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { follow(topic) }, enabled = topic.isNotBlank()) {
                                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.fold_feed_add))
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { follow(topic) }),
                    )
                }
            }
        }

        PreferenceGroup(
            heading = stringResource(R.string.settings_publications),
            description = stringResource(R.string.settings_publications_note),
        ) {
            feeds.forEach { source ->
                SourceRow(source = source, onToggle = { store.setEnabled(source.id, it) }, onRemove = { store.removeSource(source.id) })
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    OutlinedTextField(
                        value = feedUrl,
                        onValueChange = {
                            feedUrl = it.take(500)
                            feedMessage = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.fold_feed_add_feed)) },
                        placeholder = { Text(stringResource(R.string.fold_feed_add_feed_hint)) },
                        trailingIcon = {
                            if (checking) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            } else {
                                IconButton(onClick = { addFeed() }, enabled = feedUrl.isNotBlank()) {
                                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.fold_feed_add))
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addFeed() }),
                    )
                    val message = if (checking) stringResource(R.string.fold_feed_checking) else feedMessage
                    if (message != null) {
                        Text(
                            message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(source: FeedSource, onToggle: (Boolean) -> Unit, onRemove: () -> Unit) {
    val favicon = remember(source.siteUrl, source.url) { FeedParser.faviconUrl(source.siteUrl ?: source.url) }
    PreferenceTemplate(
        title = { Text(source.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = { Text(FeedParser.host(source.url) ?: source.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        startWidget = {
            if (favicon != null) {
                AsyncImage(model = favicon, contentDescription = null, modifier = Modifier.size(24.dp).clip(CircleShape))
            }
        },
        endWidget = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!source.builtIn) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.fold_feed_remove))
                    }
                }
                PreferenceSwitch(checked = source.enabled, onCheckedChange = onToggle)
            }
        },
        onClick = { onToggle(!source.enabled) },
    )
}
