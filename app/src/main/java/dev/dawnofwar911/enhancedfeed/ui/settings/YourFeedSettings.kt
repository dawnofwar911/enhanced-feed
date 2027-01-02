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

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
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
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds
import dev.dawnofwar911.enhancedfeed.feed.FollowKindsRunner
import dev.dawnofwar911.enhancedfeed.feed.FollowsAndMutes
import dev.dawnofwar911.enhancedfeed.feed.MuteWords
import dev.dawnofwar911.enhancedfeed.feed.NewBuiltIns
import dev.dawnofwar911.enhancedfeed.feed.ReadingAdds
import dev.dawnofwar911.enhancedfeed.feed.TopStories
import dev.dawnofwar911.enhancedfeed.feed.TopicChips
import dev.dawnofwar911.enhancedfeed.ui.rememberFeedHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Settings > Your feed: everything you chose (Customise in the feed opens it, so back returns to the
 * feed). What you follow (Topics, people & teams; Publications; Top stories), what you hide (Muted;
 * Match reports), the edition and Saved stories. What the feed worked out by itself is in Interests
 * & learning, which links here ([FollowsAndMutes]).
 */
@Composable
fun YourFeedSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val saved by store.saved.collectAsState()
    val words by store.mutedWords.collectAsState()
    val model by store.interests.collectAsState()
    val matchReports by store.matchReportsFollowedOnly.collectAsState()
    val topStories by store.topStories.collectAsState()
    val topStoriesCard by store.topStoriesCard.collectAsState()
    val wordsNow = remember(words) { MuteWords.active(words, System.currentTimeMillis()).size }
    val muted = remember(model) { FollowsAndMutes.muted(model) }
    val kindCache by store.followKindCache.collectAsState()
    val kindOverrides by store.followKindOverrides.collectAsState()
    // People and teams among your topics are counted with People & teams (FollowKinds).
    val peopleTopics = remember(model, sources, kindCache, kindOverrides) {
        FollowsAndMutes.peopleTopics(FollowsAndMutes.topicKinds(model, sources, kindCache, kindOverrides))
    }
    val topicCount = remember(model, sources, peopleTopics) { FollowsAndMutes.topicCount(model, sources, peopleTopics) }
    val people = remember(model, sources, peopleTopics) { FollowsAndMutes.peopleCount(model, sources, peopleTopics) }
    val feedsOn = sources.count { it.kind == FeedSource.Kind.RSS && it.enabled }
    val mutedPublications = muted.count { it.kind == FollowsAndMutes.MuteKind.PUBLICATION }
    val newIds by store.newBuiltIns.collectAsState()
    val newTopics = NewBuiltIns.count(sources, newIds, FeedSource.Kind.GOOGLE_NEWS)
    val newFeeds = NewBuiltIns.count(sources, newIds, FeedSource.Kind.RSS)
    val topicsNew = if (newTopics > 0) " · " + stringResource(R.string.settings_new_count, newTopics) else ""
    val feedsNew = if (newFeeds > 0) " · " + stringResource(R.string.settings_new_count, newFeeds) else ""
    val mutedSummary = mutedSummary(muted, wordsNow)
    val cardLabel = when (topStoriesCard) {
        TopStories.CardChoice.AUTO -> stringResource(R.string.settings_top_stories_card_auto)
        TopStories.CardChoice.ON -> stringResource(R.string.settings_top_stories_card_on)
        TopStories.CardChoice.OFF -> stringResource(R.string.settings_top_stories_card_off)
    }

    PreferenceLayout(label = stringResource(R.string.settings_your_feed), onBack = navigator.back) {
        PreferenceGroup(heading = stringResource(R.string.settings_your_feed_following)) {
            PagePreference(
                label = stringResource(R.string.settings_topics_people_teams),
                summary = pluralStringResource(R.plurals.settings_count_topics, topicCount, topicCount) + " · " +
                    pluralStringResource(R.plurals.settings_count_people, people, people) + topicsNew,
                icon = Icons.Rounded.Sell,
                onClick = { navigator.open(SettingsRoute.TOPICS) },
            )
            PagePreference(
                label = stringResource(R.string.settings_publications),
                summary = stringResource(R.string.settings_publications_on_muted, feedsOn, mutedPublications) + feedsNew,
                icon = Icons.Rounded.RssFeed,
                onClick = { navigator.open(SettingsRoute.PUBLICATIONS) },
            )
            PagePreference(
                label = stringResource(R.string.settings_top_stories),
                summary = if (topStories) stringResource(R.string.settings_top_stories_summary_on, cardLabel) else stringResource(R.string.settings_off),
                icon = Icons.Rounded.Newspaper,
                onClick = { navigator.open(SettingsRoute.TOP_STORIES) },
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_your_feed_hide)) {
            PagePreference(
                label = stringResource(R.string.settings_muted),
                summary = mutedSummary,
                icon = Icons.Rounded.VisibilityOff,
                onClick = { navigator.open(SettingsRoute.MUTED) },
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
            description = stringResource(R.string.settings_your_feed_chose_note),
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

/** "1 publication · 1 topic · 1 team · 3 words", or "Nothing muted". */
@Composable
internal fun mutedSummary(muted: List<FollowsAndMutes.Muted>, words: Int): String {
    val publications = muted.count { it.kind == FollowsAndMutes.MuteKind.PUBLICATION }
    val topics = muted.count { it.kind == FollowsAndMutes.MuteKind.TOPIC }
    val people = muted.count { it.kind == FollowsAndMutes.MuteKind.PERSON }
    val parts = listOfNotNull(
        publications.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_count_publications, it, it) },
        topics.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_count_topics, it, it) },
        people.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_count_people, it, it) },
        words.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_count_words, it, it) },
    )
    return if (parts.isEmpty()) stringResource(R.string.settings_muted_none) else parts.joinToString(" · ")
}

/**
 * Your feed › Topics, people & teams: the topics you follow as chips (tap to stop; a topic followed
 * from a card is one too, since a topic is one kind of follow), in two sections: Topics, and People
 * & teams (people and sports teams only: a topic that is one, as [dev.dawnofwar911.enhancedfeed.feed.FollowKinds]
 * works out, plus the people and teams you follow from a card). Companies, products and places stay
 * under Topics. Sorting is quick and invisible: topics are sorted ahead of time (nothing is looked
 * up because the page opened), a name not answered yet is placed by the local guess with no
 * indicator, and if the answer differs its chip slides to its section ([ChipMotion]).
 * Long-press a chip to move it to the other section (your choice always wins). Then
 * suggestions (presets and topics you switched off; tap to follow) and a field to add any topic (a
 * Google News search). Top stories has its own page now ([TopStoriesSettings]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TopicsSettings(navigator: SettingsNavigator) {
    val topics = rememberTopicActions()
    MarkNewSeenOnLeave(FeedSource.Kind.GOOGLE_NEWS)
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val model by store.interests.collectAsState()
    val sources by store.sources.collectAsState()
    val people = remember(model, sources) { FollowsAndMutes.followedPeople(model, sources) }
    val haptics = rememberFeedHaptics()
    // Nothing is looked up because the page opened: topics are sorted ahead of time (FollowKindsRunner).
    // A name not answered yet sits where the local guess puts it; a chip that changes section slides there.
    val peopleChips = topics.chips.following.filter { topics.groupOf(it) == FollowKinds.Group.PEOPLE_TEAMS }
    PreferenceLayout(label = stringResource(R.string.settings_topics_people_teams), onBack = navigator.back) {
        LookaheadScope {
            val motion = remember(this) { ChipMotion(this) }
            CompositionLocalProvider(LocalChipMotion provides motion) {
                PreferenceGroup(heading = stringResource(R.string.settings_topics_section)) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.searchTarget(SettingsOption.TOPICS)) {
                        Column(Modifier.fillMaxWidth().animateContentSize().padding(16.dp)) {
                            FollowingChips(topics, FollowKinds.Group.TOPICS)
                            FromReadingNote(topics.chips.following.filter { topics.groupOf(it) == FollowKinds.Group.TOPICS })
                        }
                    }
                }
                PreferenceGroup(heading = stringResource(R.string.settings_people_teams)) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.searchTarget(SettingsOption.FOLLOWED_PEOPLE)) {
                        Column(Modifier.fillMaxWidth().animateContentSize().padding(16.dp)) {
                            if (people.isEmpty() && peopleChips.isEmpty()) {
                                Text(
                                    stringResource(R.string.settings_people_teams_none),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            FlowRow(modifier = Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val arrivals = rememberArrivals()
                                peopleChips.forEach { source ->
                                    val name = source.query ?: source.title
                                    key(name) { MovableTopicChip(topics, source, moveTo = FollowKinds.Group.TOPICS, arriving = arrivals.isNew(name)) }
                                }
                                arrivals.retain(peopleChips.map { it.query ?: it.title })
                                people.forEach { person ->
                                    InputChip(
                                        modifier = Modifier.chipMotion(),
                                        selected = true,
                                        onClick = {
                                            haptics.tap()
                                            store.followKeys(person.keys, person.label, on = false)
                                        },
                                        label = { Text(person.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        trailingIcon = {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = stringResource(R.string.settings_topic_unfollow, person.label),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        },
                                    )
                                }
                            }
                            FromReadingNote(peopleChips)
                        }
                    }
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
 * Your feed › Top stories (moved out of Topics: it's a source, not a topic): Top stories itself,
 * its card ([dev.dawnofwar911.enhancedfeed.feed.TopStories]: Automatic, Always show or Off) and
 * Top stories in your feed.
 */
@Composable
fun TopStoriesSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val topStories by store.topStories.collectAsState()
    val topStoriesCard by store.topStoriesCard.collectAsState()
    val topStoriesFeed by store.topStoriesFeed.collectAsState()
    PreferenceLayout(label = stringResource(R.string.settings_top_stories), onBack = navigator.back) {
        PreferenceGroup {
            SwitchPreference(
                checked = topStories,
                onCheckedChange = { store.setTopStories(it) },
                label = stringResource(R.string.settings_top_stories),
                description = stringResource(R.string.settings_top_stories_description),
                icon = Icons.Rounded.Newspaper,
                modifier = Modifier.searchTarget(SettingsOption.TOP_STORIES),
            )
            // The card and Top stories in your feed apply only while Top stories is on: hidden, not
            // greyed out, while it is off (DESIGN.md 4.7); their stored choices are kept for when it's on again.
            ExpandAndShrink(visible = topStories) {
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    // Automatic (the default) follows the learning, never hiding the card; Always show and Off are your own choice.
                    val plan = remember(topStoriesCard) {
                        TopStories.cardPlan(TopStories.CardChoice.AUTO, store.maturity().progress)
                    }
                    // Three short choices: segmented buttons (DESIGN.md 4.1), the grey line says what it shows now.
                    SegmentedPreference(
                        label = stringResource(R.string.settings_top_stories_card),
                        entries = listOf(
                            ListPreferenceEntry(TopStories.CardChoice.AUTO, stringResource(R.string.settings_top_stories_card_auto)),
                            ListPreferenceEntry(TopStories.CardChoice.ON, stringResource(R.string.settings_top_stories_card_on)),
                            ListPreferenceEntry(TopStories.CardChoice.OFF, stringResource(R.string.settings_top_stories_card_off)),
                        ),
                        value = topStoriesCard,
                        onValueChange = { store.setTopStoriesCardChoice(it) },
                        // Automatic never hides the card: full while the feed is new, compact once it knows you.
                        description = if (topStoriesCard == TopStories.CardChoice.AUTO) {
                            stringResource(R.string.settings_top_stories_card_auto_showing, plan.headlines)
                        } else {
                            null
                        },
                        modifier = Modifier.searchTarget(SettingsOption.TOP_STORIES_CARD),
                    )
                    SwitchPreference(
                        checked = topStoriesFeed,
                        onCheckedChange = { store.setTopStoriesFeed(it) },
                        label = stringResource(R.string.settings_top_stories_feed),
                        description = stringResource(R.string.settings_top_stories_feed_description),
                        icon = Icons.Rounded.DynamicFeed,
                        modifier = Modifier.searchTarget(SettingsOption.TOP_STORIES_FEED),
                    )
                }
            }
        }
    }
}

/**
 * Your feed › Publications (RSS/Atom feeds): add any feed by link at the top (fetched and parsed
 * first, so only a real feed is added), then the ones you added (switch, remove), the built-in
 * ones (switch), outlets you follow, and the muted ones: the same list as Your feed › Muted's
 * Publications, read from the same store, so the two never disagree.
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
    val model by store.interests.collectAsState()
    val muted = remember(model) { FollowsAndMutes.mutedPublications(model) }
    val outlets = remember(model) { FollowsAndMutes.followedOutlets(model) }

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
        if (outlets.isNotEmpty()) {
            PreferenceGroup(
                heading = stringResource(R.string.settings_followed_outlets),
                description = stringResource(R.string.settings_followed_outlets_note),
                modifier = Modifier.searchTarget(SettingsOption.FOLLOWED_OUTLETS),
            ) {
                outlets.forEach { outlet ->
                    PreferenceTemplate(
                        title = { Text(outlet.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        startWidget = { PreferenceIcon(Icons.Rounded.Newspaper) },
                        endWidget = {
                            TextButton(onClick = { store.followKeys(outlet.keys, outlet.label, on = false) }) {
                                Text(stringResource(R.string.feed_interest_unfollow))
                            }
                        },
                    )
                }
            }
        }
        PreferenceGroup(
            heading = stringResource(R.string.settings_muted),
            description = stringResource(R.string.settings_publications_muted_note),
            modifier = Modifier.searchTarget(SettingsOption.PUBLICATIONS_MUTED),
        ) {
            if (muted.isEmpty()) {
                PreferenceTemplate(title = { Text(stringResource(R.string.settings_publications_muted_none)) })
            }
            muted.forEach { m -> MutedRow(m, onUnmute = { store.unmute(m.keys) }, everywhere = true) }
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
    /** Topics followed in the learning with no Google News topic on (before follows became one kind). */
    val pinnedOnly: List<FollowsAndMutes.Followed> = emptyList(),
    val unfollowPinned: (FollowsAndMutes.Followed) -> Unit = {},
    /** What kind each followed topic is, by its search in lower case ([FollowKinds]). */
    val kinds: Map<String, FollowKinds.Classification> = emptyMap(),
    /** "Move to Topics / People & teams": your correction, kept and always first. */
    val move: (String, FollowKinds.Group) -> Unit = { _, _ -> },
    /** The section each followed topic shows in, by its search in lower case ([FollowsAndMutes.placements]). */
    val placements: Map<String, FollowKinds.Group> = emptyMap(),
    /** Before a typed topic is followed: waits (briefly) for its lookup, so its chip lands in the right section. */
    val prepare: suspend (String) -> Unit = {},
) {
    /** The section [source]'s chip shows in (a name not answered yet: the local guess). */
    fun groupOf(source: FeedSource): FollowKinds.Group =
        placements[(source.query ?: source.title).trim().lowercase()] ?: FollowKinds.Group.TOPICS
}

@Composable
internal fun rememberTopicActions(): TopicActions {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val chips = remember(sources) { TopicChips.split(sources, FeedDefaults.PRESET_TOPICS) }
    val newIds by store.newBuiltIns.collectAsState()
    val model by store.interests.collectAsState()
    val pinnedOnly = remember(model, sources) { FollowsAndMutes.followedTopicsWithoutSource(model, sources) }
    val kindCache by store.followKindCache.collectAsState()
    val kindOverrides by store.followKindOverrides.collectAsState()
    val kinds = remember(model, sources, kindCache, kindOverrides) {
        FollowsAndMutes.topicKinds(model, sources, kindCache, kindOverrides).associateBy { it.name.trim().lowercase() }
    }
    val placements = remember(model, sources, kindCache, kindOverrides) {
        FollowsAndMutes.placements(model, sources, kindCache, kindOverrides)
    }
    // One kind of follow: a topic followed here is followed in the learning too, and unfollowing
    // it here also unfollows it there (a card's "Follow <topic>" does the same the other way).
    return TopicActions(
        chips = chips,
        newIds = newIds,
        follow = { text -> store.followTopic(text) },
        unfollow = { source -> store.unfollowTopic(source.query ?: source.title) },
        pinnedOnly = pinnedOnly,
        unfollowPinned = { topic -> store.followKeys(topic.keys, topic.label, on = false) },
        kinds = kinds,
        move = { name, group -> store.setFollowKindOverride(name, group) },
        placements = placements,
        prepare = { text -> FollowKindsRunner.awaitLookup(context, text) },
    )
}

/**
 * The topics you follow as chips; tapping one stops following it. [group]: only the chips of that
 * section, each with "Move to …" on a long-press; null (the first-run card) shows every topic.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FollowingChips(topics: TopicActions, group: FollowKinds.Group? = null) {
    val haptics = rememberFeedHaptics()
    val chips = if (group == null) topics.chips.following else topics.chips.following.filter { topics.groupOf(it) == group }
    val arrivals = rememberArrivals()
    // Topics followed only in the learning are topics (their key is a topic's).
    val pinnedOnly = if (group == null || group == FollowKinds.Group.TOPICS) topics.pinnedOnly else emptyList()
    if (chips.isEmpty() && pinnedOnly.isEmpty()) {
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
        chips.forEach { source ->
            val name = source.query ?: source.title
            key(name) {
                MovableTopicChip(
                    topics,
                    source,
                    moveTo = if (group == FollowKinds.Group.TOPICS) FollowKinds.Group.PEOPLE_TEAMS else null,
                    arriving = arrivals.isNew(name),
                )
            }
        }
        arrivals.retain(chips.map { it.query ?: it.title })
        pinnedOnly.forEach { topic ->
            InputChip(
                modifier = Modifier.chipMotion(),
                selected = true,
                onClick = {
                    haptics.tap()
                    topics.unfollowPinned(topic)
                },
                label = { Text(topic.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.settings_topic_unfollow, topic.label),
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
        }
    }
}

/**
 * One followed topic's chip: tap stops following it. With [moveTo], a long-press opens a menu (the
 * feed's ⋮ menu style, DESIGN.md 5.3): Move to Topics / People & teams, and Stop following; screen
 * readers get the move as an action. The search behind it never changes.
 */
@Composable
internal fun TopicChip(
    topics: TopicActions,
    source: FeedSource,
    moveTo: FollowKinds.Group?,
    arriving: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberFeedHaptics()
    // A chip just added while the page is open fades in rather than popping (one that changes
    // section keeps its state and slides instead, MovableTopicChip).
    val alpha = remember { Animatable(if (arriving) 0f else 1f) }
    LaunchedEffect(Unit) { if (alpha.value < 1f) alpha.animateTo(1f, tween(CHIP_ARRIVE_MS)) }
    val name = source.query ?: source.title
    val fromReading = stringResource(R.string.reading_added_from)
    var menu by remember { mutableStateOf(false) }
    var longPressed by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val longPressMs = LocalViewConfiguration.current.longPressTimeoutMillis
    if (moveTo != null) {
        // A press held past the long-press timeout opens the menu; lifting then doesn't unfollow.
        LaunchedEffect(interaction) {
            interaction.interactions.collectLatest { i ->
                if (i is PressInteraction.Press) {
                    longPressed = false
                    delay(longPressMs)
                    longPressed = true
                    haptics.tap()
                    menu = true
                }
            }
        }
    }
    val moveLabel = when (moveTo) {
        FollowKinds.Group.PEOPLE_TEAMS -> stringResource(R.string.settings_move_to_people_teams)
        FollowKinds.Group.TOPICS -> stringResource(R.string.settings_move_to_topics)
        null -> null
    }
    Box(modifier.graphicsLayer { this.alpha = alpha.value }) {
        InputChip(
            selected = true,
            onClick = {
                if (longPressed) {
                    longPressed = false
                } else {
                    haptics.tap()
                    topics.unfollow(source)
                }
            },
            interactionSource = interaction,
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
            modifier = if (moveTo != null && moveLabel != null) {
                Modifier.semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(moveLabel) {
                            topics.move(name, moveTo)
                            true
                        },
                    )
                }
            } else {
                Modifier
            },
        )
        if (moveTo != null && moveLabel != null) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(moveLabel) },
                    leadingIcon = {
                        Icon(if (moveTo == FollowKinds.Group.PEOPLE_TEAMS) Icons.Rounded.Person else Icons.Rounded.Sell, contentDescription = null)
                    },
                    onClick = {
                        menu = false
                        haptics.tap()
                        topics.move(name, moveTo)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.settings_topic_unfollow, name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null) },
                    onClick = {
                        menu = false
                        haptics.tap()
                        topics.unfollow(source)
                    },
                )
            }
        }
    }
}

/** How long an arriving chip takes to fade in (the settings fade-through's "in", DESIGN.md 6). */
private const val CHIP_ARRIVE_MS = 195

/**
 * The chips a section has shown, so one that arrives while the page is open fades in
 * ([TopicChip]'s arriving) and the ones there when it opened don't.
 */
internal class Arrivals {
    private val seen = HashSet<String>()
    private var opened = false

    /** Whether [name] is new to this section since the page opened (asked once per chip per frame). */
    fun isNew(name: String): Boolean = seen.add(name) && opened

    /** Forgets chips that left, so one that comes back fades in again. */
    fun retain(names: Collection<String>) {
        seen.retainAll(names.toSet())
    }

    fun markOpened() {
        opened = true
    }
}

@Composable
internal fun rememberArrivals(): Arrivals {
    val arrivals = remember { Arrivals() }
    SideEffect { arrivals.markOpened() }
    return arrivals
}

/** How long a chip takes to slide to its new place (DESIGN.md 6: 300 ms, no bounce). */
private const val CHIP_MOVE_MS = 300

/**
 * Smooth chip moves on Topics, people & teams. Each topic chip's content is kept across the two
 * sections ([MovableTopicChip]), so when the answer for a name placed by the local guess differs
 * (or you move it) the same chip leaves one section and slides into the other, and the chips
 * around it slide to close the gap, rather than one popping out and another popping in. Nothing
 * moves when the page opens: it is drawn in its final layout first, so a move only animates while
 * the page is on screen.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
internal class ChipMotion(val scope: LookaheadScope) {
    private val slots = HashMap<String, @Composable (ChipArgs) -> Unit>()

    /** The kept content for [name]'s chip (made on first use; dropped when the chip goes). */
    fun slot(name: String): @Composable (ChipArgs) -> Unit =
        slots.getOrPut(name) {
            movableContentOf { args: ChipArgs ->
                TopicChip(args.topics, args.source, args.moveTo, args.arriving, Modifier.chipMotion())
            }
        }

    fun retain(names: Collection<String>) {
        slots.keys.retainAll(names.toSet())
    }

    val transform = BoundsTransform { _, _ -> tween(CHIP_MOVE_MS) }
}

internal class ChipArgs(val topics: TopicActions, val source: FeedSource, val moveTo: FollowKinds.Group?, val arriving: Boolean)

/** Set by Topics, people & teams; absent elsewhere (the first-run card), where chips don't move. */
internal val LocalChipMotion = staticCompositionLocalOf<ChipMotion?> { null }

/** Slides a chip to its new place when the layout changes (a chip moving, one added or removed). */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.chipMotion(): Modifier {
    val motion = LocalChipMotion.current ?: return this
    return this.animateBounds(motion.scope, boundsTransform = motion.transform)
}

/** [TopicChip], kept across sections where [LocalChipMotion] is set, so a section change slides. */
@Composable
internal fun MovableTopicChip(topics: TopicActions, source: FeedSource, moveTo: FollowKinds.Group?, arriving: Boolean) {
    val motion = LocalChipMotion.current
    if (motion == null) {
        TopicChip(topics, source, moveTo, arriving)
    } else {
        motion.retain(topics.chips.following.map { it.query ?: it.title })
        motion.slot(source.query ?: source.title)(ChipArgs(topics, source, moveTo, arriving))
    }
}

/** The key to the sparkle on topics added from your reading, shown while one is. */
@Composable
private fun FromReadingNote(chips: List<FeedSource>) {
    if (chips.none { it.fromReading != null }) return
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
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun add() {
        val q = topic.trim()
        if (q.isEmpty() || adding) return
        adding = true
        scope.launch {
            // Waits up to FollowKinds.ADD_WAIT_MS for the lookup, so the chip lands in the right
            // section first time, with no spinner (the field just keeps its text); past that the
            // local guess places it silently and it slides over if the answer differs.
            try {
                topics.prepare(q)
            } finally {
                topics.follow(q)
                topic = ""
                adding = false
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
            IconButton(onClick = { add() }, enabled = topic.isNotBlank() && !adding) {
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

/**
 * "New" beside a built-in an update added (Topics and Publications): plain grey text, not a tinted
 * tag (DESIGN.md: no coloured tags, scope and status in grey).
 */
@Composable
internal fun NewBadge(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.settings_new_badge),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = modifier,
    )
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
