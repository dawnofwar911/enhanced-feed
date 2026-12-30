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

package dev.dawnofwar911.enhancedfeed.share

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedSource
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.SavedStories
import dev.dawnofwar911.enhancedfeed.feed.SavedStory
import dev.dawnofwar911.enhancedfeed.feed.ShareLink
import dev.dawnofwar911.enhancedfeed.ui.FeedTheme

/**
 * Share to Feed: Enhanced Feed in another app's share sheet for a link (ACTION_SEND, text/plain). A
 * small sheet offers Save story (kept with your saved stories, once) and Add publication when the
 * link's site has an RSS or Atom feed ([ShareFeeds]; once: a feed already followed says so). The
 * activity is translucent and closes with the sheet.
 */
class ShareToFeedActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = intent?.takeIf { it.action == Intent.ACTION_SEND }
        val text = shared?.getStringExtra(Intent.EXTRA_TEXT)
        val subject = shared?.getStringExtra(Intent.EXTRA_SUBJECT) ?: shared?.getStringExtra(Intent.EXTRA_TITLE)
        val url = ShareLink.extractUrl(text) ?: ShareLink.extractUrl(subject)
        if (url == null) {
            Toast.makeText(this, R.string.share_no_link, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val title = ShareLink.title(subject, text, url)
        setContent {
            FeedTheme(dark = isSystemInDarkTheme()) {
                ShareSheet(url = url, title = title, onDone = { finish() })
            }
        }
    }
}

private sealed interface FeedLookup {
    data object Checking : FeedLookup

    data class Found(val source: FeedSource) : FeedLookup

    data object None : FeedLookup
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(url: String, title: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val saved by store.saved.collectAsState()
    val sources by store.sources.collectAsState()
    val alreadySaved = SavedStories.contains(saved, url, url)
    var lookup by remember { mutableStateOf<FeedLookup>(FeedLookup.Checking) }
    LaunchedEffect(url) { lookup = ShareFeeds.find(context.applicationContext, url)?.let { FeedLookup.Found(it) } ?: FeedLookup.None }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val host = ShareLink.host(url) ?: url
    val rowColors = ListItemDefaults.colors(containerColor = Color.Transparent)

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    ModalBottomSheet(onDismissRequest = onDone, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
            )
            Text(
                text = host,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )

            ListItem(
                colors = rowColors,
                leadingContent = { Icon(if (alreadySaved) Icons.Rounded.BookmarkAdded else Icons.Rounded.Bookmark, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.share_save_story)) },
                supportingContent = {
                    Text(stringResource(if (alreadySaved) R.string.share_already_saved else R.string.share_save_story_description))
                },
                modifier = Modifier.clickable(enabled = !alreadySaved) {
                    val story = SavedStory(id = url, title = title, source = host, imageUrl = null, link = url, savedAt = System.currentTimeMillis())
                    toast(context.getString(if (store.saveShared(story)) R.string.share_saved else R.string.share_already_saved))
                    onDone()
                },
            )

            val found = (lookup as? FeedLookup.Found)?.source
            val following = found != null && sources.any { (it.url == found.url || it.id == found.id) && it.enabled }
            ListItem(
                colors = rowColors,
                leadingContent = {
                    if (lookup == FeedLookup.Checking) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    } else {
                        Icon(Icons.Rounded.RssFeed, contentDescription = null)
                    }
                },
                headlineContent = { Text(stringResource(R.string.share_add_publication)) },
                supportingContent = {
                    Text(
                        when {
                            lookup == FeedLookup.Checking -> stringResource(R.string.share_looking_for_feed)
                            found == null -> stringResource(R.string.share_no_feed)
                            following -> stringResource(R.string.share_already_following, found.title)
                            else -> found.title
                        },
                    )
                },
                modifier = Modifier.clickable(enabled = found != null && !following) {
                    val source = found ?: return@clickable
                    val added = store.addSource(source)
                    toast(
                        if (added) context.getString(R.string.fold_feed_added, source.title) else context.getString(R.string.fold_feed_already_added),
                    )
                    onDone()
                },
            )
        }
    }
}
