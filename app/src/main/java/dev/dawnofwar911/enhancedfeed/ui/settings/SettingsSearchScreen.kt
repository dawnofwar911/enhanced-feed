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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.overlay.HostGlass
import dev.dawnofwar911.enhancedfeed.ui.rememberColourPref
import dev.dawnofwar911.enhancedfeed.ui.theme.ColourChoice
import dev.dawnofwar911.enhancedfeed.ui.theme.rememberColourState

/**
 * Search across every setting (the search button on the settings home), in Origami's pill search
 * bar. Each result shows where it is ("Look › Glass & wallpaper"); picking one opens that page with
 * the search behind it (back returns to the results) and highlights the row ([SettingsHighlight]).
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
                PreferenceGroup(heading = stringResource(R.string.settings_search_results)) {
                    results.forEach { entry ->
                        val where = breadcrumb(entry.route)
                        PreferenceTemplate(
                            title = { Text(entry.title) },
                            description = { Text(where, maxLines = 2) },
                            onClick = {
                                SettingsHighlight.show(entry.option)
                                navigator.open(entry.route)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Where a page is, from its category down: "Look › Glass & wallpaper". */
@Composable
fun breadcrumb(route: SettingsRoute): String = route.trail.map { routeTitle(it) }.joinToString(" › ")

/** Every page's title, as its header shows it. */
@Composable
fun routeTitle(route: SettingsRoute): String = stringResource(
    when (route) {
        SettingsRoute.HOME -> R.string.enhanced_feed_settings_title
        SettingsRoute.SEARCH -> R.string.settings_search
        SettingsRoute.YOUR_FEED -> R.string.settings_your_feed
        SettingsRoute.TOPICS -> R.string.settings_topics_people_teams
        SettingsRoute.PUBLICATIONS -> R.string.settings_publications
        SettingsRoute.TOP_STORIES -> R.string.settings_top_stories
        SettingsRoute.MUTED -> R.string.settings_muted
        SettingsRoute.SAVED -> R.string.feed_saved_title
        SettingsRoute.MUTED_WORDS -> R.string.mute_heading
        SettingsRoute.INTERESTS -> R.string.settings_interests_learning
        SettingsRoute.YOUR_INTERESTS -> R.string.feed_your_interests
        SettingsRoute.TOP_STRIP -> R.string.fold_feed_strip_heading
        SettingsRoute.FOOTBALL -> R.string.settings_strip_football
        SettingsRoute.ADD_TEAM -> R.string.settings_football_add_team
        SettingsRoute.LOOK -> R.string.fold_feed_look_heading
        SettingsRoute.GLASS -> R.string.settings_glass_wallpaper
        SettingsRoute.LAUNCHER -> R.string.feed_launcher_heading
        SettingsRoute.OTHER_LAUNCHERS -> R.string.settings_launcher_others
        SettingsRoute.ABOUT -> R.string.settings_about_troubleshooting
        SettingsRoute.UPDATES -> R.string.update_heading
        SettingsRoute.BACKUP -> R.string.backup_heading
        SettingsRoute.DEVELOPER -> R.string.developer_options
    },
)

/**
 * Every option ([SettingsOption]) by name, with its summary and the words someone might search for
 * it by. The `when`s are exhaustive, so an option can't be added without its search entry. Colours
 * is left out while its group is hidden (Origami isn't the home app), Developer options' rows
 * while that page is hidden (DeveloperOptions), and rows that are hidden while they don't apply
 * ([SettingsShown], DESIGN.md 4.7).
 */
@Composable
private fun settingsIndex(): List<SettingsSearch.Entry> {
    val colours = rememberColourState(rememberColourPref()).choice != ColourChoice.SYSTEM_HIDDEN
    val context = LocalContext.current
    val developer by remember { DeveloperOptions.shown(context) }.collectAsState()
    val store = remember { FeedStore.get(context.applicationContext) }
    val prefs = remember { FeedPrefs.get(context) }
    val topStories by store.topStories.collectAsState()
    val glassOn by prefs.glassBlurEnabled.flow.collectAsState(initial = remember { prefs.glassBlurEnabled.getBlocking() })
    val captureOn by prefs.glassLiveWallpaperCapture.flow.collectAsState(initial = remember { prefs.glassLiveWallpaperCapture.getBlocking() })
    val host by HostGlass.active.collectAsState()
    val hidden = SettingsShown.hidden(SettingsShown.State(topStories, glassOn, host?.enabled == true, captureOn))
    return SettingsOption.entries
        .filter { colours || it != SettingsOption.COLOURS }
        .filter { developer || it.route != SettingsRoute.DEVELOPER }
        .filter { it !in hidden }
        .map { option ->
            val (title, summary) = optionText(option)
            SettingsSearch.Entry(stringResource(title), stringResource(summary), option.route, option.keywords, option)
        }
}

/** The title and summary string of an option. */
private fun optionText(option: SettingsOption): Pair<Int, Int> = when (option) {
    SettingsOption.TOPICS -> R.string.fold_feed_topics_heading to R.string.fold_feed_topics_description
    SettingsOption.FOLLOWED_PEOPLE -> R.string.settings_followed_people to R.string.settings_followed_people_note
    SettingsOption.PUBLICATIONS_MUTED -> R.string.settings_muted to R.string.settings_publications_muted_note
    SettingsOption.FOLLOWED_OUTLETS -> R.string.settings_followed_outlets to R.string.settings_followed_outlets_note
    SettingsOption.MUTED -> R.string.settings_muted to R.string.settings_muted_intro
    SettingsOption.FOLLOWS_AND_MUTES -> R.string.settings_follows_and_mutes to R.string.settings_follows_and_mutes_search
    SettingsOption.ADD_TOPIC -> R.string.fold_feed_add_topic to R.string.fold_feed_topics_description
    SettingsOption.TOP_STORIES -> R.string.settings_top_stories to R.string.settings_top_stories_description
    SettingsOption.TOP_STORIES_CARD -> R.string.settings_top_stories_card to R.string.settings_top_stories_card_description
    SettingsOption.TOP_STORIES_FEED -> R.string.settings_top_stories_feed to R.string.settings_top_stories_feed_description
    SettingsOption.READING_AUTO_ADD -> R.string.reading_auto_add to R.string.reading_auto_add_description
    SettingsOption.READING_SUGGESTIONS -> R.string.reading_from_your_reading to R.string.reading_suggestions_search
    SettingsOption.PUBLICATIONS -> R.string.settings_publications to R.string.settings_publications_note
    SettingsOption.ADD_PUBLICATION -> R.string.settings_publications_add to R.string.settings_publications_note
    SettingsOption.OPML_IMPORT -> R.string.opml_import to R.string.opml_search
    SettingsOption.OPML_EXPORT -> R.string.opml_export to R.string.opml_search
    SettingsOption.EDITION -> R.string.edition_label to R.string.edition_search
    SettingsOption.SAVED_STORIES -> R.string.feed_saved_title to R.string.feed_saved_empty_description
    SettingsOption.MUTED_WORDS -> R.string.mute_heading to R.string.mute_search
    SettingsOption.MATCH_REPORTS -> R.string.settings_match_reports to R.string.settings_match_reports_description
    SettingsOption.YOUR_INTERESTS -> R.string.feed_your_interests to R.string.feed_your_interests_description
    SettingsOption.WHY_THIS_STORY -> R.string.feed_why_this_story to R.string.settings_why_this_story_description
    SettingsOption.FRESH_START -> R.string.feed_fresh_start to R.string.feed_fresh_start_description
    SettingsOption.RESET_LEARNING -> R.string.feed_reset_all_learning to R.string.settings_reset_keeps_description
    SettingsOption.STRIP_FOOTBALL -> R.string.settings_football_pill to R.string.fold_feed_strip_football
    SettingsOption.STRIP_F1 -> R.string.settings_strip_f1 to R.string.fold_feed_strip_f1
    SettingsOption.STRIP_WEATHER -> R.string.settings_strip_weather to R.string.settings_strip_weather_description
    SettingsOption.STRIP_SAVED -> R.string.settings_strip_saved to R.string.settings_strip_saved_description
    SettingsOption.STRIP_ORDER -> R.string.settings_strip_order to R.string.settings_strip_order_note
    SettingsOption.FOOTBALL_TEAMS -> R.string.fold_feed_football_teams to R.string.settings_football_teams_description
    SettingsOption.ADD_TEAM -> R.string.settings_football_add_team to R.string.settings_football_teams_description
    SettingsOption.COLOURS -> R.string.settings_colours to R.string.settings_colours_search
    SettingsOption.THEME -> R.string.settings_theme to R.string.settings_theme_search
    SettingsOption.TEXT_SIZE -> R.string.settings_text_size to R.string.settings_text_size_search
    SettingsOption.READING_FONT -> R.string.settings_reading_font to R.string.settings_reading_font_description
    SettingsOption.LINE_SPACING -> R.string.settings_line_spacing to R.string.settings_line_spacing_search
    SettingsOption.HIGH_CONTRAST -> R.string.settings_high_contrast to R.string.settings_high_contrast_description
    SettingsOption.LIGHTER_FEED -> R.string.settings_lighter_feed to R.string.settings_lighter_feed_description
    SettingsOption.HAPTICS -> R.string.settings_haptics to R.string.settings_haptics_description
    SettingsOption.TIME_FORMAT -> R.string.settings_time_format to R.string.settings_time_format_search
    SettingsOption.TEMPERATURE_UNIT -> R.string.settings_temperature to R.string.settings_temperature_search
    SettingsOption.LANGUAGE -> R.string.settings_language to R.string.settings_language_search
    SettingsOption.GREETING -> R.string.feed_allow_contacts to R.string.feed_allow_contacts_description
    SettingsOption.GLASS_BACKGROUND -> R.string.feed_glass_background to R.string.feed_glass_background_description
    SettingsOption.GLASS_STYLE -> R.string.settings_glass_style to R.string.settings_glass_style_liquid_description
    SettingsOption.BACKGROUND_OPACITY -> R.string.fold_feed_background_opacity to R.string.fold_feed_background_opacity_description
    SettingsOption.WALLPAPER_ACCESS -> R.string.glass_wallpaper_access_label to R.string.glass_wallpaper_only_description
    SettingsOption.LIVE_WALLPAPER_CAPTURE -> R.string.glass_live_wallpaper_capture_label to R.string.glass_live_wallpaper_capture_description
    SettingsOption.LIVE_WALLPAPER_FPS -> R.string.glass_live_wallpaper_fps_label to R.string.settings_wallpaper_note
    SettingsOption.LAUNCHER_STATUS -> R.string.settings_launcher_status to R.string.settings_launcher_not_connected_description
    SettingsOption.HOME_APP -> R.string.settings_launcher_home_app to R.string.settings_launcher_home_app_search
    SettingsOption.LAUNCHER_SETUP -> R.string.settings_launcher_setup to R.string.settings_launcher_setup_note
    SettingsOption.OPEN_FROM_LAUNCHER -> R.string.feed_open_from_launcher_label to R.string.feed_open_from_launcher_description
    SettingsOption.OTHER_LAUNCHERS -> R.string.settings_launcher_others to R.string.settings_launcher_others_steps
    SettingsOption.VERSION -> R.string.settings_version_label to R.string.settings_version_search
    SettingsOption.SOURCE_CODE -> R.string.settings_source_code to R.string.settings_source_code_description
    SettingsOption.RUN_SETUP -> R.string.setup_run_again to R.string.setup_run_again_description
    SettingsOption.HEALTH_CHECK -> R.string.health_switch to R.string.health_switch_description
    SettingsOption.DEBUG_LOGS -> R.string.feed_share_debug_logs to R.string.feed_share_debug_logs_description
    SettingsOption.MOTION_LOG -> R.string.settings_motion_log to R.string.settings_motion_log_description
    SettingsOption.COPY_DIAGNOSTICS -> R.string.feed_copy_diagnostics to R.string.settings_copy_diagnostics_description
    SettingsOption.PICTURE_SOURCE_TEST -> R.string.picture_sources_test to R.string.picture_sources_test_description
    SettingsOption.BING_PICTURES -> R.string.picture_sources_bing to R.string.picture_sources_bing_description
    SettingsOption.DEVELOPER_OPTIONS -> R.string.developer_options_show to R.string.developer_options_show_description
    SettingsOption.UPDATE_CHANNEL -> R.string.update_source to R.string.update_source_description
    SettingsOption.CHECK_FOR_UPDATES -> R.string.update_check to R.string.settings_check_updates_search
    SettingsOption.WHATS_NEW -> R.string.whats_new_title to R.string.whats_new_switch_description
    SettingsOption.LATEST_RELEASE -> R.string.update_latest_release to R.string.update_latest_release_description
    SettingsOption.WHATS_NEW_AFTER_UPDATE -> R.string.whats_new_switch to R.string.whats_new_switch_description
    SettingsOption.DAILY_UPDATE_CHECK -> R.string.update_auto to R.string.update_auto_description
    SettingsOption.UPDATE_NOTIFICATIONS -> R.string.update_allow_notifications to R.string.update_allow_notifications_description
    SettingsOption.BACKUP_EXPORT -> R.string.backup_export to R.string.backup_search
    SettingsOption.BACKUP_SAVED_CONTENT -> R.string.backup_saved_content to R.string.backup_saved_full_description
    SettingsOption.BACKUP_IMPORT -> R.string.backup_import to R.string.backup_import_note
}
