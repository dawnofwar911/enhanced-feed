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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.ReadingAdds

/**
 * Settings › Your feed › Topics (and Publications): what you read a lot and don't follow yet, marked
 * "From your reading" ([ReadingAdds]), each with Add, Not now (30 days) and Never. Topics list every
 * current candidate (strongest first, at most [MAX_SHOWN]); an outlet shows once its feed has been
 * found after a refresh (the suggestion).
 */
@Composable
internal fun ReadingSuggestionsGroup(kind: ReadingAdds.Kind, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val interests by store.interests.collectAsState()
    val state by store.readingAdds.collectAsState()
    val shown = remember(sources, interests, state, kind) {
        val now = System.currentTimeMillis()
        val suggestion = state.suggestion?.takeIf { it.kind == kind }
        val live = if (kind == ReadingAdds.Kind.TOPIC) store.readingCandidates(now).filter { it.kind == kind } else emptyList()
        (listOfNotNull(suggestion) + live).distinctBy { it.key }.take(MAX_SHOWN)
    }
    if (shown.isEmpty()) return
    PreferenceGroup(heading = stringResource(R.string.reading_from_your_reading), modifier = modifier) {
        shown.forEach { c ->
            ReadingSuggestionRow(
                candidate = c,
                onAdd = { store.addFromReading(c, auto = false) },
                onNotNow = { store.readingNotNow(c.key) },
                onNever = { store.readingNever(c.key) },
            )
        }
    }
}

@Composable
private fun ReadingSuggestionRow(candidate: ReadingAdds.Candidate, onAdd: () -> Unit, onNotNow: () -> Unit, onNever: () -> Unit) {
    var menu by rememberSaveable(candidate.key) { mutableStateOf(false) }
    PreferenceTemplate(
        title = { Text(candidate.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = { Text(stringResource(R.string.reading_from_your_reading)) },
        startWidget = { PreferenceIcon(Icons.Rounded.AutoAwesome) },
        endWidget = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onAdd) { Text(stringResource(R.string.reading_add)) }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.reading_more_options))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.reading_not_now)) }, onClick = { menu = false; onNotNow() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.reading_never)) }, onClick = { menu = false; onNever() })
                    }
                }
            }
        },
    )
}

private const val MAX_SHOWN = 5
