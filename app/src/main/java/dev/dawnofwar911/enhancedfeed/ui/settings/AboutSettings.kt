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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Text
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.dawnofwar911.enhancedfeed.BuildConfig
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedDebugReport
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.setup.SetupActivity
import dev.dawnofwar911.enhancedfeed.setup.SetupPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings > About & troubleshooting: the version, the debug report and the source code. */
@Composable
fun AboutSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = remember { "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" }
    PreferenceLayout(label = stringResource(R.string.settings_about_troubleshooting), onBack = navigator.back) {
        PreferenceGroup(heading = stringResource(R.string.feed_about_heading)) {
            PreferenceTemplate(
                title = { Text(stringResource(R.string.app_name)) },
                description = { Text(stringResource(R.string.settings_version, version)) },
                startWidget = { PreferenceIcon(Icons.Rounded.Info) },
            )
            ClickablePreference(
                label = stringResource(R.string.settings_source_code),
                subtitle = stringResource(R.string.settings_source_code_description),
                icon = Icons.Rounded.Code,
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
            )
        }
        UpdatesGroup()
        val health by remember { SetupPrefs.healthCard(context) }.collectAsState()
        PreferenceGroup(heading = stringResource(R.string.settings_help)) {
            ClickablePreference(
                label = stringResource(R.string.setup_run_again),
                subtitle = stringResource(R.string.setup_run_again_description),
                icon = Icons.Rounded.RestartAlt,
                onClick = { runCatching { context.startActivity(SetupActivity.intent(context)) } },
            )
            SwitchPreference(
                checked = health,
                onCheckedChange = { SetupPrefs.setHealthCard(context, it) },
                label = stringResource(R.string.health_switch),
                description = stringResource(R.string.health_switch_description),
            )
        }
        PreferenceGroup(
            heading = stringResource(R.string.settings_troubleshooting),
            description = stringResource(R.string.settings_troubleshooting_note),
        ) {
            ClickablePreference(
                label = stringResource(R.string.feed_share_debug_logs),
                subtitle = stringResource(R.string.feed_share_debug_logs_description),
                icon = Icons.Rounded.BugReport,
                onClick = { scope.launch { FeedDebugReport.share(context) } },
            )
            SwitchPreference(
                checked = SettingsMotionDebug.enabled,
                onCheckedChange = { SettingsMotionDebug.set(context, it) },
                label = stringResource(R.string.settings_motion_log),
                description = stringResource(R.string.settings_motion_log_description),
            )
            ClickablePreference(
                label = stringResource(R.string.feed_copy_diagnostics),
                subtitle = stringResource(R.string.settings_copy_diagnostics_description),
                icon = Icons.Rounded.ContentCopy,
                onClick = {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { FeedDiagnostics.statusText(context) }
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("Enhanced Feed diagnostics", text))
                        Toast.makeText(context, R.string.feed_diagnostics_copied, Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }
}

private const val SOURCE_URL = "https://github.com/dawnofwar911/enhanced-feed"
