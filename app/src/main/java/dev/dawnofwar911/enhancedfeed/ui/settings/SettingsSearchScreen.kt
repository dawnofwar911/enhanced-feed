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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R

/**
 * Search across every setting (the search button on the settings home), in Origami's pill search
 * bar. A result opens the page the setting is on.
 */
@Composable
fun SettingsSearchScreen(navigator: SettingsNavigator) {
    var query by rememberSaveable { mutableStateOf("") }
    val entries = settingsIndex()
    val results = SettingsSearch.filter(entries, query)
    PreferenceSearchScaffold(
        value = query,
        onValueChange = { query = it },
        onBack = navigator.back,
        placeholder = stringResource(R.string.settings_search_hint),
    ) { padding ->
        val nav = WindowInsets.navigationBars.asPaddingValues()
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(top = 8.dp, bottom = nav.calculateBottomPadding() + 16.dp),
        ) {
            if (query.isNotBlank() && results.isEmpty()) {
                PreferenceGroupDescription(stringResource(R.string.settings_search_none))
            }
            if (results.isNotEmpty()) {
                PreferenceGroup {
                    results.forEach { entry ->
                        PreferenceTemplate(
                            title = { Text(entry.title) },
                            description = { Text(categoryName(entry.route) + " · " + entry.summary, maxLines = 2) },
                            onClick = { navigator.open(entry.route) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun categoryName(route: SettingsRoute): String = stringResource(
    when (route.category) {
        SettingsRoute.YOUR_FEED -> R.string.settings_your_feed
        SettingsRoute.INTERESTS -> R.string.settings_interests_learning
        SettingsRoute.TOP_STRIP -> R.string.fold_feed_strip_heading
        SettingsRoute.LOOK -> R.string.fold_feed_look_heading
        SettingsRoute.LAUNCHER -> R.string.feed_launcher_heading
        else -> R.string.settings_about_troubleshooting
    },
)

/** Every setting by name, with the words someone might search for it by. */
@Composable
private fun settingsIndex(): List<SettingsSearch.Entry> {
    @Composable
    fun e(title: Int, summary: Int, route: SettingsRoute, keywords: String = "") =
        SettingsSearch.Entry(stringResource(title), stringResource(summary), route, keywords)
    return listOf(
        e(R.string.fold_feed_topics_heading, R.string.fold_feed_topics_description, SettingsRoute.YOUR_FEED, "follow google news search add suggestions"),
        e(R.string.settings_publications, R.string.settings_publications_note, SettingsRoute.YOUR_FEED, "sources rss atom feed url websites"),
        e(R.string.fold_feed_add_feed, R.string.settings_publications_note, SettingsRoute.YOUR_FEED, "rss atom url source"),
        e(R.string.feed_your_interests, R.string.feed_your_interests_description, SettingsRoute.YOUR_INTERESTS, "learning learned mute muted publishers follow unmute"),
        e(R.string.feed_why_this_story, R.string.settings_why_this_story_description, SettingsRoute.INTERESTS, "explain explanation"),
        e(R.string.feed_fresh_start, R.string.feed_fresh_start_description, SettingsRoute.INTERESTS, "learning forget week"),
        e(R.string.feed_reset_all_learning, R.string.settings_reset_all_description, SettingsRoute.INTERESTS, "learning forget clear hidden stories"),
        e(R.string.settings_strip_football, R.string.fold_feed_strip_football, SettingsRoute.TOP_STRIP, "soccer scores live pill"),
        e(R.string.fold_feed_football_teams, R.string.settings_football_teams_description, SettingsRoute.FOOTBALL_TEAMS, "soccer club team fixtures scores espn"),
        e(R.string.settings_strip_f1, R.string.fold_feed_strip_f1, SettingsRoute.TOP_STRIP, "formula 1 race motorsport pill"),
        e(R.string.settings_strip_weather, R.string.settings_strip_weather_description, SettingsRoute.TOP_STRIP, "rain temperature location pill"),
        e(R.string.settings_strip_order, R.string.settings_strip_order_note, SettingsRoute.TOP_STRIP, "pills arrange sort move"),
        e(R.string.feed_glass_background, R.string.feed_glass_background_description, SettingsRoute.LOOK, "blur frosted transparency wallpaper"),
        e(R.string.settings_glass_style, R.string.settings_glass_style_liquid_description, SettingsRoute.LOOK, "liquid standard blur"),
        e(R.string.fold_feed_background_opacity, R.string.fold_feed_background_opacity_description, SettingsRoute.LOOK, "opacity background see-through backdrop"),
        e(R.string.glass_live_wallpaper_capture_label, R.string.glass_live_wallpaper_capture_description, SettingsRoute.LOOK, "shizuku frame rate fps wallpaper access"),
        e(R.string.settings_theme, R.string.settings_theme_search, SettingsRoute.LOOK, "dark light night mode"),
        e(R.string.feed_allow_contacts, R.string.feed_allow_contacts_description, SettingsRoute.LOOK, "greeting name contacts permission"),
        e(R.string.settings_launcher_status, R.string.settings_launcher_not_connected_description, SettingsRoute.LAUNCHER, "minus one -1 page origami provider overlay home"),
        e(R.string.feed_open_from_launcher_label, R.string.feed_open_from_launcher_description, SettingsRoute.LAUNCHER, "display over other apps permission blocked"),
        e(R.string.feed_share_debug_logs, R.string.feed_share_debug_logs_description, SettingsRoute.ABOUT, "bug report diagnostics troubleshooting"),
        e(R.string.feed_copy_diagnostics, R.string.settings_copy_diagnostics_description, SettingsRoute.ABOUT, "debug report clipboard"),
        e(R.string.settings_motion_log, R.string.settings_motion_log_description, SettingsRoute.ABOUT, "animation transition jitter frame debug"),
        e(R.string.settings_source_code, R.string.settings_source_code_description, SettingsRoute.ABOUT, "github version about"),
        e(R.string.feed_saved_title, R.string.feed_saved_empty_description, SettingsRoute.SAVED, "bookmarks read later saved stories"),
        e(R.string.settings_strip_saved, R.string.settings_strip_saved_description, SettingsRoute.TOP_STRIP, "bookmarks saved pill"),
        e(R.string.settings_text_size, R.string.settings_text_size_search, SettingsRoute.LOOK, "font larger smaller reading comfort accessibility"),
        e(R.string.settings_lighter_feed, R.string.settings_lighter_feed_description, SettingsRoute.LOOK, "compact no images pictures data saver reading comfort"),
        e(R.string.settings_haptics, R.string.settings_haptics_description, SettingsRoute.LOOK, "vibration vibrate haptic touch feedback"),
        e(R.string.health_switch, R.string.health_switch_description, SettingsRoute.ABOUT, "status problems fix health check"),
        e(R.string.setup_run_again, R.string.setup_run_again_description, SettingsRoute.ABOUT, "first run welcome onboarding setup wizard"),
        e(R.string.whats_new_title, R.string.whats_new_switch_description, SettingsRoute.ABOUT, "release notes changelog changes update"),
        e(R.string.whats_new_switch, R.string.whats_new_switch_description, SettingsRoute.ABOUT, "release notes changelog after update"),
    )
}
