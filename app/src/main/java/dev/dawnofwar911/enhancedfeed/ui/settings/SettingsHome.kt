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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.dawnofwar911.enhancedfeed.BuildConfig
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedSource
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.FollowsAndMutes
import dev.dawnofwar911.enhancedfeed.feed.StripKind
import dev.dawnofwar911.enhancedfeed.feed.StripOrder
import dev.dawnofwar911.enhancedfeed.overlay.HostGlass
import dev.dawnofwar911.enhancedfeed.setup.SetupPrefs

/**
 * The settings home (Origami's PreferencesDashboard): one card of categories, each with its icon and
 * a summary of its current values. On two panes it stays on the left with the open category
 * highlighted. The search button finds any setting by name.
 */
@Composable
fun SettingsHome(navigator: SettingsNavigator, selected: SettingsRoute?, twoPane: Boolean) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val sources by store.sources.collectAsState()
    val model by store.interests.collectAsState()
    val strip by store.strip.collectAsState()
    val opacity by store.backgroundOpacity.collectAsState()
    val prefs = remember { FeedPrefs.get(context) }
    val glassOn by prefs.glassBlurEnabled.flow.collectAsState(initial = remember { prefs.glassBlurEnabled.getBlocking() })
    val style by prefs.glassBlurStyle.flow.collectAsState(initial = remember { prefs.glassBlurStyle.getBlocking() })
    val host by HostGlass.active.collectAsState()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val dark = isSystemInDarkTheme()

    val topics = sources.count { it.kind == FeedSource.Kind.GOOGLE_NEWS && it.enabled }
    val feeds = sources.count { it.kind == FeedSource.Kind.RSS && it.enabled }
    val saved by store.saved.collectAsState()
    val feedSummary = pluralStringResource(R.plurals.settings_topics_count, topics, topics) + " · " +
        pluralStringResource(R.plurals.settings_sources_count, feeds, feeds) +
        if (saved.isEmpty()) "" else " · " + stringResource(R.string.settings_saved_count, saved.size)

    // Interests & learning lists what the feed worked out by itself; follows and mutes are in Your feed.
    val learned = remember(model, sources) { FollowsAndMutes.learned(model, sources, System.currentTimeMillis()).size }
    val interestsSummary = if (learned == 0) {
        stringResource(R.string.settings_interests_summary_empty)
    } else {
        pluralStringResource(R.plurals.settings_learned_count, learned, learned)
    }

    val pills = (strip.order ?: StripOrder.DEFAULT).filter { strip.isOn(it) }.map { stripName(context, it) }
    val stripSummary = if (pills.isEmpty()) stringResource(R.string.settings_off) else pills.joinToString(", ")

    val percent = if (opacity < 0) (if (dark) FeedStore.DEFAULT_OPACITY_DARK else FeedStore.DEFAULT_OPACITY_LIGHT) else opacity
    val lookSummary = when {
        host != null -> stringResource(R.string.settings_look_summary_host)
        !glassOn -> stringResource(R.string.settings_look_summary_solid)
        style == FeedPrefs.GLASS_STYLE_LIQUID -> stringResource(R.string.settings_look_summary_liquid, percent)
        else -> stringResource(R.string.settings_look_summary_glass, percent)
    }

    val launcher = remember(resumes) { LauncherStatus.read(context) }
    val launcherSummary = launcher.connectedLabel?.let { stringResource(R.string.settings_launcher_summary_connected, it) }
        ?: stringResource(R.string.settings_launcher_summary_not_connected)

    PreferenceLayout(
        label = stringResource(R.string.enhanced_feed_settings_title),
        onBack = navigator.back,
        backArrowVisible = !twoPane,
        actions = {
            FilledTonalIconButton(
                onClick = { navigator.open(SettingsRoute.SEARCH) },
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.settings_search))
            }
        },
    ) {
        val health by remember { SetupPrefs.healthCard(context) }.collectAsState()
        if (health) HealthCard(navigator)
        PreferenceGroup {
            CATEGORY_ROWS.forEach { (route, icon) ->
                val (label, summary) = when (route) {
                    SettingsRoute.YOUR_FEED -> R.string.settings_your_feed to feedSummary
                    SettingsRoute.INTERESTS -> R.string.settings_interests_learning to interestsSummary
                    SettingsRoute.TOP_STRIP -> R.string.fold_feed_strip_heading to stripSummary
                    SettingsRoute.LOOK -> R.string.fold_feed_look_heading to lookSummary
                    SettingsRoute.LAUNCHER -> R.string.feed_launcher_heading to launcherSummary
                    else -> R.string.settings_about_troubleshooting to stringResource(R.string.settings_about_summary, BuildConfig.VERSION_NAME)
                }
                PreferenceCategory(
                    label = stringResource(label),
                    icon = icon,
                    description = summary,
                    isSelected = twoPane && selected == route,
                    onNavigate = { navigator.open(route) },
                )
            }
        }
    }
}

private val CATEGORY_ROWS = listOf(
    SettingsRoute.YOUR_FEED to Icons.Rounded.Tune,
    SettingsRoute.INTERESTS to Icons.Rounded.AutoAwesome,
    SettingsRoute.TOP_STRIP to Icons.Rounded.SportsSoccer,
    SettingsRoute.LOOK to Icons.Rounded.Palette,
    SettingsRoute.LAUNCHER to Icons.Rounded.Home,
    SettingsRoute.ABOUT to Icons.Rounded.Info,
)

/** The short name of a strip pill kind, as the Top strip page and the home summary show it. */
fun stripName(context: Context, kind: StripKind): String = context.getString(
    when (kind) {
        StripKind.FOOTBALL -> R.string.settings_strip_football
        StripKind.F1 -> R.string.settings_strip_f1
        StripKind.WEATHER -> R.string.settings_strip_weather
    },
)
