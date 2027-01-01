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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.blur.FoldScreenWallpapers
import dev.dawnofwar911.enhancedfeed.blur.LiveWallpaperCapture
import dev.dawnofwar911.enhancedfeed.blur.isLiveWallpaper
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.overlay.HostGlass
import kotlinx.coroutines.launch

/**
 * The health check at the top of the settings home ([HealthRules]): each problem with a one-tap
 * fix, or a short "all good" line. Re-read on every resume, since fixes happen in system screens.
 * Hidden with About › Help › Health check.
 */
@Composable
fun HealthCard(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val prefs = remember { FeedPrefs.get(context) }
    val scope = rememberCoroutineScope()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    val strip by store.strip.collectAsState()
    val sources by store.sources.collectAsState()
    val failures by store.sourceFailures.collectAsState()
    val glassPref by prefs.glassBlurEnabled.flow.collectAsState(initial = remember { prefs.glassBlurEnabled.getBlocking() })
    val captureOn by prefs.glassLiveWallpaperCapture.flow.collectAsState(initial = remember { prefs.glassLiveWallpaperCapture.getBlocking() })
    val host by HostGlass.active.collectAsState()
    val teamsJson by prefs.smartspaceFootballTeams.flow.collectAsState(initial = remember { prefs.smartspaceFootballTeams.getBlocking() })
    val legacyId by prefs.smartspaceFootballTeamId.flow.collectAsState(initial = remember { prefs.smartspaceFootballTeamId.getBlocking() })
    val legacyLeague by prefs.smartspaceFootballLeague.flow.collectAsState(initial = prefs.smartspaceFootballLeague.default)
    val teamCount = remember(teamsJson, legacyId, legacyLeague) { GlanceFootballTeams.decode(teamsJson, legacyId, legacyLeague).size }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        tick++
        if (ok) FeedRepository.get(context).refreshStrip()
    }

    val launcher = remember(resumes) { LauncherStatus.read(context) }
    val live = remember(resumes, tick) {
        val here = isLiveWallpaper(context, refresh = true)
        val thisScreen = FoldScreenWallpapers.screenOf(context)
        val other = if (thisScreen == FoldScreenWallpapers.Screen.INNER) FoldScreenWallpapers.Screen.COVER else FoldScreenWallpapers.Screen.INNER
        here || FoldScreenWallpapers.wasLive(context, other) == true
    }
    val location = remember(resumes, tick) {
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
    val failing = remember(sources, failures) { store.failingSources() }
    val issues = HealthRules.evaluate(
        HealthRules.Input(
            homeKind = launcher.homeKind,
            launcherState = launcher.state,
            glassOn = glassPref || host?.enabled == true,
            liveWallpaper = live,
            captureOn = captureOn,
            footballOn = strip.football,
            footballTeams = teamCount,
            weatherOn = strip.weather,
            locationGranted = location,
            failingSources = failing.map { it.title },
        ),
    )

    PreferenceGroup(heading = stringResource(R.string.health_heading)) {
        if (issues.isEmpty()) {
            PreferenceTemplate(
                title = { Text(stringResource(R.string.health_all_good)) },
                description = { Text(stringResource(R.string.health_all_good_description)) },
                startWidget = { PreferenceIcon(Icons.Rounded.CheckCircle, tint = MaterialTheme.colorScheme.primary) },
            )
        }
        issues.forEach { issue ->
            when (issue) {
                HealthRules.Issue.LAUNCHER_NOT_CONNECTED -> IssueRow(
                    icon = Icons.Rounded.Home,
                    title = stringResource(R.string.health_launcher_title, launcher.homeLabel ?: launcher.homePackage.orEmpty()),
                    description = stringResource(
                        if (launcher.homeKind == LauncherHosts.Kind.LAWNCHAIR) R.string.health_launcher_description_lawnchair else R.string.health_launcher_description,
                    ),
                    action = stringResource(R.string.health_fix_set_up),
                    onFix = { navigator.open(SettingsDeepLinks.FIX_LAUNCHER) },
                )
                HealthRules.Issue.LIVE_CAPTURE_OFF -> IssueRow(
                    icon = Icons.Rounded.Wallpaper,
                    title = stringResource(R.string.health_capture_title),
                    description = stringResource(
                        if (LiveWallpaperCapture.isShizukuRunning()) R.string.health_capture_description else R.string.health_capture_no_shizuku,
                    ),
                    action = stringResource(R.string.health_fix_turn_on),
                    onFix = {
                        when {
                            LiveWallpaperCapture.hasPermission() -> scope.launch { prefs.glassLiveWallpaperCapture.set(true) }
                            // The result turns the setting on (as in Look › Glass & wallpaper).
                            LiveWallpaperCapture.isShizukuRunning() -> LiveWallpaperCapture.requestPermission(context)
                            else -> navigator.open(SettingsDeepLinks.FIX_LIVE_CAPTURE)
                        }
                    },
                )
                HealthRules.Issue.FOOTBALL_NO_TEAMS -> IssueRow(
                    icon = Icons.Rounded.SportsSoccer,
                    title = stringResource(R.string.health_football_title),
                    description = stringResource(R.string.health_football_description),
                    action = stringResource(R.string.health_fix_pick),
                    onFix = { navigator.open(SettingsDeepLinks.FIX_FOOTBALL_TEAMS) },
                )
                HealthRules.Issue.LOCATION_MISSING -> IssueRow(
                    icon = Icons.Rounded.LocationOff,
                    title = stringResource(R.string.health_location_title),
                    description = stringResource(R.string.health_location_description),
                    action = stringResource(R.string.health_fix_allow),
                    onFix = { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                )
                HealthRules.Issue.SOURCES_FAILING -> IssueRow(
                    icon = Icons.Rounded.CloudOff,
                    title = pluralStringResourceCompat(failing.size),
                    description = stringResource(R.string.health_sources_description, failing.take(4).joinToString(", ") { it.title }),
                    action = stringResource(R.string.health_fix_switch_off),
                    onFix = { failing.forEach { store.setEnabled(it.id, false) } },
                )
            }
        }
    }
}

@Composable
private fun pluralStringResourceCompat(count: Int): String =
    androidx.compose.ui.res.pluralStringResource(R.plurals.health_sources_title, count, count)

@Composable
private fun IssueRow(icon: ImageVector, title: String, description: String, action: String, onFix: () -> Unit) {
    PreferenceTemplate(
        title = { Text(title) },
        description = { Text(description) },
        startWidget = { PreferenceIcon(icon, tint = MaterialTheme.colorScheme.error) },
        endWidget = { FilledTonalButton(onClick = onFix) { Text(action) } },
    )
}
