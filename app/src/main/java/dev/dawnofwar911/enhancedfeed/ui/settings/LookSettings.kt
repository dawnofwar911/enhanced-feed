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
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import dev.dawnofwar911.enhancedfeed.feed.TextSize
import dev.dawnofwar911.enhancedfeed.overlay.HostGlass
import dev.dawnofwar911.enhancedfeed.ui.FeedDarkness
import dev.dawnofwar911.enhancedfeed.ui.rememberColourPref
import dev.dawnofwar911.enhancedfeed.ui.theme.ColourChoice
import dev.dawnofwar911.enhancedfeed.ui.theme.ColourSource
import dev.dawnofwar911.enhancedfeed.ui.theme.rememberColourState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Settings > Look: the glass background and its style (Origami's Glass & blur, which lived in the
 * launcher's own settings), the backdrop's transparency, what the wallpaper needs for glass, light
 * and dark, and the greeting. A launcher that sends its own glass (host glass) overrides the glass
 * settings key by key while the feed is its -1 page; the page says so.
 */
@Composable
fun LookSettings(navigator: SettingsNavigator) {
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
    val dark = FeedDarkness.resolve(systemDark, host?.dark, host?.enabled ?: glassOn, host?.tint)

    var contactsTick by remember { mutableIntStateOf(0) }
    val contacts = remember(resumes, contactsTick) {
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsTick++ }

    PreferenceLayout(label = stringResource(R.string.fold_feed_look_heading), onBack = navigator.back) {
        if (host != null) {
            WarningPreference(
                text = stringResource(R.string.feed_glass_follows_launcher),
                info = true,
                modifier = Modifier.padding(horizontal = 16.dp).clip(MaterialTheme.shapes.large),
            )
        }

        ColoursGroup()

        PreferenceGroup(heading = stringResource(R.string.settings_look_background)) {
            SwitchPreference(
                checked = glassOn,
                onCheckedChange = { on -> scope.launch { prefs.glassBlurEnabled.set(on) } },
                label = stringResource(R.string.feed_glass_background),
                description = stringResource(R.string.feed_glass_background_description),
            )
            ExpandAndShrink(visible = glassOn) {
                ListPreference(
                    entries = listOf(
                        ListPreferenceEntry(FeedPrefs.GLASS_STYLE_STANDARD, stringResource(R.string.settings_glass_style_standard)),
                        ListPreferenceEntry(
                            FeedPrefs.GLASS_STYLE_LIQUID,
                            stringResource(R.string.settings_glass_style_liquid),
                            stringResource(R.string.settings_glass_style_liquid_description),
                        ),
                    ),
                    value = if (glassStyle == FeedPrefs.GLASS_STYLE_LIQUID) FeedPrefs.GLASS_STYLE_LIQUID else FeedPrefs.GLASS_STYLE_STANDARD,
                    onValueChange = { v -> scope.launch { prefs.glassBlurStyle.set(v) } },
                    label = stringResource(R.string.settings_glass_style),
                )
            }
            ExpandAndShrink(visible = glassOn || host?.enabled == true) {
                if (hostOpacity != null) {
                    PreferenceTemplate(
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
                    )
                }
            }
        }

        // What glass needs from the wallpaper (Origami's GlassWallpaperGroup), only while something is missing.
        if (glassOn || host?.enabled == true) GlassWallpaperGroup(prefs, resumes)

        ReadingComfortGroup(store)

        PreferenceGroup(heading = stringResource(R.string.settings_look_theme)) {
            PreferenceTemplate(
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
            PreferenceTemplate(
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
 * Reading comfort: the size of card titles and summaries, the lighter feed (no pictures, compact
 * cards: less data and less to look at) and touch feedback on switches, pills and chips.
 */
@Composable
private fun ReadingComfortGroup(store: FeedStore) {
    val textSize by store.textSize.collectAsState()
    val light by store.lighterFeed.collectAsState()
    val haptics by store.haptics.collectAsState()
    PreferenceGroup(heading = stringResource(R.string.settings_reading_comfort)) {
        ListPreference(
            entries = listOf(
                ListPreferenceEntry(TextSize.SMALL, stringResource(R.string.settings_text_size_small)),
                ListPreferenceEntry(TextSize.DEFAULT, stringResource(R.string.settings_text_size_default)),
                ListPreferenceEntry(TextSize.LARGE, stringResource(R.string.settings_text_size_large)),
            ),
            value = textSize,
            onValueChange = { store.setTextSize(it) },
            label = stringResource(R.string.settings_text_size),
            icon = Icons.Rounded.FormatSize,
        )
        SwitchPreference(
            checked = light,
            onCheckedChange = { store.setLighterFeed(it) },
            label = stringResource(R.string.settings_lighter_feed),
            description = stringResource(R.string.settings_lighter_feed_description),
        )
        SwitchPreference(
            checked = haptics,
            onCheckedChange = { store.setHaptics(it) },
            label = stringResource(R.string.settings_haptics),
            description = stringResource(R.string.settings_haptics_description),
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
                        )
                        ExpandAndShrink(visible = captureOn) {
                            FrameRateRow(fps) { scope.launch { prefs.glassLiveWallpaperFps.set(it) } }
                        }
                    }
                }
            }
        }
    }
}

/** Origami's live wallpaper frame rate list: match the display, or one of its refresh rates. */
@Composable
private fun FrameRateRow(value: Int, onChange: (Int) -> Unit) {
    val context = LocalContext.current
    val choices = remember { listOf(0) + LiveWallpaperCapture.frameRateChoices(context) }
    var open by remember { mutableStateOf(false) }
    @Composable
    fun label(fps: Int) = if (fps == 0) stringResource(R.string.glass_live_wallpaper_fps_display) else stringResource(R.string.glass_live_wallpaper_fps_value, fps)
    PreferenceTemplate(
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
 * Look › Colours: System (the default) or the launcher's. Shown only while Origami is the default home
 * app (re-checked on every resume and on Origami's colour broadcast); otherwise hidden and System is
 * used, with the stored choice kept so it comes back with Origami.
 */
@Composable
private fun ColoursGroup() {
    val context = LocalContext.current
    val prefs = remember { FeedPrefs.get(context) }
    val scope = rememberCoroutineScope()
    val pref = rememberColourPref()
    val state = rememberColourState(pref)
    if (state.choice == ColourChoice.SYSTEM_HIDDEN) return
    PreferenceGroup(heading = stringResource(R.string.settings_group_colours)) {
        ListPreference(
            entries = listOf(
                ListPreferenceEntry(ColourSource.SYSTEM, stringResource(R.string.settings_colours_system)),
                ListPreferenceEntry(ColourSource.LAUNCHER, stringResource(R.string.settings_colours_launcher)),
            ),
            value = if (pref == ColourSource.LAUNCHER) ColourSource.LAUNCHER else ColourSource.SYSTEM,
            onValueChange = { v -> scope.launch { prefs.colourSource.set(v) } },
            label = stringResource(R.string.settings_colours),
            description = when (state.choice) {
                ColourChoice.LAUNCHER -> stringResource(R.string.settings_colours_launcher) + "\n" +
                    stringResource(R.string.settings_colours_launcher_on)
                ColourChoice.LAUNCHER_UNAVAILABLE -> stringResource(R.string.settings_colours_launcher) + "\n" +
                    stringResource(R.string.settings_colours_launcher_unavailable)
                else -> stringResource(R.string.settings_colours_system) + "\n" +
                    stringResource(R.string.settings_colours_system_on)
            },
        )
    }
}
