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

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedSource
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.ui.settings.ClickablePreference
import dev.dawnofwar911.enhancedfeed.ui.settings.ConnectedRow
import dev.dawnofwar911.enhancedfeed.ui.settings.ExpandAndShrink
import dev.dawnofwar911.enhancedfeed.ui.settings.GlanceFootballTeamsPreferences
import dev.dawnofwar911.enhancedfeed.ui.settings.LauncherHosts
import dev.dawnofwar911.enhancedfeed.ui.settings.LauncherStatus
import dev.dawnofwar911.enhancedfeed.ui.settings.PreferenceGroup
import dev.dawnofwar911.enhancedfeed.ui.settings.PreferenceIcon
import dev.dawnofwar911.enhancedfeed.ui.settings.PreferenceTemplate
import dev.dawnofwar911.enhancedfeed.ui.settings.SetupRow
import dev.dawnofwar911.enhancedfeed.ui.settings.SourceRow
import dev.dawnofwar911.enhancedfeed.ui.settings.SwitchPreference
import dev.dawnofwar911.enhancedfeed.ui.settings.TopicChipsCard
import dev.dawnofwar911.enhancedfeed.ui.settings.WarningPreference
import dev.dawnofwar911.enhancedfeed.update.UpdatePrefs
import kotlinx.coroutines.launch

/** The setup's steps, in order. */
enum class SetupStep { WELCOME, TOPICS, STRIP, LAUNCHER, PERMISSIONS }

/**
 * The first-run setup: swipeable steps (Material 3 Expressive, in the settings' own components):
 * welcome; topics and publications (the feed's real sources, as Your feed edits them); the top
 * strip, with its follow-ups (football teams, location) only when a pill is on; the -1 page for
 * the phone's home app (LauncherHosts) or just the app; the permissions what was chosen needs.
 * Everything here is an ordinary setting, changed live, so Skip keeps whatever was set so far.
 */
@Composable
fun SetupScreen(onFinish: () -> Unit) {
    val steps = SetupStep.entries
    val pager = rememberPagerState { steps.size }
    val scope = rememberCoroutineScope()
    var teamsOpen by rememberSaveable { mutableStateOf(false) }
    val last = pager.currentPage == steps.lastIndex

    BackHandler(enabled = !teamsOpen && pager.currentPage > 0) {
        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
    }

    Box(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (!last) TextButton(onClick = onFinish) { Text(stringResource(R.string.setup_skip)) }
                }
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    beyondViewportPageCount = 1,
                ) { page ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 640.dp)
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when (steps[page]) {
                                SetupStep.WELCOME -> WelcomeStep()
                                SetupStep.TOPICS -> TopicsStep()
                                SetupStep.STRIP -> StripStep(openTeams = { teamsOpen = true })
                                SetupStep.LAUNCHER -> LauncherStep()
                                SetupStep.PERMISSIONS -> PermissionsStep()
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (pager.currentPage > 0) {
                            TextButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }) {
                                Text(stringResource(R.string.setup_back))
                            }
                        }
                    }
                    PageDots(count = steps.size, current = pager.currentPage)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        Button(onClick = {
                            if (last) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                        }) {
                            Text(stringResource(if (last) R.string.setup_done else R.string.setup_next))
                        }
                    }
                }
            }
        }
        if (teamsOpen) {
            BackHandler { teamsOpen = false }
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                GlanceFootballTeamsPreferences(onBack = { teamsOpen = false })
            }
        }
    }
}

/** Which step is showing: the current one is a wider pill (Expressive), the rest dots. */
@Composable
private fun PageDots(count: Int, current: Int) {
    val label = stringResource(R.string.setup_step_of, current + 1, count)
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        repeat(count) { i ->
            val width by animateDpAsState(if (i == current) 24.dp else 8.dp, label = "dot")
            Box(
                Modifier
                    .size(width = width, height = 8.dp)
                    .background(
                        if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    ),
            )
        }
    }
}

/** A step's header: an icon in a tonal circle, the title (a heading) and what the step is for. */
@Composable
private fun StepHeader(icon: ImageVector, title: String, description: String) {
    Column(Modifier.padding(horizontal = 32.dp).padding(top = 8.dp, bottom = 8.dp)) {
        Box(
            Modifier.size(56.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WelcomeStep() {
    StepHeader(Icons.Rounded.AutoAwesome, stringResource(R.string.setup_welcome_title), stringResource(R.string.setup_welcome_description))
    PreferenceGroup {
        PreferenceTemplate(
            title = { Text(stringResource(R.string.setup_welcome_private)) },
            description = { Text(stringResource(R.string.setup_welcome_private_description)) },
            startWidget = { PreferenceIcon(Icons.Rounded.Lock) },
        )
        PreferenceTemplate(
            title = { Text(stringResource(R.string.setup_welcome_yours)) },
            description = { Text(stringResource(R.string.setup_welcome_yours_description)) },
            startWidget = { PreferenceIcon(Icons.Rounded.Tune) },
        )
        PreferenceTemplate(
            title = { Text(stringResource(R.string.setup_welcome_free)) },
            description = { Text(stringResource(R.string.setup_welcome_free_description)) },
            startWidget = { PreferenceIcon(Icons.Rounded.Security) },
        )
    }
}

@Composable
private fun TopicsStep() {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val newIds by store.newBuiltIns.collectAsState()
    StepHeader(Icons.Rounded.Tune, stringResource(R.string.setup_topics_title), stringResource(R.string.setup_topics_description))
    PreferenceGroup(heading = stringResource(R.string.fold_feed_topics_heading)) {
        TopicChipsCard()
    }
    PreferenceGroup(heading = stringResource(R.string.settings_publications), description = stringResource(R.string.setup_topics_more)) {
        sources.filter { it.kind == FeedSource.Kind.RSS }.forEach { source ->
            SourceRow(
                source = source,
                onToggle = { store.setEnabled(source.id, it) },
                onRemove = { store.removeSource(source.id) },
                isNew = source.id in newIds,
            )
        }
    }
}

@Composable
private fun StripStep(openTeams: () -> Unit) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val strip by store.strip.collectAsState()
    val prefs = remember { FeedPrefs.get(context) }
    val teamsJson by prefs.smartspaceFootballTeams.flow.collectAsState(initial = remember { prefs.smartspaceFootballTeams.getBlocking() })
    val legacyId by prefs.smartspaceFootballTeamId.flow.collectAsState(initial = remember { prefs.smartspaceFootballTeamId.getBlocking() })
    val legacyLeague by prefs.smartspaceFootballLeague.flow.collectAsState(initial = prefs.smartspaceFootballLeague.default)
    val teams = remember(teamsJson, legacyId, legacyLeague) { GlanceFootballTeams.decode(teamsJson, legacyId, legacyLeague) }
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    val location = remember(resumes, tick) {
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        tick++
        if (ok) FeedRepository.get(context).refreshStrip()
    }

    StepHeader(Icons.Rounded.ViewDay, stringResource(R.string.setup_strip_title), stringResource(R.string.setup_strip_description))
    PreferenceGroup {
        SwitchPreference(
            checked = strip.football,
            onCheckedChange = { store.saveStrip(store.strip.value.copy(football = it)) },
            label = stringResource(R.string.settings_strip_football),
            description = stringResource(R.string.fold_feed_strip_football),
        )
        ExpandAndShrink(visible = strip.football) {
            ClickablePreference(
                label = stringResource(R.string.fold_feed_football_teams),
                subtitle = if (teams.isEmpty()) {
                    stringResource(R.string.settings_strip_football_no_teams)
                } else {
                    stringResource(R.string.settings_strip_football_teams, teams.take(4).joinToString(", ") { it.shortName.ifBlank { it.name } })
                },
                icon = Icons.Rounded.SportsSoccer,
                onClick = openTeams,
            )
        }
        SwitchPreference(
            checked = strip.f1,
            onCheckedChange = { store.saveStrip(store.strip.value.copy(f1 = it)) },
            label = stringResource(R.string.settings_strip_f1),
            description = stringResource(R.string.fold_feed_strip_f1),
        )
        SwitchPreference(
            checked = strip.weather,
            onCheckedChange = { on ->
                store.saveStrip(store.strip.value.copy(weather = on))
                if (on && !location) askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            },
            label = stringResource(R.string.settings_strip_weather),
            description = stringResource(R.string.settings_strip_weather_description),
        )
        ExpandAndShrink(visible = strip.weather && !location) {
            ClickablePreference(
                label = stringResource(R.string.setup_allow_location),
                subtitle = stringResource(R.string.settings_strip_weather_needs_location),
                icon = Icons.Rounded.LocationOn,
                onClick = { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
            )
        }
    }
}

@Composable
private fun LauncherStep() {
    val context = LocalContext.current
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val status = remember(resumes) { LauncherStatus.read(context) }
    val kind = status.homeKind
    val capable = kind == LauncherHosts.Kind.ORIGAMI || kind == LauncherHosts.Kind.LAWNCHAIR || kind == LauncherHosts.Kind.NEO
    var minusOne by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val asPage = minusOne ?: capable
    val overlayAllowed = remember(resumes) { Settings.canDrawOverlays(context) }
    val home = status.homeLabel ?: status.homePackage ?: stringResource(R.string.settings_launcher_home_app_none)

    StepHeader(Icons.Rounded.Layers, stringResource(R.string.setup_launcher_title), stringResource(R.string.setup_launcher_description))
    PreferenceGroup {
        ChoiceRow(
            selected = asPage,
            title = stringResource(R.string.setup_launcher_page),
            description = stringResource(R.string.setup_launcher_page_description, home),
            onSelect = { minusOne = true },
        )
        ChoiceRow(
            selected = !asPage,
            title = stringResource(R.string.setup_launcher_app),
            description = stringResource(R.string.setup_launcher_app_description),
            onSelect = { minusOne = false },
        )
    }
    ExpandAndShrink(visible = asPage) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val connected = status.state == LauncherHosts.State.USING && status.connectedLabel != null
            PreferenceGroup(heading = stringResource(R.string.setup_launcher_steps, home)) {
                when {
                    connected -> ConnectedRow(status)
                    kind == LauncherHosts.Kind.NO_THIRD_PARTY_FEED -> WarningPreference(
                        text = stringResource(R.string.settings_launcher_home_cannot_host, home),
                    )
                    else -> SetupRow(LauncherHosts.primarySetup(kind), status.homeLabel.takeIf { kind == LauncherHosts.Kind.LAWNCHAIR || kind == LauncherHosts.Kind.NEO })
                }
                ClickablePreference(
                    label = stringResource(R.string.settings_launcher_home_app),
                    subtitle = home,
                    icon = Icons.Rounded.Home,
                    onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } },
                )
            }
            if (kind != LauncherHosts.Kind.NO_THIRD_PARTY_FEED) {
                PreferenceGroup(description = stringResource(R.string.feed_open_from_launcher_description)) {
                    ClickablePreference(
                        label = stringResource(R.string.feed_open_from_launcher_label),
                        subtitle = stringResource(if (overlayAllowed) R.string.settings_permission_allowed else R.string.setup_overlay_permission),
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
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
    }
}

/** One choice of a single-choice group: a radio button and the whole row as its target. */
@Composable
private fun ChoiceRow(selected: Boolean, title: String, description: String, onSelect: () -> Unit) {
    PreferenceTemplate(
        title = { Text(title) },
        description = { Text(description) },
        startWidget = { RadioButton(selected = selected, onClick = null) },
        onClick = onSelect,
    )
}

@Composable
private fun PermissionsStep() {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val strip by store.strip.collectAsState()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val notifications = remember(resumes, tick) { granted(Manifest.permission.POST_NOTIFICATIONS) }
    val location = remember(resumes, tick) { granted(Manifest.permission.ACCESS_COARSE_LOCATION) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        tick++
        if (ok) FeedRepository.get(context).refreshStrip()
    }
    // Alerts: the daily update check is the only thing that notifies.
    val needsNotifications = remember(resumes) { UpdatePrefs.autoCheck(context) }
    val needsLocation = strip.weather

    StepHeader(Icons.Rounded.Security, stringResource(R.string.setup_permissions_title), stringResource(R.string.setup_permissions_description))
    PreferenceGroup {
        if (!needsNotifications && !needsLocation) {
            PreferenceTemplate(
                title = { Text(stringResource(R.string.setup_permissions_none)) },
                description = { Text(stringResource(R.string.setup_permissions_none_description)) },
                startWidget = { PreferenceIcon(Icons.Rounded.CheckCircle, tint = MaterialTheme.colorScheme.primary) },
            )
        }
        if (needsNotifications) {
            ClickablePreference(
                label = stringResource(R.string.setup_permission_notifications),
                subtitle = stringResource(if (notifications) R.string.settings_permission_allowed else R.string.setup_permission_notifications_description),
                icon = Icons.Rounded.Notifications,
                enabled = !notifications,
                onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) },
            )
        }
        if (needsLocation) {
            ClickablePreference(
                label = stringResource(R.string.setup_permission_location),
                subtitle = stringResource(if (location) R.string.settings_permission_allowed else R.string.setup_permission_location_description),
                icon = Icons.Rounded.LocationOn,
                enabled = !location,
                onClick = { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
            )
        }
    }
    Text(
        stringResource(R.string.setup_permissions_later),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
    )
}
