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
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.setup.SetupPrefs
import dev.dawnofwar911.enhancedfeed.setup.WhatsNewNotes
import dev.dawnofwar911.enhancedfeed.setup.WhatsNewSheet
import dev.dawnofwar911.enhancedfeed.setup.loadWhatsNewNotes
import dev.dawnofwar911.enhancedfeed.update.AppUpdater
import dev.dawnofwar911.enhancedfeed.update.UpdateChanges
import dev.dawnofwar911.enhancedfeed.update.UpdatePrefs
import dev.dawnofwar911.enhancedfeed.update.UpdateState
import dev.dawnofwar911.enhancedfeed.update.UpdateVersion

/**
 * Settings › About & troubleshooting › Updates (Origami's in-app updater): Check for updates with the
 * installed build, Download and install (first the Updates sheet: the commits since the installed
 * build, fetched first while the row says "Checking what's new…", then Download update) with
 * progress (then Android's install prompt), What's
 * new and the channel's latest release on GitHub; then what happens automatically: What's new
 * after an update, the daily check, and the notification permission the daily check needs to tell
 * you. The update notification opens here. Enhanced Glance's Updates page has the same layout,
 * labels and strings.
 */
@Composable
fun UpdateSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val updater = remember { AppUpdater.get(context) }
    val state by updater.state.collectAsState()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    LaunchedEffect(resumes) { updater.onResumed() }
    var auto by remember { mutableStateOf(UpdatePrefs.autoCheck(context)) }
    var channel by remember { mutableStateOf(UpdatePrefs.channel(context)) }
    var notificationsAllowed by remember(resumes) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationsAllowed = it }
    val installed = updater.installed
    val scope = rememberCoroutineScope()
    // Both sheets open with what they list already loaded (the tapped row says "Checking what's
    // new…" meanwhile, at most UpdateChanges.SHEET_WAIT_MS), so each rises once to its final height.
    var whatsNew by remember { mutableStateOf<WhatsNewNotes?>(null) }
    var loadingWhatsNew by remember { mutableStateOf(false) }
    var whatsNewAfterUpdate by remember { mutableStateOf(SetupPrefs.whatsNewEnabled(context)) }
    whatsNew?.let { WhatsNewSheet(notes = it, onDismiss = { whatsNew = null }) }
    // The Updates sheet (Origami's): the commits since the installed build, then Download update.
    var changes by remember { mutableStateOf<Pair<UpdateState.Available, UpdateChanges.Result>?>(null) }
    var loadingChanges by remember { mutableStateOf(false) }
    val availableNow = state as? UpdateState.Available
    LaunchedEffect(availableNow) { if (availableNow == null) changes = null }
    changes?.let { (forBuild, result) ->
        if (forBuild == availableNow) {
            UpdatesSheet(available = forBuild, result = result, onDismiss = { changes = null }, onDownload = { updater.downloadAndInstall() })
        }
    }

    PreferenceLayout(label = stringResource(R.string.update_heading), onBack = navigator.back) {
        PreferenceGroup(description = stringResource(R.string.update_unknown_apps_note, stringResource(R.string.app_name))) {
            // Stable (v* releases) or Nightly (the rolling feed-nightly); switching checks again.
            SegmentedPreference(
                label = stringResource(R.string.update_source),
                entries = listOf(
                    ListPreferenceEntry(UpdateVersion.Channel.STABLE, stringResource(R.string.update_source_stable)),
                    ListPreferenceEntry(UpdateVersion.Channel.NIGHTLY, stringResource(R.string.update_source_nightly)),
                ),
                value = channel,
                onValueChange = {
                    channel = it
                    updater.setChannel(it)
                },
                description = stringResource(R.string.update_source_description),
                modifier = Modifier.searchTarget(SettingsOption.UPDATE_CHANNEL),
            )
            ClickablePreference(
                label = stringResource(R.string.update_check),
                icon = Icons.Rounded.SystemUpdate,
                subtitle = updateStateText(state, installed.display),
                enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading,
                modifier = Modifier.searchTarget(SettingsOption.CHECK_FOR_UPDATES),
                onClick = { updater.check() },
            )
            when (val s = state) {
                is UpdateState.Available -> ClickablePreference(
                    label = stringResource(R.string.update_download_install),
                    icon = Icons.Rounded.Download,
                    subtitle = if (loadingChanges) {
                        stringResource(R.string.update_changes_loading)
                    } else {
                        stringResource(
                            R.string.update_download_install_description,
                            listOf(s.latest.display, UpdateVersion.sizeLabel(s.size)).filter { it.isNotEmpty() }.joinToString(" · "),
                        )
                    },
                    enabled = !loadingChanges,
                    endWidget = if (loadingChanges) {
                        { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                    } else {
                        null
                    },
                    onClick = {
                        loadingChanges = true
                        scope.launch {
                            try {
                                changes = s to updater.changesForSheet(s)
                            } finally {
                                loadingChanges = false
                            }
                        }
                    },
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
                    label = if (s.latest.version.isNotEmpty()) {
                        stringResource(R.string.update_ready_version, s.latest.version)
                    } else {
                        stringResource(R.string.update_ready, s.latest.build)
                    },
                    icon = Icons.Rounded.InstallMobile,
                    subtitle = stringResource(R.string.update_ready_description),
                    onClick = { updater.downloadAndInstall() },
                )
                else -> Unit
            }
            ClickablePreference(
                label = stringResource(R.string.whats_new_title),
                subtitle = if (loadingWhatsNew) {
                    stringResource(R.string.update_changes_loading)
                } else {
                    stringResource(R.string.whats_new_row_description, installed.display)
                },
                icon = Icons.Rounded.NewReleases,
                enabled = !loadingWhatsNew,
                endWidget = if (loadingWhatsNew) {
                    { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                } else {
                    null
                },
                modifier = Modifier.searchTarget(SettingsOption.WHATS_NEW),
                onClick = {
                    loadingWhatsNew = true
                    scope.launch {
                        try {
                            whatsNew = loadWhatsNewNotes(context)
                        } finally {
                            loadingWhatsNew = false
                        }
                    }
                },
            )
            // The update channel's newest build on GitHub: the latest release, or the rolling nightly.
            val stable = channel == UpdateVersion.Channel.STABLE
            ClickablePreference(
                label = stringResource(if (stable) R.string.update_latest_release else R.string.update_latest_nightly),
                subtitle = stringResource(if (stable) R.string.update_latest_release_description else R.string.update_latest_nightly_description),
                icon = Icons.Rounded.Public,
                modifier = Modifier.searchTarget(SettingsOption.LATEST_RELEASE),
                onClick = {
                    val url = UpdateVersion.releasePage(channel, "https://github.com/${AppUpdater.OWNER}/${AppUpdater.REPO}", AppUpdater.TAG_NAME)
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_updates_automatic)) {
            SwitchPreference(
                checked = whatsNewAfterUpdate,
                onCheckedChange = {
                    whatsNewAfterUpdate = it
                    SetupPrefs.setWhatsNewEnabled(context, it)
                },
                label = stringResource(R.string.whats_new_switch),
                description = stringResource(R.string.whats_new_switch_description),
                modifier = Modifier.searchTarget(SettingsOption.WHATS_NEW_AFTER_UPDATE),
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
                modifier = Modifier.searchTarget(SettingsOption.DAILY_UPDATE_CHECK),
            )
            if (auto && !notificationsAllowed) {
                ClickablePreference(
                    label = stringResource(R.string.update_allow_notifications),
                    subtitle = stringResource(R.string.update_allow_notifications_description),
                    icon = Icons.Rounded.Notifications,
                    modifier = Modifier.searchTarget(SettingsOption.UPDATE_NOTIFICATIONS),
                    onClick = { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) },
                )
            }
        }
    }
}

/** The update check's state in words, with the installed build ("1.0.0", or "build 151 · abc1234"). */
@Composable
private fun updateStateText(state: UpdateState, installed: String): String = when (state) {
    UpdateState.Idle -> stringResource(R.string.update_installed, installed)
    UpdateState.Checking -> stringResource(R.string.update_checking)
    is UpdateState.UpToDate -> stringResource(R.string.update_up_to_date, installed)
    is UpdateState.AheadOfStable -> stringResource(R.string.update_ahead_of_stable, state.latest.display)
    is UpdateState.Available -> availableText(state.latest)
    is UpdateState.Downloading -> availableText(state.latest)
    is UpdateState.ReadyToInstall -> availableText(state.latest)
    is UpdateState.Failed -> stringResource(R.string.update_failed, state.reason)
}

/** About's Updates row: the update state, then whether it checks daily. */
@Composable
fun updatesSummary(): String {
    val context = LocalContext.current
    val updater = remember { AppUpdater.get(context) }
    val state by updater.state.collectAsState()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val auto = remember(resumes) { UpdatePrefs.autoCheck(context) }
    return updateStateText(state, updater.installed.display) + " · " +
        stringResource(if (auto) R.string.settings_updates_checks_daily else R.string.settings_updates_no_daily_check)
}

/** "Version 1.0.0 is available" for a stable release, "Build 146 is available" for a nightly. */
@Composable
private fun availableText(latest: UpdateVersion.BuildId): String =
    if (latest.version.isNotEmpty()) {
        stringResource(R.string.update_available_version, latest.version)
    } else {
        stringResource(R.string.update_available, latest.build)
    }
