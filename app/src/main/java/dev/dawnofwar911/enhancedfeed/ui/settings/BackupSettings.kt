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
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import dev.dawnofwar911.enhancedfeed.feed.Backup
import dev.dawnofwar911.enhancedfeed.feed.BackupIo
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import java.time.LocalDate
import java.util.Date
import kotlinx.coroutines.launch

/**
 * Settings › About › Backup & restore: export settings, topics, publications, football teams and
 * saved stories to a JSON file the user picks (Storage Access Framework), and import one with a
 * preview of what it holds and a confirmation before anything changes ([Backup], [BackupIo]).
 */
@Composable
fun BackupSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { FeedStore.get(context.applicationContext) }
    val linksOnly by store.backupLinksOnly.collectAsState()
    var pending by remember { mutableStateOf<Backup.Parsed.Ok?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            runCatching { BackupIo.export(context, uri, linksOnly) }
                .onSuccess { toast(context.getString(R.string.backup_exported)) }
                .onFailure { toast(context.getString(R.string.backup_export_failed)) }
            busy = false
        }
    }
    val importFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            when (val parsed = runCatching { BackupIo.read(context, uri) }.getOrElse { Backup.Parsed.Error(Backup.Reason.NOT_A_BACKUP) }) {
                is Backup.Parsed.Ok -> pending = parsed
                is Backup.Parsed.Error -> toast(
                    context.getString(
                        when (parsed.reason) {
                            Backup.Reason.NEWER_VERSION -> R.string.backup_import_newer
                            Backup.Reason.NOT_JSON, Backup.Reason.NOT_A_BACKUP -> R.string.backup_import_not_backup
                        },
                    ),
                )
            }
            busy = false
        }
    }

    PreferenceLayout(label = stringResource(R.string.backup_heading), onBack = navigator.back) {
        PreferenceGroup(
            heading = stringResource(R.string.backup_export_heading),
            description = stringResource(R.string.backup_export_note),
        ) {
            SegmentedPreference(
                label = stringResource(R.string.backup_saved_content),
                entries = listOf(
                    ListPreferenceEntry(false, stringResource(R.string.backup_saved_full)),
                    ListPreferenceEntry(true, stringResource(R.string.backup_saved_links)),
                ),
                value = linksOnly,
                onValueChange = { store.setBackupLinksOnly(it) },
                description = stringResource(if (linksOnly) R.string.backup_saved_links_description else R.string.backup_saved_full_description),
                modifier = Modifier.searchTarget(SettingsOption.BACKUP_SAVED_CONTENT),
            )
            ClickablePreference(
                label = stringResource(R.string.backup_export),
                subtitle = stringResource(R.string.backup_export_description),
                icon = Icons.Rounded.FileUpload,
                enabled = !busy,
                modifier = Modifier.searchTarget(SettingsOption.BACKUP_EXPORT),
                onClick = { exportTo.launch("enhanced-feed-backup-${LocalDate.now()}.json") },
            )
        }
        PreferenceGroup(
            heading = stringResource(R.string.backup_import_heading),
            description = stringResource(R.string.backup_import_note),
        ) {
            ClickablePreference(
                label = stringResource(R.string.backup_import),
                subtitle = stringResource(R.string.backup_import_description),
                icon = Icons.Rounded.FileDownload,
                enabled = !busy,
                modifier = Modifier.searchTarget(SettingsOption.BACKUP_IMPORT),
                onClick = { importFrom.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            )
        }
    }

    pending?.let { parsed ->
        val p = remember(parsed) { Backup.preview(parsed) }
        val made = remember(p.exportedAt) {
            if (p.exportedAt > 0) DateFormat.getMediumDateFormat(context).format(Date(p.exportedAt)) else ""
        }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.backup_preview_title)) },
            text = {
                Column {
                    if (made.isNotEmpty()) Text(stringResource(R.string.backup_preview_made, made, p.appVersion.ifEmpty { "?" }))
                    Text(pluralStringResource(R.plurals.backup_preview_settings, p.settings, p.settings))
                    Text(pluralStringResource(R.plurals.backup_preview_topics, p.topics, p.topics))
                    Text(pluralStringResource(R.plurals.backup_preview_publications, p.publications, p.publications))
                    Text(pluralStringResource(R.plurals.backup_preview_teams, p.teams, p.teams))
                    Text(
                        pluralStringResource(
                            if (p.savedLinksOnly) R.plurals.backup_preview_saved_links else R.plurals.backup_preview_saved,
                            p.saved,
                            p.saved,
                        ),
                    )
                    // Follows and mutes (older backups have none): added to yours.
                    if (p.follows + p.mutes > 0) {
                        Text(pluralStringResource(R.plurals.backup_preview_follows, p.follows, p.follows))
                        Text(pluralStringResource(R.plurals.backup_preview_mutes, p.mutes, p.mutes))
                    }
                    Text(stringResource(R.string.backup_preview_what_changes))
                    if (p.follows + p.mutes > 0) Text(stringResource(R.string.backup_preview_choices_added))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        runCatching { BackupIo.apply(context, parsed) }
                            .onSuccess { toast(context.getString(R.string.backup_imported)) }
                            .onFailure { toast(context.getString(R.string.backup_import_failed)) }
                    }
                }) { Text(stringResource(R.string.backup_preview_restore)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}
