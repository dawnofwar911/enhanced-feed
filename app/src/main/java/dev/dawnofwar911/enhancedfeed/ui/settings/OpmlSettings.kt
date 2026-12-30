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

package dev.dawnofwar911.enhancedfeed.ui.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.Opml
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Publications › OPML: export the publications to an OPML file (for another reader) and import one,
 * with a preview of what's new and what's already there before anything is added ([Opml]). Files
 * through the Storage Access Framework.
 */
@Composable
fun OpmlGroup() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { FeedStore.get(context.applicationContext) }
    var preview by remember { mutableStateOf<Opml.Preview?>(null) }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val list = Opml.publications(store.sources.value)
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    val text = Opml.export(list, context.getString(R.string.opml_file_title), DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now()))
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("no stream")
                }
            }.isSuccess
            toast(if (ok) context.resources.getQuantityString(R.plurals.opml_exported, list.size, list.size) else context.getString(R.string.opml_export_failed))
        }
    }
    val importFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > MAX_OPML_BYTES) null else String(bytes, Charsets.UTF_8)
                    }
                }
            }.getOrNull()
            val p = text?.let { Opml.preview(it, store.sources.value) }
            if (p == null || (p.added.isEmpty() && p.duplicates == 0)) {
                toast(context.getString(R.string.opml_not_opml))
            } else {
                preview = p
            }
        }
    }

    PreferenceGroup(
        heading = stringResource(R.string.opml_heading),
        description = stringResource(R.string.opml_note),
    ) {
        ClickablePreference(
            label = stringResource(R.string.opml_import),
            subtitle = stringResource(R.string.opml_import_description),
            icon = Icons.Rounded.FileDownload,
            modifier = Modifier.searchTarget(SettingsOption.OPML_IMPORT),
            onClick = { importFrom.launch(arrayOf("text/x-opml", "text/xml", "application/xml", "text/plain", "application/octet-stream")) },
        )
        ClickablePreference(
            label = stringResource(R.string.opml_export),
            subtitle = stringResource(R.string.opml_export_description),
            icon = Icons.Rounded.FileUpload,
            modifier = Modifier.searchTarget(SettingsOption.OPML_EXPORT),
            onClick = { exportTo.launch("enhanced-feed-publications-${LocalDate.now()}.opml") },
        )
    }

    preview?.let { p ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(pluralStringResource(R.plurals.opml_preview_title, p.added.size, p.added.size)) },
            text = {
                Column {
                    p.added.take(PREVIEW_ROWS).forEach { e -> Text("• " + e.title, maxLines = 1) }
                    if (p.added.size > PREVIEW_ROWS) Text(stringResource(R.string.opml_preview_more, p.added.size - PREVIEW_ROWS))
                    if (p.duplicates > 0) {
                        Text(
                            pluralStringResource(R.plurals.opml_preview_duplicates, p.duplicates, p.duplicates),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (p.invalid > 0) {
                        Text(
                            pluralStringResource(R.plurals.opml_preview_invalid, p.invalid, p.invalid),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = p.added.isNotEmpty(),
                    onClick = {
                        preview = null
                        val n = store.addSources(p.added.map(Opml::toSource))
                        toast(context.resources.getQuantityString(R.plurals.opml_imported, n, n))
                    },
                ) { Text(stringResource(R.string.opml_preview_add)) }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

private const val PREVIEW_ROWS = 8
private const val MAX_OPML_BYTES = 4 * 1024 * 1024
