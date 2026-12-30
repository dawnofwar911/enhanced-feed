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
package dev.dawnofwar911.enhancedfeed.ui.settings

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedParser
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.SavedStory
import kotlinx.coroutines.launch

/**
 * Saved stories (the strip's "Saved" pill opens it on its own; Your feed › Saved stories inside
 * settings). Newest first, with the picture, title, source and when it was saved; tap to read it,
 * the bookmark button removes it (with Undo). Everything here is on the phone, so the list shows
 * offline; the story itself opens in the browser.
 */
@Composable
fun SavedStoriesScreen(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val saved by store.saved.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun remove(story: SavedStory) {
        store.unsave(story.id, story.link)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                context.getString(R.string.feed_saved_removed),
                actionLabel = context.getString(R.string.fold_feed_undo),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) store.restoreSaved(story)
        }
    }

    Box(Modifier.fillMaxSize()) {
        PreferenceLayout(label = stringResource(R.string.feed_saved_title), onBack = navigator.back) {
            if (saved.isEmpty()) {
                PreferenceGroup {
                    PreferenceTemplate(
                        title = { Text(stringResource(R.string.feed_saved_empty)) },
                        description = { Text(stringResource(R.string.feed_saved_empty_description)) },
                        startWidget = { PreferenceIcon(Icons.Rounded.Bookmarks) },
                    )
                }
            } else {
                PreferenceGroup(description = stringResource(R.string.feed_saved_note)) {
                    saved.forEach { story -> SavedRow(story, onOpen = { openStory(context, story.link) }, onRemove = { remove(story) }) }
                }
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(WindowInsets.navigationBars.asPaddingValues())
                .padding(16.dp),
        )
    }
}

@Composable
private fun SavedRow(story: SavedStory, onOpen: () -> Unit, onRemove: () -> Unit) {
    val ago = remember(story.savedAt) {
        DateUtils.getRelativeTimeSpanString(story.savedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    }
    val picture = story.imageUrl ?: remember(story.link) { FeedParser.faviconUrl(story.link) }
    val source = story.source.ifBlank { FeedParser.host(story.link).orEmpty() }
    PreferenceTemplate(
        title = { Text(story.title, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        description = { Text(stringResource(R.string.feed_saved_row, source, ago), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        startWidget = {
            if (picture != null) {
                AsyncImage(
                    model = picture,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
                )
            } else {
                PreferenceIcon(Icons.Rounded.Bookmarks)
            }
        },
        endWidget = {
            val label = stringResource(R.string.feed_saved_remove_story, story.title)
            IconButton(onClick = onRemove, modifier = Modifier.semantics { contentDescription = label }) {
                Icon(Icons.Rounded.BookmarkRemove, contentDescription = null)
            }
        },
        onClick = onOpen,
    )
}

private fun openStory(context: android.content.Context, link: String) {
    val uri = Uri.parse(link)
    try {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
    } catch (e: Exception) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
