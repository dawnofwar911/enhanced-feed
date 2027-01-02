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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.ViewAgenda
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
import androidx.compose.runtime.DisposableEffect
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
import dev.dawnofwar911.enhancedfeed.feed.MuteWords
import dev.dawnofwar911.enhancedfeed.feed.NewBuiltIns
import dev.dawnofwar911.enhancedfeed.feed.ReadingAdds
import dev.dawnofwar911.enhancedfeed.feed.TopStories
import dev.dawnofwar911.enhancedfeed.feed.TopicChips
import dev.dawnofwar911.enhancedfeed.ui.rememberFeedHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Settings > Your feed ("What you follow"; Customise in the feed opens it, so back returns to the
 * feed): Topics, Publications and Saved stories, each on its own page with its current values here.
 */
@Composable
fun YourFeedSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val saved by store.saved.collectAsState()
    val muted by store.mutedWords.collectAsState()
    val matchReports by store.matchReportsFollowedOnly.collectAsState()
    val mutedNow = remember(muted) { MuteWords.active(muted, System.currentTimeMillis()).size }
    val chips = remember(sources) { TopicChips.split(sources, FeedDefaults.PRESET_TOPICS) }
    val feedsOn = sources.count { it.kind == FeedSource.Kind.RSS && it.enabled }
    val newIds by store.newBuiltIns.collectAsState()
    val newTopics = NewBuiltIns.count(sources, newIds, FeedSource.Kind.GOOGLE_NEWS)
    val newFeeds = NewBuiltIns.count(sources, newIds, FeedSource.Kind.RSS)
    val topicsNew = if (newTopics > 0) " · " + stringResource(R.string.settings_new_count, newTopics) else ""
    val feedsNew = if (newFeeds > 0) " · " + stringResource(R.string.settings_new_count, newFeeds) else ""

    PreferenceLayout(label = stringResource(R.string.settings_your_feed), onBack = navigator.back) {
        PreferenceGroup(heading = stringResource(R.string.settings_your_feed_following)) {
            PagePreference(
                label = stringResource(R.string.fold_feed_topics_heading),
                summary = stringResource(R.string.settings_topics_summary, chips.following.size, chips.suggested.size) + topicsNew,
                icon = Icons.Rounded.Sell,
                onClick = { navigator.open(SettingsRoute.TOPICS) },
            )
            PagePreference(
                label = stringResource(R.string.settings_publications),
                summary = stringResource(R.string.settings_publications_summary, feedsOn) + feedsNew,
                icon = Icons.Rounded.RssFeed,
                onClick = { navigator.open(SettingsRoute.PUBLICATIONS) },
            )
            PagePreference(
                label = stringResource(R.string.mute_heading),
                summary = if (mutedNow == 0) stringResource(R.string.mute_summary_none) else pluralStringResource(R.plurals.mute_summary, mutedNow, mutedNow),
                icon = Icons.Rounded.VisibilityOff,
                onClick = { navigator.open(SettingsRoute.MUTED_WORDS) },
            )
            SwitchPreference(
                checked = matchReports,
                onCheckedChange = { store.setMatchReportsFollowedOnly(it) },
                label = stringResource(R.string.settings_match_reports),
                description = stringResource(R.string.settings_match_reports_description),
                icon = Icons.Rounded.SportsSoccer,
                modifier = Modifier.searchTarget(SettingsOption.MATCH_REPORTS),
            )
        }
        EditionGroup(store)
        PreferenceGroup(
            heading = stringResource(R.string.settings_your_feed_saved),
            description = stringResource(R.string.settings_your_feed_note),
        ) {
            PagePreference(
                label = stringResource(R.string.feed_saved_title),
                summary = if (saved.isEmpty()) {
                    stringResource(R.string.feed_saved_empty)
                } else {
                    pluralStringResource(R.plurals.feed_saved_count, saved.size, saved.size) + " · " +
                        stringResource(R.string.settings_saved_newest_first)
                },
                icon = Icons.Rounded.Bookmarks,
                onClick = { navigator.open(SettingsRoute.SAVED) },
            )
        }
    }
}

/**
 * Your feed › Topics: Top stories and its card ([dev.dawnofwar911.enhancedfeed.feed.TopStories]),
 * the topics you follow as chips (tap to stop), suggestions (presets and topics you switched off;
 * tap to follow) and a field to add any topic (a Google News search).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TopicsSettings(navigator: SettingsNavigator) {
    val topics = rememberTopicActions()
    MarkNewSeenOnLeave(FeedSource.Kind.GOOGLE_NEWS)
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val topStories by store.topStories.collectAsState()
    val topStoriesCard by store.topStoriesCard.collectAsState()
    val topStoriesFeed by store.topStoriesFeed.collectAsState()
    val autoAdd by store.autoAdd.collectAsState()
    PreferenceLayout(label = stringResource(R.string.fold_feed_topics_heading), onBack = navigator.back) {
        PreferenceGroup {
            SwitchPreference(
                checked = topStories,
                onCheckedChange = { store.setTopStories(it) },
                label = stringResource(R.string.settings_top_stories),
                description = stringResource(R.string.settings_top_stories_description),
                icon = Icons.Rounded.Newspaper,
                modifier = Modifier.searchTarget(SettingsOption.TOP_STORIES),
            )
            // Automatic (the default) follows the learning; Always show and Off are your own choice.
            val plan = remember(topStoriesCard) {
                TopStories.cardPlan(TopStories.CardChoice.AUTO, store.maturity().progress)
            }
            ListPreference(
                entries = listOf(
                    ListPreferenceEntry(
                        TopStories.CardChoice.AUTO,
                        stringResource(R.string.settings_top_stories_card_auto),
                        stringResource(R.string.settings_top_stories_card_auto_description),
                    ),
                    ListPreferenceEntry(TopStories.CardChoice.ON, stringResource(R.string.settings_top_stories_card_on)),
                    ListPreferenceEntry(TopStories.CardChoice.OFF, stringResource(R.string.settings_top_stories_card_off)),
                ),
                value = topStoriesCard,
                onValueChange = { store.setTopStoriesCardChoice(it) },
                label = stringResource(R.string.settings_top_stories_card),
                description = when (topStoriesCard) {
                    TopStories.CardChoice.AUTO ->
                        if (plan.show) {
                            stringResource(R.string.settings_top_stories_card_auto_showing, plan.headlines)
                        } else {
                            stringResource(R.string.settings_top_stories_card_auto_hidden)
                        }
                    TopStories.CardChoice.ON -> stringResource(R.string.settings_top_stories_card_on)
                    TopStories.CardChoice.OFF -> stringResource(R.string.settings_top_stories_card_off)
                },
                enabled = topStories,
                icon = Icons.Rounded.ViewAgenda,
                modifier = Modifier.searchTarget(SettingsOption.TOP_STORIES_CARD),
            )
            SwitchPreference(
                checked = topStories && topStoriesFeed,
                onCheckedChange = { store.setTopStoriesFeed(it) },
                label = stringResource(R.string.settings_top_stories_feed),
                description = stringResource(R.string.settings_top_stories_feed_description),
                enabled = topStories,
                icon = Icons.Rounded.DynamicFeed,
                modifier = Modifier.searchTarget(SettingsOption.TOP_STORIES_FEED),
            )
            SwitchPreference(
                checked = autoAdd,
                onCheckedChange = { store.setAutoAdd(it) },
                label = stringResource(R.string.reading_auto_add),
                description = stringResource(R.string.reading_auto_add_description),
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier.searchTarget(SettingsOption.READING_AUTO_ADD),
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_topics_following)) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.searchTarget(SettingsOption.TOPICS)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    FollowingChips(topics)
                    FromReadingNote(topics)
                }
            }
        }
        ReadingSuggestionsGroup(ReadingAdds.Kind.TOPIC, Modifier.searchTarget(SettingsOption.READING_SUGGESTIONS))
        if (topics.chips.suggested.isNotEmpty()) {
            PreferenceGroup(heading = stringResource(R.string.settings_topics_suggested)) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) { SuggestedChips(topics) }
                }
            }
        }
        PreferenceGroup(description = stringResource(R.string.settings_topics_note)) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.searchTarget(SettingsOption.ADD_TOPIC)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp, top = 4.dp)) { AddTopicField(topics) }
            }
        }
    }
}

/**
 * Your feed › Publications (RSS/Atom feeds): add any feed by link at the top (fetched and parsed
 * first, so only a real feed is added), then the ones you added (switch, remove) and the built-in
 * ones (switch).
 */
@Composable
fun PublicationsSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val feeds = sources.filter { it.kind == FeedSource.Kind.RSS }
    val added = feeds.filterNot { it.builtIn }
    // New stays marked while the page is open; leaving it clears the marks.
    val newIds = MarkNewSeenOnLeave(FeedSource.Kind.RSS)
    val builtIn = NewBuiltIns.order(feeds.filter { it.builtIn }, newIds)
    val newCount = builtIn.count { it.id in newIds }

    PreferenceLayout(label = stringResource(R.string.settings_publications), onBack = navigator.back) {
        PreferenceGroup {
            AddFeedField(Modifier.searchTarget(SettingsOption.ADD_PUBLICATION))
        }
        ReadingSuggestionsGroup(ReadingAdds.Kind.PUBLICATION)
        if (added.isNotEmpty()) {
            PreferenceGroup(heading = stringResource(R.string.settings_publications_added)) {
                added.forEachIndexed { index, source ->
                    SourceRow(
                        source = source,
                        onToggle = { store.setEnabled(source.id, it) },
                        onRemove = { store.removeSource(source.id) },
                        modifier = if (index == 0) Modifier.searchTarget(SettingsOption.PUBLICATIONS) else Modifier,
                    )
                }
            }
        }
        PreferenceGroup(
            heading = stringResource(R.string.settings_publications_built_in),
            description = if (newCount > 0) {
                pluralStringResource(R.plurals.settings_publications_new_note, newCount, newCount) + " " +
                    stringResource(R.string.settings_publications_note)
            } else {
                stringResource(R.string.settings_publications_note)
            },
        ) {
            builtIn.forEachIndexed { index, source ->
                SourceRow(
                    source = source,
                    isNew = source.id in newIds,
                    onToggle = { store.setEnabled(source.id, it) },
                    onRemove = { store.removeSource(source.id) },
                    modifier = if (index == 0 && added.isEmpty()) Modifier.searchTarget(SettingsOption.PUBLICATIONS) else Modifier,
                )
            }
        }
        OpmlGroup()
    }
}

/** The add-a-feed field: checks the link is a real RSS or Atom feed before adding it. */
@Composable
private fun AddFeedField(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var feedUrl by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var feedMessage by remember { mutableStateOf<String?>(null) }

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

    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            OutlinedTextField(
                value = feedUrl,
                onValueChange = {
                    feedUrl = it.take(500)
                    feedMessage = null
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.settings_publications_add)) },
                placeholder = { Text(stringResource(R.string.fold_feed_add_feed_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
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

/** The topic chips and what tapping one does; shared by Topics and the first-run setup's card. */
internal class TopicActions(
    val chips: TopicChips.Chips,
    /** New built-in topics (ids) an update added, marked New among the suggestions. */
    val newIds: Set<String>,
    val follow: (String) -> Unit,
    val unfollow: (FeedSource) -> Unit,
)

@Composable
internal fun rememberTopicActions(): TopicActions {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val chips = remember(sources) { TopicChips.split(sources, FeedDefaults.PRESET_TOPICS) }
    val newIds by store.newBuiltIns.collectAsState()
    return TopicActions(
        chips = chips,
        newIds = newIds,
        follow = { text ->
            val q = text.trim()
            if (q.isNotEmpty()) {
                val existing = TopicChips.find(store.sources.value, q)
                if (existing != null) store.setEnabled(existing.id, true) else store.addSource(FeedSource.googleNews(q, edition = store.edition.value))
            }
        },
        unfollow = { source ->
            when (TopicChips.unfollow(source, FeedDefaults.PRESET_TOPICS)) {
                TopicChips.Unfollow.SWITCH_OFF -> store.setEnabled(source.id, false)
                TopicChips.Unfollow.REMOVE -> store.removeSource(source.id)
            }
        },
    )
}

/** The topics you follow as chips; tapping one stops following it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FollowingChips(topics: TopicActions) {
    val haptics = rememberFeedHaptics()
    if (topics.chips.following.isEmpty()) {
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
        topics.chips.following.forEach { source ->
            val name = source.query ?: source.title
            val fromReading = stringResource(R.string.reading_added_from)
            InputChip(
                selected = true,
                onClick = {
                    haptics.tap()
                    topics.unfollow(source)
                },
                label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                // Added from your reading (ReadingAdds): a sparkle, named for screen readers.
                leadingIcon = if (source.fromReading != null) {
                    { Icon(Icons.Rounded.AutoAwesome, contentDescription = fromReading, modifier = Modifier.size(18.dp)) }
                } else {
                    null
                },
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
}

/** The key to the sparkle on topics added from your reading, shown while one is. */
@Composable
private fun FromReadingNote(topics: TopicActions) {
    if (topics.chips.following.none { it.fromReading != null }) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(R.string.reading_added_from),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** Suggested topics (presets and topics switched off); tapping one follows it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SuggestedChips(topics: TopicActions) {
    val haptics = rememberFeedHaptics()
    FlowRow(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        topics.chips.suggested.forEach { name ->
            SuggestionChip(
                onClick = {
                    haptics.tap()
                    topics.follow(name)
                },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (NewBuiltIns.isNewTopic(name, topics.newIds)) NewBadge(Modifier.padding(start = 6.dp))
                    }
                },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
        }
    }
}

/** The field that follows any topic you type. */
@Composable
internal fun AddTopicField(topics: TopicActions) {
    var topic by rememberSaveable { mutableStateOf("") }
    fun add() {
        topics.follow(topic)
        if (topic.isNotBlank()) topic = ""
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
            IconButton(onClick = { add() }, enabled = topic.isNotBlank()) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.fold_feed_add))
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { add() }),
    )
}

/**
 * Topics as one card: the ones you follow, suggestions and a field to add any topic. The first-run
 * setup shows it (Settings › Your feed › Topics shows the same parts as separate groups).
 */
@Composable
internal fun TopicChipsCard() {
    val topics = rememberTopicActions()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            InlineHeading(stringResource(R.string.settings_topics_following))
            FollowingChips(topics)
            if (topics.chips.suggested.isNotEmpty()) {
                InlineHeading(stringResource(R.string.settings_topics_suggested), Modifier.padding(top = 12.dp))
                SuggestedChips(topics)
            }
            AddTopicField(topics)
        }
    }
}

@Composable
internal fun SourceRow(
    source: FeedSource,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    isNew: Boolean = false,
) {
    val favicon = remember(source.siteUrl, source.url) { FeedParser.faviconUrl(source.siteUrl ?: source.url) }
    PreferenceTemplate(
        modifier = modifier,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(source.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (isNew) NewBadge(Modifier.padding(start = 8.dp))
            }
        },
        description = {
            val host = FeedParser.host(source.url) ?: source.url
            // Added from your reading (ReadingAdds): said before the address.
            val text = if (source.fromReading != null) stringResource(R.string.reading_added_from) + " · " + host else host
            Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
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

/** A small "New" label beside a built-in an update added (Topics and Publications). */
@Composable
internal fun NewBadge(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Text(
            stringResource(R.string.settings_new_badge),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * The new built-ins (ids) as this page opened, kept while it is open; leaving it clears New from
 * the ones of [kind] ([FeedStore.markBuiltInsSeen]), so the next visit shows them like any other.
 */
@Composable
internal fun MarkNewSeenOnLeave(kind: FeedSource.Kind): Set<String> {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val atOpen = remember { store.newBuiltIns.value }
    DisposableEffect(Unit) {
        onDispose { store.markBuiltInsSeen(NewBuiltIns.idsOf(store.sources.value, atOpen, kind)) }
    }
    return atOpen
}
