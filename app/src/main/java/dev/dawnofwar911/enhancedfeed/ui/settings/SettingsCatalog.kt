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

/**
 * Every option in the settings: the page it is on, the stored preference keys it reads and writes,
 * and extra words search finds it by. Search lists each one with its breadcrumb and, when picked,
 * opens its page and highlights its row ([SettingsHighlight]). Titles and summaries are string
 * resources, mapped in SettingsSearchScreen with an exhaustive `when`, so a new option can't be
 * left out of search. Pure Kotlin, unit tested on the JVM (SettingsCatalogTest checks that every
 * page and every stored key is covered).
 */
enum class SettingsOption(val route: SettingsRoute, val keywords: String, val prefKeys: List<String> = emptyList()) {
    // Your feed › Topics, people & teams / Publications / Top stories / Muted / Saved stories / Match reports
    TOPICS(SettingsRoute.TOPICS, "follow following suggested chips google news topics", listOf("sources")),
    FOLLOWED_PEOPLE(SettingsRoute.TOPICS, "people teams players clubs drivers national names follow following unfollow move", listOf("learning_v2", "follow_kind_overrides")),
    ADD_TOPIC(SettingsRoute.TOPICS, "add topic search google news"),
    TOP_STORIES(SettingsRoute.TOP_STORIES, "headlines top stories google news explore exploration discover trending", listOf("top_stories")),
    TOP_STORIES_CARD(SettingsRoute.TOP_STORIES, "headlines card top stories biggest news automatic learning compact generic", listOf("top_stories_card")),
    TOP_STORIES_FEED(SettingsRoute.TOP_STORIES, "headlines sections top stories in your feed mix ordinary cold start", listOf("top_stories_feed")),
    READING_SUGGESTIONS(SettingsRoute.TOPICS, "suggested suggestions from your reading read a lot not now never"),
    PUBLICATIONS(SettingsRoute.PUBLICATIONS, "sources rss atom feed websites sites blogs built in", listOf("sources")),
    PUBLICATIONS_MUTED(SettingsRoute.PUBLICATIONS, "muted publications sites outlets unmute don't show stories from block hide", listOf("learning_v2")),
    FOLLOWED_OUTLETS(SettingsRoute.PUBLICATIONS, "outlets followed follow publishers google news unfollow"),
    MUTED(SettingsRoute.MUTED, "mute muted hidden hide block publications sites outlets topics people teams places unmute", listOf("learning_v2")),
    ADD_PUBLICATION(SettingsRoute.PUBLICATIONS, "add link url rss atom source"),
    OPML_IMPORT(SettingsRoute.PUBLICATIONS, "opml import feeds reader feedly inoreader move file"),
    OPML_EXPORT(SettingsRoute.PUBLICATIONS, "opml export feeds file share reader"),
    EDITION(SettingsRoute.YOUR_FEED, "edition region country language local news google news united kingdom us deutschland france", listOf("edition")),
    SAVED_STORIES(SettingsRoute.SAVED, "bookmarks read later saved stories offline", listOf("saved_stories")),
    MUTED_WORDS(SettingsRoute.MUTED_WORDS, "mute muted words phrases spoilers hide block filter keywords", listOf("muted_words")),
    MATCH_REPORTS(SettingsRoute.YOUR_FEED, "match reports football soccer scores results teams follow hide filter", listOf("match_reports_followed_only")),

    // Interests & learning
    FOLLOWS_AND_MUTES(SettingsRoute.INTERESTS, "follows mutes followed muted your feed choices"),
    YOUR_INTERESTS(SettingsRoute.YOUR_INTERESTS, "learning learned interests less follow mute reset outlets", listOf("learning_v2")),
    READING_AUTO_ADD(SettingsRoute.INTERESTS, "automatic add from your reading learn topics publications auto", listOf("reading_auto_add")),
    WHY_THIS_STORY(SettingsRoute.INTERESTS, "explain explanation why"),
    FRESH_START(SettingsRoute.INTERESTS, "learning forget week start over"),
    RESET_LEARNING(SettingsRoute.INTERESTS, "learning forget clear hidden stories start over keeps follows mutes"),

    // Top strip › Football › Add a team
    STRIP_FOOTBALL(SettingsRoute.TOP_STRIP, "soccer scores live pill football", listOf("strip_football")),
    STRIP_F1(SettingsRoute.TOP_STRIP, "formula 1 f1 race motorsport pill", listOf("strip_f1")),
    STRIP_WEATHER(SettingsRoute.TOP_STRIP, "rain temperature location pill weather", listOf("strip_weather")),
    STRIP_SAVED(SettingsRoute.TOP_STRIP, "bookmarks saved pill", listOf("strip_saved")),
    STRIP_ORDER(SettingsRoute.TOP_STRIP, "pills arrange sort move order soonest first", listOf("strip_order")),
    FOOTBALL_TEAMS(SettingsRoute.FOOTBALL, "soccer club team fixtures scores short name order", listOf("smartspace_football_teams")),
    ADD_TEAM(SettingsRoute.ADD_TEAM, "soccer club team search league browse espn add"),

    // Look › Glass & wallpaper
    COLOURS(SettingsRoute.LOOK, "colours colors accent theme origami material you launcher wallpaper", listOf("pref_colourSource")),
    THEME(SettingsRoute.LOOK, "dark light night mode theme"),
    TEXT_SIZE(SettingsRoute.LOOK, "font larger smaller reading accessibility text size", listOf("text_size")),
    READING_FONT(SettingsRoute.LOOK, "font typeface atkinson hyperlegible dyslexia low vision legible accessibility reading", listOf("reading_font")),
    LINE_SPACING(SettingsRoute.LOOK, "line spacing height leading space between lines accessibility reading", listOf("line_spacing")),
    HIGH_CONTRAST(SettingsRoute.LOOK, "high contrast reading mode bold text low vision accessibility opaque", listOf("high_contrast")),
    LIGHTER_FEED(SettingsRoute.LOOK, "compact no images pictures data saver reading", listOf("lighter_feed")),
    HAPTICS(SettingsRoute.LOOK, "vibration vibrate haptic touch feedback", listOf("haptics")),
    TIME_FORMAT(SettingsRoute.LOOK, "time 12-hour 24-hour clock am pm format units", listOf("time_format")),
    TEMPERATURE_UNIT(SettingsRoute.LOOK, "temperature celsius fahrenheit degrees units weather", listOf("temperature_unit")),
    LANGUAGE(SettingsRoute.LOOK, "language locale translation deutsch français español italiano português nederlands polski english app language"),
    GREETING(SettingsRoute.LOOK, "greeting name contacts permission greet"),
    GLASS_BACKGROUND(SettingsRoute.GLASS, "blur frosted transparency wallpaper glass", listOf("pref_glassBlurEnabled")),
    GLASS_STYLE(SettingsRoute.GLASS, "liquid standard blur glass style", listOf("pref_glassBlurStyle")),
    BACKGROUND_OPACITY(SettingsRoute.GLASS, "opacity background see-through backdrop transparency", listOf("background_opacity")),
    WALLPAPER_ACCESS(SettingsRoute.GLASS, "wallpaper access permission files glass"),
    LIVE_WALLPAPER_CAPTURE(SettingsRoute.GLASS, "shizuku live wallpaper capture glass", listOf("pref_glassLiveWallpaperCapture")),
    LIVE_WALLPAPER_FPS(SettingsRoute.GLASS, "frame rate fps live wallpaper refresh", listOf("pref_glassLiveWallpaperFps")),

    // Launcher › Other launchers
    LAUNCHER_STATUS(SettingsRoute.LAUNCHER, "minus one -1 page origami provider overlay status connected"),
    HOME_APP(SettingsRoute.LAUNCHER, "home app default launcher"),
    LAUNCHER_SETUP(SettingsRoute.LAUNCHER, "set up steps feed provider origami lawnchair"),
    OPEN_FROM_LAUNCHER(SettingsRoute.LAUNCHER, "display over other apps permission blocked overlay"),
    OTHER_LAUNCHERS(SettingsRoute.OTHER_LAUNCHERS, "lawnchair neo aidl bridge one ui pixel launcher"),

    // About & troubleshooting › Updates / Backup & restore
    VERSION(SettingsRoute.ABOUT, "version build about"),
    SOURCE_CODE(SettingsRoute.ABOUT, "github source code about"),
    RUN_SETUP(SettingsRoute.ABOUT, "first run welcome onboarding setup wizard"),
    HEALTH_CHECK(SettingsRoute.ABOUT, "status problems fix health check", listOf("health_card")),
    DEBUG_LOGS(SettingsRoute.ABOUT, "bug report diagnostics troubleshooting logs share"),

    // About › Developer options (hidden, and out of search, until the version is tapped seven times)
    DEVELOPER_OPTIONS(SettingsRoute.DEVELOPER, "developer options debug hide"),
    MOTION_LOG(SettingsRoute.DEVELOPER, "animation transition jitter frame debug motion developer", listOf("settings_motion_debug")),
    COPY_DIAGNOSTICS(SettingsRoute.DEVELOPER, "debug report clipboard diagnostics developer"),
    PICTURE_SOURCE_TEST(SettingsRoute.DEVELOPER, "pictures images sources test developer google publisher"),
    BING_PICTURES(SettingsRoute.DEVELOPER, "bing pictures images news fallback developer"),

    UPDATE_CHANNEL(SettingsRoute.UPDATES, "update channel stable nightly release beta", listOf("update_channel")),
    CHECK_FOR_UPDATES(SettingsRoute.UPDATES, "update download install new build version"),
    WHATS_NEW(SettingsRoute.UPDATES, "release notes changelog changes update"),
    LATEST_RELEASE(SettingsRoute.UPDATES, "github release download nightly latest build"),
    WHATS_NEW_AFTER_UPDATE(SettingsRoute.UPDATES, "release notes changelog after update automatic", listOf("whats_new_enabled")),
    DAILY_UPDATE_CHECK(SettingsRoute.UPDATES, "update daily automatic notification", listOf("auto_check")),
    UPDATE_NOTIFICATIONS(SettingsRoute.UPDATES, "notifications permission allow update"),

    // About › Backup & restore
    BACKUP_EXPORT(SettingsRoute.BACKUP, "backup export save file json settings copy"),
    BACKUP_SAVED_CONTENT(SettingsRoute.BACKUP, "backup saved stories links offline content", listOf("backup_saved_content")),
    BACKUP_IMPORT(SettingsRoute.BACKUP, "restore import backup file json settings new phone"),
}

/**
 * Rows that slide away while they don't apply (DESIGN.md 4.7: hidden, not greyed out, and never
 * offered by search while hidden). Each depends on another setting on the same page; their stored
 * values are kept. Pure Kotlin, unit tested on the JVM (SettingsCatalogTest).
 */
object SettingsShown {
    /** What the conditions read: Top stories, the feed's own glass, the launcher's glass, the live capture. */
    data class State(
        val topStories: Boolean,
        val glassOn: Boolean,
        val launcherGlassOn: Boolean,
        val captureOn: Boolean,
    )

    /** The options hidden in [state]. */
    fun hidden(state: State): Set<SettingsOption> = buildSet {
        // Your feed › Top stories: the card and Top stories in your feed need Top stories on.
        if (!state.topStories) {
            add(SettingsOption.TOP_STORIES_CARD)
            add(SettingsOption.TOP_STORIES_FEED)
        }
        // Look › Glass & wallpaper: style is the feed's own glass; opacity any glass, the launcher's too.
        if (!state.glassOn) add(SettingsOption.GLASS_STYLE)
        if (!state.glassOn && !state.launcherGlassOn) add(SettingsOption.BACKGROUND_OPACITY)
        // The frame rate applies only while the live wallpaper capture is on.
        if (!state.captureOn) add(SettingsOption.LIVE_WALLPAPER_FPS)
    }
}

/**
 * Where each way into the settings from outside lands (docs/SETTINGS.md, "Opening and back"). A
 * page other than [SettingsRoute.HOME] is a deep link: it is the root of the back stack, so back
 * returns to the feed. The health check's fixes open inside the settings with the pages above them
 * ([SettingsStack.push]). Pure Kotlin, unit tested on the JVM.
 */
object SettingsDeepLinks {
    /** The three-dot menu's Settings and the launcher's app preferences. */
    val MENU = SettingsRoute.HOME

    /** Customise and the footer's "Customise feed": what you follow, back returns to the feed. */
    val CUSTOMISE = SettingsRoute.YOUR_FEED

    /** "Why this story? › Your interests". */
    val WHY_THIS_STORY = SettingsRoute.YOUR_INTERESTS

    /**
     * A story's "Mute words…" (the story's names offered as chips): Muted words on their own, as
     * before it moved under Your feed › Muted; back returns to the feed.
     */
    val MUTE_WORDS = SettingsRoute.MUTED_WORDS

    /** The strip's Saved pill. */
    val SAVED_PILL = SettingsRoute.SAVED

    /** The update notification (opens on Updates and downloads and installs the new build). */
    val UPDATE_NOTIFICATION = SettingsRoute.UPDATES

    /** Health check: the launcher isn't showing the feed (Set up). */
    val FIX_LAUNCHER = SettingsRoute.LAUNCHER

    /** Health check: glass needs the live wallpaper capture and Shizuku isn't running. */
    val FIX_LIVE_CAPTURE = SettingsRoute.GLASS

    /** Health check: the football pill has no teams (Pick teams). */
    val FIX_FOOTBALL_TEAMS = SettingsRoute.ADD_TEAM
}
