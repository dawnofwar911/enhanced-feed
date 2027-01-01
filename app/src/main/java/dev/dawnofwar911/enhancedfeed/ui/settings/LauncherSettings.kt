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

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedStore

/**
 * Whether a launcher has Enhanced Feed as its -1 page: the launcher bound this process's overlay
 * now ([FeedDiagnostics]), or the last one that bound it ([FeedStore.lastLauncher]).
 */
data class LauncherStatus(
    /** The launcher that has the feed, by name, or null when none has bound it yet. */
    val connectedLabel: String?,
    val connectedNow: Boolean,
    val lastBoundAt: Long,
    /** The phone's home app, by name. */
    val homeLabel: String?,
    val homePackage: String?,
    /** The package of the launcher that last bound the feed. */
    val lastPackage: String? = null,
) {
    val homeKind: LauncherHosts.Kind get() = LauncherHosts.classify(homePackage)
    val state: LauncherHosts.State get() = LauncherHosts.state(homePackage, lastPackage)

    companion object {
        fun read(context: Context): LauncherStatus {
            val pm = context.packageManager
            fun label(pkg: String): String = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            val last = runCatching { FeedStore.get(context.applicationContext).lastLauncher() }.getOrNull()
            val home = runCatching {
                pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName?.takeIf { it != "android" }
            }.getOrNull()
            return LauncherStatus(
                connectedLabel = last?.first?.let(::label),
                connectedNow = FeedDiagnostics.overlayAttached,
                lastBoundAt = last?.second ?: 0L,
                homeLabel = home?.let(::label),
                homePackage = home,
                lastPackage = last?.first,
            )
        }
    }
}

/**
 * Settings > Launcher: whether a launcher shows the feed as its -1 page, how to turn it on in the
 * phone's home app (other launchers on their own page), and the one permission Android 14+
 * launchers may need.
 */
@Composable
fun LauncherSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val status = remember(resumes) { LauncherStatus.read(context) }
    val overlayAllowed = remember(resumes) { Settings.canDrawOverlays(context) }

    PreferenceLayout(label = stringResource(R.string.feed_launcher_heading), onBack = navigator.back) {
        PreferenceGroup(heading = stringResource(R.string.settings_launcher_status)) {
            if (status.state == LauncherHosts.State.HOME_NOT_USING) {
                HomeNotUsingRow(status, Modifier.searchTarget(SettingsOption.LAUNCHER_STATUS))
            } else {
                ConnectedRow(status, Modifier.searchTarget(SettingsOption.LAUNCHER_STATUS))
            }
            ClickablePreference(
                modifier = Modifier.searchTarget(SettingsOption.HOME_APP),
                label = stringResource(R.string.settings_launcher_home_app),
                subtitle = status.homeLabel ?: stringResource(R.string.settings_launcher_home_app_none),
                icon = Icons.Rounded.Home,
                onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
            )
        }

        // Only the steps for the phone's home app; the rest on "Other launchers".
        val kind = status.homeKind
        PreferenceGroup(
            heading = stringResource(R.string.settings_launcher_setup),
            description = stringResource(R.string.settings_launcher_setup_note),
        ) {
            SetupRow(
                LauncherHosts.primarySetup(kind),
                status.homeLabel.takeIf { kind == LauncherHosts.Kind.LAWNCHAIR || kind == LauncherHosts.Kind.NEO },
                Modifier.searchTarget(SettingsOption.LAUNCHER_SETUP),
            )
            PagePreference(
                label = stringResource(R.string.settings_launcher_others),
                summary = (LauncherHosts.otherSetups(kind).map { setupShortName(it) } + stringResource(R.string.settings_launcher_one_ui_short))
                    .joinToString(", "),
                icon = Icons.Rounded.Apps,
                onClick = { navigator.open(SettingsRoute.OTHER_LAUNCHERS) },
            )
        }

        PreferenceGroup(heading = stringResource(R.string.feed_permissions_heading)) {
            PreferenceTemplate(
                modifier = Modifier.searchTarget(SettingsOption.OPEN_FROM_LAUNCHER),
                title = { Text(stringResource(R.string.feed_open_from_launcher_label)) },
                description = {
                    Text(stringResource(if (overlayAllowed) R.string.settings_permission_allowed else R.string.feed_open_from_launcher_description))
                },
                enabled = !overlayAllowed,
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    }
                },
            )
        }
    }
}

/** The usual status: the launcher that last bound the feed is the home app (or there is none). */
@Composable
internal fun ConnectedRow(status: LauncherStatus, modifier: Modifier = Modifier) {
    val connected = status.connectedLabel != null
    PreferenceTemplate(
        modifier = modifier,
        title = {
            Text(
                if (connected) {
                    stringResource(R.string.settings_launcher_connected, status.connectedLabel.orEmpty())
                } else {
                    stringResource(R.string.settings_launcher_not_connected)
                },
            )
        },
        description = {
            Text(
                when {
                    !connected -> stringResource(R.string.settings_launcher_not_connected_description)
                    status.connectedNow -> stringResource(R.string.settings_launcher_connected_now)
                    else -> stringResource(
                        R.string.settings_launcher_connected_last,
                        DateUtils.getRelativeTimeSpanString(status.lastBoundAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                    )
                },
            )
        },
        startWidget = {
            PreferenceIcon(
                if (connected) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
                tint = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        },
    )
}

/** The home app is a different launcher from the one that last bound the feed (or none has). */
@Composable
private fun HomeNotUsingRow(status: LauncherStatus, modifier: Modifier = Modifier) {
    val home = status.homeLabel ?: status.homePackage.orEmpty()
    val explanation = when (status.homeKind) {
        LauncherHosts.Kind.NO_THIRD_PARTY_FEED -> stringResource(R.string.settings_launcher_home_cannot_host, home)
        LauncherHosts.Kind.ORIGAMI -> stringResource(R.string.settings_launcher_origami_steps)
        LauncherHosts.Kind.LAWNCHAIR -> stringResource(R.string.settings_launcher_lawnchair_steps)
        LauncherHosts.Kind.NEO -> stringResource(R.string.settings_launcher_picker_steps, home)
        else -> stringResource(R.string.settings_launcher_home_other, home)
    }
    val extra = status.connectedLabel?.let { stringResource(R.string.settings_launcher_last_used_by, it) }
    PreferenceTemplate(
        modifier = modifier,
        title = { Text(stringResource(R.string.settings_launcher_home_not_using, home)) },
        description = { Text(if (extra != null) "$explanation\n\n$extra" else explanation) },
        startWidget = {
            PreferenceIcon(
                if (status.homeKind == LauncherHosts.Kind.NO_THIRD_PARTY_FEED) Icons.Rounded.Error else Icons.Rounded.Info,
                tint = if (status.homeKind == LauncherHosts.Kind.NO_THIRD_PARTY_FEED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        },
    )
}

/** One launcher's steps; [launcherName] names the picker launcher when it is the home app. */
@Composable
internal fun SetupRow(setup: LauncherHosts.Setup, launcherName: String?, modifier: Modifier = Modifier) {
    when (setup) {
        LauncherHosts.Setup.ORIGAMI -> PreferenceTemplate(
            modifier = modifier,
            title = { Text(stringResource(R.string.settings_launcher_origami)) },
            description = { Text(stringResource(R.string.settings_launcher_origami_steps)) },
            startWidget = { PreferenceIcon(Icons.Rounded.Layers) },
        )
        LauncherHosts.Setup.LAWNCHAIR -> PreferenceTemplate(
            modifier = modifier,
            title = { Text(launcherName ?: stringResource(R.string.settings_launcher_lawnchair)) },
            description = { Text(stringResource(R.string.settings_launcher_lawnchair_steps)) },
            startWidget = { PreferenceIcon(Icons.Rounded.Apps) },
        )
        LauncherHosts.Setup.PICKER -> PreferenceTemplate(
            modifier = modifier,
            title = { Text(launcherName ?: stringResource(R.string.settings_launcher_picker)) },
            description = {
                Text(
                    if (launcherName != null) {
                        stringResource(R.string.settings_launcher_picker_steps, launcherName)
                    } else {
                        stringResource(R.string.settings_launcher_picker_generic)
                    },
                )
            },
            startWidget = { PreferenceIcon(Icons.Rounded.Apps) },
        )
        LauncherHosts.Setup.BRIDGE -> PreferenceTemplate(
            modifier = modifier,
            title = { Text(stringResource(R.string.settings_launcher_bridge)) },
            description = { Text(stringResource(R.string.settings_launcher_bridge_steps)) },
            startWidget = { PreferenceIcon(Icons.Rounded.Hub) },
        )
    }
}

/** The short name of a launcher's setup, for the Other launchers row's summary. */
@Composable
private fun setupShortName(setup: LauncherHosts.Setup): String = stringResource(
    when (setup) {
        LauncherHosts.Setup.ORIGAMI -> R.string.settings_launcher_origami
        LauncherHosts.Setup.LAWNCHAIR -> R.string.settings_launcher_lawnchair
        LauncherHosts.Setup.PICKER -> R.string.settings_launcher_picker_short
        LauncherHosts.Setup.BRIDGE -> R.string.settings_launcher_bridge
    },
)

/**
 * Launcher › Other launchers: the steps for the launchers that aren't the phone's home app, and the
 * launchers that can't show a third-party -1 page at all.
 */
@Composable
fun OtherLaunchersSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val status = remember(resumes) { LauncherStatus.read(context) }
    PreferenceLayout(label = stringResource(R.string.settings_launcher_others), onBack = navigator.back) {
        PreferenceGroup(
            description = stringResource(R.string.settings_launcher_others_steps),
            modifier = Modifier.searchTarget(SettingsOption.OTHER_LAUNCHERS),
        ) {
            LauncherHosts.otherSetups(status.homeKind).forEach { SetupRow(it, null) }
            PreferenceTemplate(
                title = { Text(stringResource(R.string.settings_launcher_cannot)) },
                description = { Text(stringResource(R.string.settings_launcher_cannot_description)) },
                startWidget = { PreferenceIcon(Icons.Rounded.PhoneAndroid) },
                enabled = false,
            )
        }
    }
}
