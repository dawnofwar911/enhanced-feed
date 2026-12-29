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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
) {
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
            )
        }
    }
}

/**
 * Settings > Launcher: whether a launcher shows the feed as its -1 page, how to turn it on in
 * Origami and in other launchers, and the one permission Android 14+ launchers may need.
 */
@Composable
fun LauncherSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val status = remember(resumes) { LauncherStatus.read(context) }
    val overlayAllowed = remember(resumes) { Settings.canDrawOverlays(context) }

    PreferenceLayout(label = stringResource(R.string.feed_launcher_heading), onBack = navigator.back) {
        PreferenceGroup(heading = stringResource(R.string.settings_launcher_status)) {
            val connected = status.connectedLabel != null
            PreferenceTemplate(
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
            ClickablePreference(
                label = stringResource(R.string.settings_launcher_home_app),
                subtitle = status.homeLabel ?: stringResource(R.string.settings_launcher_home_app_none),
                icon = Icons.Rounded.Home,
                onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
            )
        }

        PreferenceGroup(
            heading = stringResource(R.string.settings_launcher_setup),
            description = stringResource(R.string.settings_launcher_setup_note),
        ) {
            PreferenceTemplate(
                title = { Text(stringResource(R.string.settings_launcher_origami)) },
                description = { Text(stringResource(R.string.settings_launcher_origami_steps)) },
                startWidget = { PreferenceIcon(Icons.Rounded.Layers) },
            )
            PreferenceTemplate(
                title = { Text(stringResource(R.string.settings_launcher_others)) },
                description = { Text(stringResource(R.string.settings_launcher_others_steps)) },
                startWidget = { PreferenceIcon(Icons.Rounded.Apps) },
            )
        }

        PreferenceGroup(heading = stringResource(R.string.feed_permissions_heading)) {
            PreferenceTemplate(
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
