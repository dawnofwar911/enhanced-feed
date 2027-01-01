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
package dev.dawnofwar911.enhancedfeed.setup

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.BuildConfig
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.update.AppUpdater
import dev.dawnofwar911.enhancedfeed.update.UpdateVersion
import kotlinx.coroutines.launch

/**
 * Opens one sheet once after an update ([SetupPrefs.takeAfterUpdate]), in the reader or settings:
 * after a nightly (or main) build, the Updates sheet of commits since the build last seen; after a
 * new stable release, its release notes ([WhatsNewSheet]). Never both.
 */
@Composable
fun WhatsNewAfterUpdate() {
    val context = LocalContext.current
    val take = remember { SetupPrefs.takeAfterUpdate(context) }
    var show by remember { mutableStateOf(take.sheet != AfterUpdate.Sheet.NONE) }
    if (!show) return
    when (take.sheet) {
        AfterUpdate.Sheet.CHANGES -> dev.dawnofwar911.enhancedfeed.ui.settings.InstalledUpdatesSheet(
            lastSeenBuild = take.lastSeenBuild,
            lastSeenSha = take.lastSeenSha,
            onDismiss = { show = false },
        )
        AfterUpdate.Sheet.NOTES -> WhatsNewSheet(onDismiss = { show = false })
        AfterUpdate.Sheet.NONE -> Unit
    }
}

private sealed interface Notes {
    data object Loading : Notes
    data class Ready(val items: List<String>, val text: String) : Notes
    data object Unavailable : Notes
}

/**
 * What's new in the installed build: the merged pull requests CI listed in the feed-nightly release
 * ([ReleaseNotes]), with a link to the release page. Opens by itself after an update (switchable
 * in About › Updates) and from About › Updates › What's new.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val build = SetupPrefs.installedBuild
    val installedId = remember { UpdateVersion.installed(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME) }
    val notes by produceState<Notes>(Notes.Loading, build) {
        val body = if (build > 0) AppUpdater.get(context).notesFor(build) else null
        value = if (body == null) {
            Notes.Unavailable
        } else {
            Notes.Ready(ReleaseNotes.items(body), ReleaseNotes.text(body))
        }
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun close() {
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.NewReleases, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = when {
                        installedId.isStable -> stringResource(R.string.whats_new_title_version, installedId.version)
                        build > 0 -> stringResource(R.string.whats_new_title_build, build)
                        else -> stringResource(R.string.whats_new_title)
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 12.dp).semantics { heading() },
                )
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 420.dp).padding(top = 16.dp)) {
                when (val n = notes) {
                    Notes.Loading -> CircularProgressIndicator(Modifier.size(32.dp).align(Alignment.Center))
                    Notes.Unavailable -> Text(
                        stringResource(R.string.whats_new_unavailable),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    is Notes.Ready -> Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        if (n.items.isEmpty()) {
                            Text(n.text.ifBlank { stringResource(R.string.whats_new_none) }, style = MaterialTheme.typography.bodyLarge)
                        } else {
                            n.items.forEach { item ->
                                Row {
                                    Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                                    Text(item, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 10.dp))
                                }
                            }
                        }
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
            ) {
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                                // a stable release's own page (its tag), else the rolling nightly
                                if (installedId.isStable) "https://github.com/${AppUpdater.OWNER}/${AppUpdater.REPO}/releases/tag/v${installedId.version}" else AppUpdater.RELEASE_PAGE,
                            )).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }) { Text(stringResource(R.string.whats_new_release_page)) }
                Button(onClick = { close() }) { Text(stringResource(R.string.whats_new_ok)) }
            }
        }
    }
}
