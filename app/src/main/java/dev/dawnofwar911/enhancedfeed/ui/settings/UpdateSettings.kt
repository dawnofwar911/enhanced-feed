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

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.setup.SetupPrefs
import dev.dawnofwar911.enhancedfeed.setup.WhatsNewSheet
import dev.dawnofwar911.enhancedfeed.update.AppUpdater
import dev.dawnofwar911.enhancedfeed.update.UpdatePrefs
import dev.dawnofwar911.enhancedfeed.update.UpdateState
import dev.dawnofwar911.enhancedfeed.update.UpdateVersion

/**
 * Settings › About & troubleshooting › Updates (Origami's in-app updater): the installed build,
 * Check for updates, Download and install with progress (then Android's install prompt), the daily
 * check, and the notification permission it needs to tell you.
 */
@Composable
fun UpdatesGroup() {
    val context = LocalContext.current
    val updater = remember { AppUpdater.get(context) }
    val state by updater.state.collectAsState()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    LaunchedEffect(resumes) { updater.onResumed() }
    var auto by remember { mutableStateOf(UpdatePrefs.autoCheck(context)) }
    var notificationsAllowed by remember(resumes) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationsAllowed = it }
    val installed = updater.installed
    var whatsNew by remember { mutableStateOf(false) }
    var whatsNewAfterUpdate by remember { mutableStateOf(SetupPrefs.whatsNewEnabled(context)) }
    if (whatsNew) WhatsNewSheet(onDismiss = { whatsNew = false })

    PreferenceGroup(
        heading = stringResource(R.string.update_heading),
        description = stringResource(R.string.update_unknown_apps_note, stringResource(R.string.app_name)),
    ) {
        ClickablePreference(
            label = stringResource(R.string.update_check),
            icon = Icons.Rounded.SystemUpdate,
            subtitle = when (val s = state) {
                UpdateState.Idle -> stringResource(R.string.update_installed, installed.label)
                UpdateState.Checking -> stringResource(R.string.update_checking)
                is UpdateState.UpToDate -> stringResource(R.string.update_up_to_date, installed.label)
                is UpdateState.Available -> stringResource(R.string.update_available, s.latest.build)
                is UpdateState.Downloading -> stringResource(R.string.update_available, s.latest.build)
                is UpdateState.ReadyToInstall -> stringResource(R.string.update_available, s.latest.build)
                is UpdateState.Failed -> stringResource(R.string.update_failed, s.reason)
            },
            enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading,
            onClick = { updater.check() },
        )
        when (val s = state) {
            is UpdateState.Available -> ClickablePreference(
                label = stringResource(R.string.update_download_install),
                icon = Icons.Rounded.Download,
                subtitle = stringResource(
                    R.string.update_download_install_description,
                    listOf(s.latest.label, UpdateVersion.sizeLabel(s.size)).filter { it.isNotEmpty() }.joinToString(" · "),
                ),
                onClick = { updater.downloadAndInstall() },
            )
            is UpdateState.Downloading -> ClickablePreference(
                label = stringResource(R.string.update_download_install),
                icon = Icons.Rounded.Download,
                subtitle = stringResource(R.string.update_downloading, (s.progress * 100).toInt()),
                enabled = false,
                endWidget = { CircularProgressIndicator(progress = { s.progress }, modifier = Modifier.size(24.dp)) },
                onClick = {},
            )
            is UpdateState.ReadyToInstall -> ClickablePreference(
                label = stringResource(R.string.update_ready, s.latest.build),
                icon = Icons.Rounded.InstallMobile,
                subtitle = stringResource(R.string.update_ready_description),
                onClick = { updater.downloadAndInstall() },
            )
            else -> Unit
        }
        ClickablePreference(
            label = stringResource(R.string.whats_new_title),
            subtitle = stringResource(R.string.whats_new_row_description, installed.label),
            icon = Icons.Rounded.NewReleases,
            onClick = { whatsNew = true },
        )
        SwitchPreference(
            checked = whatsNewAfterUpdate,
            onCheckedChange = {
                whatsNewAfterUpdate = it
                SetupPrefs.setWhatsNewEnabled(context, it)
            },
            label = stringResource(R.string.whats_new_switch),
            description = stringResource(R.string.whats_new_switch_description),
        )
        SwitchPreference(
            checked = auto,
            onCheckedChange = {
                auto = it
                UpdatePrefs.setAutoCheck(context, it)
                if (it && !notificationsAllowed) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            label = stringResource(R.string.update_auto),
            description = stringResource(R.string.update_auto_description),
        )
        if (auto && !notificationsAllowed) {
            ClickablePreference(
                label = stringResource(R.string.update_allow_notifications),
                subtitle = stringResource(R.string.update_allow_notifications_description),
                icon = Icons.Rounded.Notifications,
                onClick = { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) },
            )
        }
    }
}
