/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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
import android.content.Intent
import android.app.LocaleManager
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import android.text.format.DateFormat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.text.util.LocalePreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.blur.FoldScreenWallpapers
import dev.dawnofwar911.enhancedfeed.blur.LiveWallpaperCapture
import dev.dawnofwar911.enhancedfeed.blur.hasCompositorBlur
import dev.dawnofwar911.enhancedfeed.blur.hasWallpaperAccess
import dev.dawnofwar911.enhancedfeed.blur.isLiveWallpaper
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.LineSpacing
import dev.dawnofwar911.enhancedfeed.feed.ReadingFont
import dev.dawnofwar911.enhancedfeed.feed.StoryTranslator
import dev.dawnofwar911.enhancedfeed.feed.TemperatureUnit
import dev.dawnofwar911.enhancedfeed.feed.TextSize
import dev.dawnofwar911.enhancedfeed.feed.TimeFormat
import dev.dawnofwar911.enhancedfeed.feed.Units
import dev.dawnofwar911.enhancedfeed.overlay.HostGlass
import dev.dawnofwar911.enhancedfeed.ui.FeedDarkness
import dev.dawnofwar911.enhancedfeed.ui.rememberColourPref
import dev.dawnofwar911.enhancedfeed.ui.theme.ColourChoice
import dev.dawnofwar911.enhancedfeed.ui.theme.ColourSource
import dev.dawnofwar911.enhancedfeed.ui.theme.rememberColourState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Settings > Look: Colours (only while Origami is home), light and dark, the background (Glass &
 * wallpaper, its own page), reading and touch (text size, the lighter feed, vibrate on taps), units
 * and formats (time, temperature) and the greeting.
 */
@Composable
fun LookSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val prefs = remember { FeedPrefs.get(context) }
    val glassOn by prefs.glassBlurEnabled.flow.collectAsState(initial = remember { prefs.glassBlurEnabled.getBlocking() })
    val glassStyle by prefs.glassBlurStyle.flow.collectAsState(initial = remember { prefs.glassBlurStyle.getBlocking() })
    val host by HostGlass.active.collectAsState()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val opacitySetting by store.backgroundOpacity.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val dark = FeedDarkness.resolve(systemDark, host?.dark, host?.enabled ?: glassOn, host?.tint)
    val percent = if (opacitySetting < 0) {
        if (systemDark) FeedStore.DEFAULT_OPACITY_DARK else FeedStore.DEFAULT_OPACITY_LIGHT
    } else {
        opacitySetting
    }
    val liquid = glassStyle == FeedPrefs.GLASS_STYLE_LIQUID
    val glassSummary = when {
        host != null -> stringResource(R.string.settings_look_summary_host) +
            if (liquid) " · " + stringResource(R.string.settings_glass_style_liquid).lowercase() else ""
        !glassOn -> stringResource(R.string.settings_look_summary_solid)
        liquid -> stringResource(R.string.settings_look_summary_liquid, percent)
        else -> stringResource(R.string.settings_look_summary_glass, percent)
    }

    var contactsTick by remember { mutableIntStateOf(0) }
    val contacts = remember(resumes, contactsTick) {
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsTick++ }

    PreferenceLayout(label = stringResource(R.string.fold_feed_look_heading), onBack = navigator.back) {
        ColoursGroup()

        PreferenceGroup {
            PreferenceTemplate(
                modifier = Modifier.searchTarget(SettingsOption.THEME),
                title = { Text(stringResource(R.string.settings_theme)) },
                description = {
                    Text(
                        stringResource(
                            if (host?.dark != null) R.string.settings_theme_follows_launcher else R.string.settings_theme_follows_system,
                            stringResource(if (dark) R.string.settings_theme_dark else R.string.settings_theme_light),
                        ),
                    )
                },
                startWidget = { PreferenceIcon(if (dark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode) },
            )
        }

        PreferenceGroup(heading = stringResource(R.string.settings_look_background)) {
            PagePreference(
                label = stringResource(R.string.settings_glass_wallpaper),
                summary = glassSummary,
                icon = Icons.Rounded.BlurOn,
                onClick = { navigator.open(SettingsRoute.GLASS) },
            )
        }

        ReadingTouchGroup(store)

        UnitsGroup(store)

        LanguageGroup(resumes)

        PreferenceGroup(heading = stringResource(R.string.settings_greeting)) {
            PreferenceTemplate(
                modifier = Modifier.searchTarget(SettingsOption.GREETING),
                title = { Text(stringResource(R.string.feed_allow_contacts)) },
                description = {
                    Text(stringResource(if (contacts) R.string.settings_permission_allowed else R.string.feed_allow_contacts_description))
                },
                startWidget = { PreferenceIcon(Icons.Rounded.Person) },
                enabled = !contacts,
                onClick = { askContacts.launch(Manifest.permission.READ_CONTACTS) },
            )
        }
    }
}

/**
 * Look › Glass & wallpaper: the glass background (Origami's Glass & blur, which lived in the
 * launcher's own settings) as the page's main switch, its style and the backdrop's opacity, and what
 * the wallpaper needs for glass (only while something is missing). A launcher that sends its own
 * glass (host glass) overrides these key by key while the feed is its -1 page; the page says so.
 */
@Composable
fun GlassSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val prefs = remember { FeedPrefs.get(context) }
    val scope = rememberCoroutineScope()
    val glassOn by prefs.glassBlurEnabled.flow.collectAsState(initial = remember { prefs.glassBlurEnabled.getBlocking() })
    val glassStyle by prefs.glassBlurStyle.flow.collectAsState(initial = remember { prefs.glassBlurStyle.getBlocking() })
    val host by HostGlass.active.collectAsState()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val opacitySetting by store.backgroundOpacity.collectAsState()
    val systemDark = isSystemInDarkTheme()
    // -1 means "the default for the theme", shown as that default until the slider is moved.
    val opacityValue = if (opacitySetting < 0) {
        if (systemDark) FeedStore.DEFAULT_OPACITY_DARK else FeedStore.DEFAULT_OPACITY_LIGHT
    } else {
        opacitySetting
    }
    val hostOpacity = host?.opacity
    val glassShown = glassOn || host?.enabled == true
    val liquid = glassStyle == FeedPrefs.GLASS_STYLE_LIQUID

    PreferenceLayout(label = stringResource(R.string.settings_glass_wallpaper), onBack = navigator.back) {
        if (host != null) {
            WarningPreference(
                text = stringResource(R.string.feed_glass_follows_launcher),
                info = true,
                modifier = Modifier.padding(horizontal = 16.dp).clip(MaterialTheme.shapes.large),
            )
        }

        MainSwitchPreference(
            checked = glassOn,
            onCheckedChange = { on -> scope.launch { prefs.glassBlurEnabled.set(on) } },
            label = stringResource(R.string.feed_glass_background),
            modifier = Modifier.searchTarget(SettingsOption.GLASS_BACKGROUND),
        )

        // The options apply only while glass is on (or the launcher's glass is): shown, but disabled when off.
        PreferenceGroup(heading = stringResource(R.string.settings_glass_heading)) {
            SegmentedPreference(
                label = stringResource(R.string.settings_glass_style),
                entries = listOf(
                    ListPreferenceEntry(FeedPrefs.GLASS_STYLE_STANDARD, stringResource(R.string.settings_glass_style_standard)),
                    ListPreferenceEntry(FeedPrefs.GLASS_STYLE_LIQUID, stringResource(R.string.settings_glass_style_liquid)),
                ),
                value = if (liquid) FeedPrefs.GLASS_STYLE_LIQUID else FeedPrefs.GLASS_STYLE_STANDARD,
                onValueChange = { v -> scope.launch { prefs.glassBlurStyle.set(v) } },
                enabled = glassOn,
                description = if (liquid) stringResource(R.string.settings_glass_style_liquid_description) else null,
                modifier = Modifier.searchTarget(SettingsOption.GLASS_STYLE),
            )
            if (hostOpacity != null) {
                PreferenceTemplate(
                    modifier = Modifier.searchTarget(SettingsOption.BACKGROUND_OPACITY),
                    title = { Text(stringResource(R.string.fold_feed_background_opacity)) },
                    description = { Text(stringResource(R.string.settings_opacity_host, (hostOpacity * 100).roundToInt())) },
                    enabled = false,
                )
            } else {
                SliderPreference(
                    label = stringResource(R.string.fold_feed_background_opacity),
                    value = opacityValue,
                    onValueChangeFinished = { store.setBackgroundOpacity(it) },
                    valueRange = FeedStore.MIN_OPACITY..FeedStore.MAX_OPACITY,
                    step = 1,
                    showUnit = "%",
                    enabled = glassShown,
                    modifier = Modifier.searchTarget(SettingsOption.BACKGROUND_OPACITY),
                )
            }
        }

        // What glass needs from the wallpaper (Origami's GlassWallpaperGroup), only while something is missing.
        if (glassShown) GlassWallpaperGroup(prefs, resumes)
    }
}

/**
 * Reading & touch: the size, font and line spacing of card titles and summaries, high contrast
 * (full-strength text on solid cards), the lighter feed (no pictures, compact
 * cards: less data and less to look at) and touch feedback on switches, pills and chips.
 */
@Composable
private fun ReadingTouchGroup(store: FeedStore) {
    val textSize by store.textSize.collectAsState()
    val reading by store.reading.collectAsState()
    val translateMobileData by store.translateMobileData.collectAsState()
    val scope = rememberCoroutineScope()
    var downloadedLanguages by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { downloadedLanguages = StoryTranslator.downloadedCount() }
    val light by store.lighterFeed.collectAsState()
    val haptics by store.haptics.collectAsState()
    PreferenceGroup(heading = stringResource(R.string.settings_reading_touch)) {
        SegmentedPreference(
            label = stringResource(R.string.settings_text_size),
            entries = listOf(
                ListPreferenceEntry(TextSize.SMALL, stringResource(R.string.settings_text_size_small)),
                ListPreferenceEntry(TextSize.DEFAULT, stringResource(R.string.settings_text_size_default)),
                ListPreferenceEntry(TextSize.LARGE, stringResource(R.string.settings_text_size_large)),
            ),
            value = textSize,
            onValueChange = { store.setTextSize(it) },
            modifier = Modifier.searchTarget(SettingsOption.TEXT_SIZE),
        )
        SegmentedPreference(
            label = stringResource(R.string.settings_reading_font),
            description = stringResource(R.string.settings_reading_font_description),
            entries = listOf(
                ListPreferenceEntry(ReadingFont.DEFAULT, stringResource(R.string.settings_reading_font_default)),
                ListPreferenceEntry(ReadingFont.ATKINSON, stringResource(R.string.settings_reading_font_atkinson)),
            ),
            value = reading.font,
            onValueChange = { store.setReadingFont(it) },
            modifier = Modifier.searchTarget(SettingsOption.READING_FONT),
        )
        SegmentedPreference(
            label = stringResource(R.string.settings_line_spacing),
            entries = listOf(
                ListPreferenceEntry(LineSpacing.DEFAULT, stringResource(R.string.settings_line_spacing_default)),
                ListPreferenceEntry(LineSpacing.RELAXED, stringResource(R.string.settings_line_spacing_relaxed)),
                ListPreferenceEntry(LineSpacing.LOOSE, stringResource(R.string.settings_line_spacing_loose)),
            ),
            value = reading.spacing,
            onValueChange = { store.setLineSpacing(it) },
            modifier = Modifier.searchTarget(SettingsOption.LINE_SPACING),
        )
        SwitchPreference(
            checked = reading.highContrast,
            onCheckedChange = { store.setHighContrast(it) },
            label = stringResource(R.string.settings_high_contrast),
            description = stringResource(R.string.settings_high_contrast_description),
            icon = Icons.Rounded.Contrast,
            modifier = Modifier.searchTarget(SettingsOption.HIGH_CONTRAST),
        )
        // A story's "Translate" (on-device ML Kit): where its language downloads may come from, and
        // a way to free their space.
        SwitchPreference(
            checked = translateMobileData,
            onCheckedChange = { store.setTranslateMobileData(it) },
            label = stringResource(R.string.translate_mobile_data),
            description = stringResource(R.string.translate_mobile_data_description),
            icon = Icons.Rounded.Translate,
            modifier = Modifier.searchTarget(SettingsOption.TRANSLATE_MOBILE_DATA),
        )
        ClickablePreference(
            label = stringResource(R.string.translate_remove),
            subtitle = if (downloadedLanguages > 0) {
                pluralStringResource(R.plurals.translate_downloaded, downloadedLanguages, downloadedLanguages)
            } else {
                stringResource(R.string.translate_none_downloaded)
            },
            icon = Icons.Rounded.DeleteSweep,
            enabled = downloadedLanguages > 0,
            modifier = Modifier.searchTarget(SettingsOption.TRANSLATE_REMOVE),
            onClick = {
                scope.launch {
                    StoryTranslator.removeDownloaded()
                    downloadedLanguages = StoryTranslator.downloadedCount()
                }
            },
        )
        SwitchPreference(
            checked = light,
            onCheckedChange = { store.setLighterFeed(it) },
            label = stringResource(R.string.settings_lighter_feed),
            description = stringResource(R.string.settings_lighter_feed_description),
            icon = Icons.Rounded.DataSaverOn,
            modifier = Modifier.searchTarget(SettingsOption.LIGHTER_FEED),
        )
        SwitchPreference(
            checked = haptics,
            onCheckedChange = { store.setHaptics(it) },
            label = stringResource(R.string.settings_haptics),
            icon = Icons.Rounded.Vibration,
            modifier = Modifier.searchTarget(SettingsOption.HAPTICS),
        )
    }
}

/**
 * Language: the app's own language, set in Android's per-app language screen (Android 13+), which
 * lists the locales in res/xml/locales_config.xml. The summary names the language picked there, or
 * the phone's language when none is. Older Android versions follow the phone's language only.
 */
@Composable
private fun LanguageGroup(resumes: Int) {
    val context = LocalContext.current
    val perApp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val picked = remember(resumes) {
        if (perApp) {
            runCatching { context.getSystemService(LocaleManager::class.java)?.applicationLocales?.get(0) }.getOrNull()
        } else {
            null
        }
    }
    val current = LocalConfiguration.current.locales[0]
    val summary = when {
        !perApp -> stringResource(R.string.settings_language_old_android)
        picked != null -> picked.getDisplayName(picked).replaceFirstChar { it.titlecase(picked) }
        else -> stringResource(R.string.settings_language_system, current.getDisplayName(current).replaceFirstChar { it.titlecase(current) })
    }
    PreferenceGroup {
        ClickablePreference(
            label = stringResource(R.string.settings_language),
            subtitle = summary,
            icon = Icons.Rounded.Language,
            enabled = perApp,
            modifier = Modifier.searchTarget(SettingsOption.LANGUAGE),
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    }
                }
            },
        )
    }
}

/**
 * Units & formats: times (the strip's kick-off, session and rain times) and temperatures (the weather
 * pill and the header). "Phone" follows the phone's setting, and says what it is now.
 */
@Composable
private fun UnitsGroup(store: FeedStore) {
    val context = LocalContext.current
    val units by store.units.collectAsState()
    val resumes by FeedSettingsActivity.resumes.collectAsState()
    val phone24 = remember(resumes) { DateFormat.is24HourFormat(context) }
    val phoneTemp = remember(resumes) { Units.resolve(TemperatureUnit.PHONE, LocalePreferences.getTemperatureUnit()) }
    PreferenceGroup(heading = stringResource(R.string.settings_units)) {
        SegmentedPreference(
            label = stringResource(R.string.settings_time_format),
            description = stringResource(
                R.string.settings_units_phone_now,
                stringResource(if (phone24) R.string.settings_time_24 else R.string.settings_time_12),
            ),
            entries = listOf(
                ListPreferenceEntry(TimeFormat.PHONE, stringResource(R.string.settings_units_phone)),
                ListPreferenceEntry(TimeFormat.H12, stringResource(R.string.settings_time_12)),
                ListPreferenceEntry(TimeFormat.H24, stringResource(R.string.settings_time_24)),
            ),
            value = units.time,
            onValueChange = { store.setTimeFormat(it) },
            modifier = Modifier.searchTarget(SettingsOption.TIME_FORMAT),
        )
        SegmentedPreference(
            label = stringResource(R.string.settings_temperature),
            description = stringResource(
                R.string.settings_units_phone_now,
                stringResource(if (phoneTemp == TemperatureUnit.FAHRENHEIT) R.string.settings_temperature_f else R.string.settings_temperature_c),
            ),
            entries = listOf(
                ListPreferenceEntry(TemperatureUnit.PHONE, stringResource(R.string.settings_units_phone)),
                ListPreferenceEntry(TemperatureUnit.CELSIUS, stringResource(R.string.settings_temperature_c)),
                ListPreferenceEntry(TemperatureUnit.FAHRENHEIT, stringResource(R.string.settings_temperature_f)),
            ),
            value = units.temperature,
            onValueChange = { store.setTemperatureUnit(it) },
            modifier = Modifier.searchTarget(SettingsOption.TEMPERATURE_UNIT),
        )
    }
}

/**
 * What glass needs from the wallpaper, shown only while something is missing (Origami's
 * GlassWallpaperGroup): a static wallpaper needs wallpaper access for the feed's own blurred copy,
 * a live one the Shizuku capture. Without compositor blur the copy is the only blur; with it, the
 * copy still lets the feed on a launcher's -1 page blur only the wallpaper.
 */
@Composable
private fun GlassWallpaperGroup(prefs: FeedPrefs, tick: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val noWindowBlur = remember(tick) { !hasCompositorBlur(context) }
    val access = remember(tick) { hasWallpaperAccess(context) }
    val liveWallpaper = remember(tick) { isLiveWallpaper(context, refresh = true) }
    val shizukuRunning = remember(tick) { LiveWallpaperCapture.isShizukuRunning() }
    val thisScreen = remember { FoldScreenWallpapers.screenOf(context) }
    val other = if (thisScreen == FoldScreenWallpapers.Screen.INNER) FoldScreenWallpapers.Screen.COVER else FoldScreenWallpapers.Screen.INNER
    val otherScreenLive = remember(tick) { FoldScreenWallpapers.wasLive(context, other) == true }
    val captureOn by prefs.glassLiveWallpaperCapture.flow.collectAsState(initial = remember { prefs.glassLiveWallpaperCapture.getBlocking() })
    val fps by prefs.glassLiveWallpaperFps.flow.collectAsState(initial = remember { prefs.glassLiveWallpaperFps.getBlocking() })

    val showCapture = liveWallpaper || otherScreenLive
    val otherScreenOnly = otherScreenLive && !liveWallpaper
    val showAccess = !access && !liveWallpaper
    Column {
        ExpandAndShrink(visible = showCapture || showAccess) {
            Column {
                PreferenceGroupHeading(stringResource(R.string.feed_wallpaper_heading))
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp).clip(MaterialTheme.shapes.large),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    if (showAccess) {
                        PreferenceTemplate(
                            modifier = Modifier.searchTarget(SettingsOption.WALLPAPER_ACCESS),
                            title = { Text(stringResource(R.string.glass_wallpaper_access_label)) },
                            description = {
                                Text(stringResource(if (noWindowBlur) R.string.glass_wallpaper_access_required_description else R.string.glass_wallpaper_only_description))
                            },
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")),
                                    )
                                }.onFailure {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                                }
                            },
                        )
                    }
                    if (showCapture) {
                        ExpandAndShrink(visible = !captureOn) {
                            WarningPreference(
                                text = stringResource(
                                    when {
                                        !otherScreenOnly -> R.string.glass_live_wallpaper_unsupported
                                        other == FoldScreenWallpapers.Screen.INNER -> R.string.glass_live_wallpaper_other_screen_inner
                                        else -> R.string.glass_live_wallpaper_other_screen_cover
                                    },
                                ),
                            )
                        }
                        ExpandAndShrink(visible = captureOn && !shizukuRunning) {
                            WarningPreference(text = stringResource(R.string.glass_live_wallpaper_shizuku_stopped))
                        }
                        SwitchPreference(
                            checked = captureOn,
                            onCheckedChange = { checked ->
                                when {
                                    !checked -> {
                                        scope.launch { prefs.glassLiveWallpaperCapture.set(false) }
                                        LiveWallpaperCapture.disconnect()
                                    }
                                    LiveWallpaperCapture.hasPermission() -> scope.launch { prefs.glassLiveWallpaperCapture.set(true) }
                                    // The result turns the setting on.
                                    else -> LiveWallpaperCapture.requestPermission(context)
                                }
                            },
                            label = stringResource(R.string.glass_live_wallpaper_capture_label),
                            description = stringResource(
                                if (shizukuRunning || captureOn) R.string.glass_live_wallpaper_capture_description else R.string.glass_live_wallpaper_capture_no_shizuku,
                            ),
                            enabled = shizukuRunning || captureOn,
                            modifier = Modifier.searchTarget(SettingsOption.LIVE_WALLPAPER_CAPTURE),
                        )
                        ExpandAndShrink(visible = captureOn) {
                            FrameRateRow(fps, Modifier.searchTarget(SettingsOption.LIVE_WALLPAPER_FPS)) {
                                scope.launch { prefs.glassLiveWallpaperFps.set(it) }
                            }
                        }
                    }
                }
                PreferenceGroupDescription(stringResource(R.string.settings_wallpaper_note))
            }
        }
    }
}

/** Origami's live wallpaper frame rate list: match the display, or one of its refresh rates. */
@Composable
private fun FrameRateRow(value: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    val context = LocalContext.current
    val choices = remember { listOf(0) + LiveWallpaperCapture.frameRateChoices(context) }
    var open by remember { mutableStateOf(false) }
    @Composable
    fun label(fps: Int) = if (fps == 0) stringResource(R.string.glass_live_wallpaper_fps_display) else stringResource(R.string.glass_live_wallpaper_fps_value, fps)
    PreferenceTemplate(
        modifier = modifier,
        title = { Text(stringResource(R.string.glass_live_wallpaper_fps_label)) },
        description = { Text(label(value)) },
        endWidget = {
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                choices.forEach { fps ->
                    DropdownMenuItem(text = { Text(label(fps)) }, onClick = {
                        open = false
                        onChange(fps)
                    })
                }
            }
        },
        onClick = { open = true },
    )
}

/**
 * Look › Colours: System (the default) or the launcher's, as a radio group on the page. Shown only
 * while Origami is the default home app (re-checked on every resume and on Origami's colour
 * broadcast); otherwise hidden and System is used, with the stored choice kept so it comes back with
 * Origami. An Origami that doesn't publish its colours yet leaves the app on System, silently.
 */
@Composable
private fun ColoursGroup() {
    val context = LocalContext.current
    val prefs = remember { FeedPrefs.get(context) }
    val scope = rememberCoroutineScope()
    val pref = rememberColourPref()
    val state = rememberColourState(pref)
    if (state.choice == ColourChoice.SYSTEM_HIDDEN) return
    val launcher = pref == ColourSource.LAUNCHER
    PreferenceGroup(
        heading = stringResource(R.string.settings_group_colours),
        modifier = Modifier.selectableGroup().searchTarget(SettingsOption.COLOURS),
    ) {
        RadioPreference(
            selected = !launcher,
            onClick = { scope.launch { prefs.colourSource.set(ColourSource.SYSTEM) } },
            label = stringResource(R.string.settings_colours_system),
            description = stringResource(R.string.settings_colours_system_summary),
        )
        RadioPreference(
            selected = launcher,
            onClick = { scope.launch { prefs.colourSource.set(ColourSource.LAUNCHER) } },
            label = stringResource(R.string.settings_colours_launcher),
        )
    }
}
