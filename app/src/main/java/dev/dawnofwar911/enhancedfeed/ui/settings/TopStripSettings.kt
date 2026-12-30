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
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.StripKind
import dev.dawnofwar911.enhancedfeed.feed.StripOrder
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams

/**
 * Settings > Top strip: the pills above the feed (football, whose row also opens its page with the
 * teams; Formula 1, weather, saved), each with a switch, and their order. Weather asks for approximate location when it is switched on.
 */
@Composable
fun TopStripSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val strip by store.strip.collectAsState()
    val prefs = remember { FeedPrefs.get(context) }
    val teamsJson by prefs.smartspaceFootballTeams.flow.collectAsState(initial = remember { prefs.smartspaceFootballTeams.getBlocking() })
    val legacyId by prefs.smartspaceFootballTeamId.flow.collectAsState(initial = remember { prefs.smartspaceFootballTeamId.getBlocking() })
    val legacyLeague by prefs.smartspaceFootballLeague.flow.collectAsState(initial = prefs.smartspaceFootballLeague.default)
    val teams = remember(teamsJson, legacyId, legacyLeague) { GlanceFootballTeams.decode(teamsJson, legacyId, legacyLeague) }
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    var permissionTick by remember { mutableIntStateOf(0) }
    val location = remember(resumes, permissionTick) {
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        permissionTick++
        if (ok) {
            store.saveStrip(store.strip.value.copy(weather = true))
            FeedRepository.get(context).refreshStrip()
        }
    }
    val order = strip.order ?: StripOrder.DEFAULT

    PreferenceLayout(label = stringResource(R.string.fold_feed_strip_heading), onBack = navigator.back) {
        PreferenceGroup(
            heading = stringResource(R.string.settings_strip_pills),
            description = stringResource(R.string.settings_strip_pills_note),
        ) {
            SwitchPreference(
                checked = strip.football,
                onCheckedChange = { store.saveStrip(strip.copy(football = it)) },
                label = stringResource(R.string.settings_strip_football),
                description = if (teams.isEmpty()) {
                    stringResource(R.string.settings_strip_football_no_teams)
                } else {
                    stringResource(R.string.settings_strip_football_teams, teams.take(4).joinToString(", ") { it.shortName.ifBlank { it.name } })
                },
                onClick = { navigator.open(SettingsRoute.FOOTBALL) },
                modifier = Modifier.searchTarget(SettingsOption.STRIP_FOOTBALL),
            )
            SwitchPreference(
                checked = strip.f1,
                onCheckedChange = { store.saveStrip(strip.copy(f1 = it)) },
                label = stringResource(R.string.settings_strip_f1),
                description = stringResource(R.string.fold_feed_strip_f1),
                modifier = Modifier.searchTarget(SettingsOption.STRIP_F1),
            )
            SwitchPreference(
                checked = strip.weather && location,
                onCheckedChange = { on ->
                    if (on && !location) askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) else store.saveStrip(strip.copy(weather = on))
                },
                label = stringResource(R.string.settings_strip_weather),
                description = stringResource(if (location) R.string.settings_strip_weather_description else R.string.settings_strip_weather_needs_location),
                modifier = Modifier.searchTarget(SettingsOption.STRIP_WEATHER),
            )
            SwitchPreference(
                checked = strip.savedPill,
                onCheckedChange = { store.saveStrip(strip.copy(savedPill = it)) },
                label = stringResource(R.string.settings_strip_saved),
                description = stringResource(R.string.settings_strip_saved_description),
                modifier = Modifier.searchTarget(SettingsOption.STRIP_SAVED),
            )
        }

        PreferenceGroup(
            heading = stringResource(R.string.settings_strip_order),
            description = stringResource(R.string.settings_strip_order_note),
            modifier = Modifier.searchTarget(SettingsOption.STRIP_ORDER),
        ) {
            order.forEachIndexed { index, kind ->
                PreferenceTemplate(
                    title = { Text(stripName(context, kind)) },
                    description = if (strip.isOn(kind)) null else { { Text(stringResource(R.string.settings_off)) } },
                    startWidget = { PreferenceIcon(stripIcon(kind)) },
                    endWidget = {
                        Row {
                            IconButton(onClick = { store.saveStrip(strip.copy(order = StripOrder.move(strip.order, kind, -1))) }, enabled = index > 0) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.settings_move_up, stripName(context, kind)))
                            }
                            IconButton(onClick = { store.saveStrip(strip.copy(order = StripOrder.move(strip.order, kind, 1))) }, enabled = index < order.lastIndex) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.settings_move_down, stripName(context, kind)))
                            }
                        }
                    },
                )
            }
            if (strip.order != null) {
                PreferenceTemplate(
                    title = { Text(stringResource(R.string.settings_strip_order_reset_title)) },
                    description = { Text(stringResource(R.string.settings_strip_order_reset_description)) },
                    endWidget = {
                        TextButton(onClick = { store.saveStrip(strip.copy(order = null)) }) { Text(stringResource(R.string.settings_reset)) }
                    },
                    onClick = { store.saveStrip(strip.copy(order = null)) },
                )
            }
        }
    }
}

private fun stripIcon(kind: StripKind): ImageVector = when (kind) {
    StripKind.FOOTBALL -> Icons.Rounded.SportsSoccer
    StripKind.F1 -> Icons.Rounded.SportsMotorsports
    StripKind.WEATHER -> Icons.Rounded.Cloud
}
