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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItemDefaults
import dev.dawnofwar911.enhancedfeed.blur.FoldScreenWallpapers
import dev.dawnofwar911.enhancedfeed.blur.LiveWallpaperCapture
import dev.dawnofwar911.enhancedfeed.blur.hasCompositorBlur
import dev.dawnofwar911.enhancedfeed.blur.hasWallpaperAccess
import dev.dawnofwar911.enhancedfeed.blur.isLiveWallpaper
import dev.dawnofwar911.enhancedfeed.feed.FeedDebugReport
import dev.dawnofwar911.enhancedfeed.overlay.HostGlass
import dev.dawnofwar911.enhancedfeed.feed.FeedDefaults
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedParser
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedSource
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Settings for the feed (ported from Origami's feed settings). Topics (Google News searches, with suggestions),
 * every source with an on/off switch, adding any RSS/Atom feed by URL (fetched and parsed first,
 * so only a real feed is added), removing your own sources, the top strip, and the on-device
 * learning (muted publishers, reset).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedSettingsScreen(
    onBack: () -> Unit,
    onFootballTeams: () -> Unit,
    onInterests: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context) }
    val sources by store.sources.collectAsState()
    val interests by store.interests.collectAsState()
    val strip by store.strip.collectAsState()
    val prefs = remember { FeedPrefs.get(context) }
    val glassOn by prefs.glassBlurEnabled.flow.collectAsState(initial = prefs.glassBlurEnabled.default)
    val glassStyle by prefs.glassBlurStyle.flow.collectAsState(initial = prefs.glassBlurStyle.default)
    val scope = rememberCoroutineScope()
    val hostGlass by HostGlass.active.collectAsState()
    // Re-read on every resume: access and permissions are granted in the system's own screens.
    val resumeTick by dev.dawnofwar911.enhancedfeed.FeedSettingsActivity.resumes.collectAsState()
    val wallpaperTick = resumeTick
    val overlayAllowed = remember(resumeTick) { Settings.canDrawOverlays(context) }

    var topic by rememberSaveable { mutableStateOf("") }
    var feedUrl by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var feedMessage by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    val topicSources = sources.filter { it.kind == FeedSource.Kind.GOOGLE_NEWS }
    val feedSources = sources.filter { it.kind == FeedSource.Kind.RSS }
    val muted = remember(interests) { store.mutedPublishers() }
    // -1 means "the default for the theme", shown as that default until the slider is moved.
    val opacitySetting by store.backgroundOpacity.collectAsState()
    val dark = isSystemInDarkTheme()
    val opacityValue = if (opacitySetting < 0) {
        if (dark) FeedStore.DEFAULT_OPACITY_DARK else FeedStore.DEFAULT_OPACITY_LIGHT
    } else {
        opacitySetting
    }

    // Origami ran inside the launcher, which already held location and contacts access; here the
    // app asks for them from settings, only when the user taps the row.
    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var permissionsTick by remember { mutableIntStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        permissionsTick++
        if (ok) FeedRepository.get(context).refreshStrip()
    }
    val locationGranted = remember(permissionsTick, resumeTick) { granted(Manifest.permission.ACCESS_COARSE_LOCATION) }
    val contactsGranted = remember(permissionsTick, resumeTick) { granted(Manifest.permission.READ_CONTACTS) }

    fun addTopic(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        store.addSource(FeedSource.googleNews(q))
        topic = ""
    }

    fun addFeed() {
        var url = feedUrl.trim()
        if (url.isEmpty() || checking) return
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
        checking = true
        feedMessage = null
        scope.launch {
            feedMessage = try {
                val parsed = FeedRepository.validate(context, url)
                val title = parsed.title?.takeIf { it.isNotBlank() } ?: FeedParser.host(url) ?: url
                val added = store.addSource(
                    FeedSource.rss(url = url, title = title, topic = title, siteUrl = parsed.siteUrl ?: url),
                )
                if (added) {
                    feedUrl = ""
                    context.getString(R.string.fold_feed_added, title)
                } else {
                    context.getString(R.string.fold_feed_already_added)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.getString(R.string.fold_feed_not_a_feed)
            }
            checking = false
        }
    }

    PreferenceScaffold(
        label = stringResource(id = R.string.enhanced_feed_settings_title),
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        PreferenceLazyColumn(padding) {
            // ---- Topics ----
            item {
                PreferenceGroupItem {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.fold_feed_topics_heading), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.fold_feed_topics_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val chosen = topicSources.filter { it.enabled }.mapNotNull { it.query?.lowercase() }.toSet()
                            (FeedDefaults.PRESET_TOPICS + topicSources.mapNotNull { it.query })
                                .distinctBy { it.lowercase() }
                                .forEach { preset ->
                                    val on = preset.lowercase() in chosen
                                    FilterChip(
                                        selected = on,
                                        onClick = {
                                            val existing = topicSources.firstOrNull { it.query.equals(preset, ignoreCase = true) }
                                            if (existing != null) store.setEnabled(existing.id, !on) else addTopic(preset)
                                        },
                                        label = { Text(preset) },
                                        leadingIcon = if (on) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                        } else {
                                            null
                                        },
                                    )
                                }
                        }
                        OutlinedTextField(
                            value = topic,
                            onValueChange = { topic = it.take(80) },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            singleLine = true,
                            label = { Text(stringResource(R.string.fold_feed_add_topic)) },
                            placeholder = { Text(stringResource(R.string.fold_feed_add_topic_hint)) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                IconButton(onClick = { addTopic(topic) }, enabled = topic.isNotBlank()) {
                                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.fold_feed_add))
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { addTopic(topic) }),
                        )
                    }
                }
            }

            // ---- Sources ----
            preferenceGroupItems(
                items = topicSources + feedSources,
                isFirstChild = false,
                heading = { context.getString(R.string.fold_feed_sources_heading) },
                key = { _, s -> "source-${s.id}" },
            ) { _, source ->
                SourceRow(
                    source = source,
                    onToggle = { store.setEnabled(source.id, it) },
                    onRemove = { store.removeSource(source.id) },
                )
            }

            item {
                PreferenceGroupItem(modifier = Modifier.padding(top = 8.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        OutlinedTextField(
                            value = feedUrl,
                            onValueChange = {
                                feedUrl = it.take(500)
                                feedMessage = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text(stringResource(R.string.fold_feed_add_feed)) },
                            placeholder = { Text(stringResource(R.string.fold_feed_add_feed_hint)) },
                            trailingIcon = {
                                if (checking) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                } else {
                                    IconButton(onClick = { addFeed() }, enabled = feedUrl.isNotBlank()) {
                                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.fold_feed_add))
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { addFeed() }),
                        )
                        val message = if (checking) stringResource(R.string.fold_feed_checking) else feedMessage
                        if (message != null) {
                            Text(
                                message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                            )
                        }
                    }
                }
            }

            // ---- Top strip ----
            preferenceGroupItems(
                count = 4,
                isFirstChild = false,
                heading = { context.getString(R.string.fold_feed_strip_heading) },
            ) { index ->
                when (index) {
                    0 -> SwitchRow(stringResource(R.string.fold_feed_strip_football), strip.football) { store.saveStrip(strip.copy(football = it)) }
                    1 -> PreferenceTemplate(
                        title = { Text(stringResource(R.string.fold_feed_football_teams)) },
                        onClick = onFootballTeams,
                    )
                    2 -> SwitchRow(stringResource(R.string.fold_feed_strip_f1), strip.f1) { store.saveStrip(strip.copy(f1 = it)) }
                    else -> SwitchRow(stringResource(R.string.fold_feed_strip_weather), strip.weather) { store.saveStrip(strip.copy(weather = it)) }
                }
            }

            // ---- Look ----
            // Origami's Glass & blur switch and style lived in the launcher's own settings; the
            // standalone app keeps them here, next to the backdrop opacity. A launcher that sends
            // its own glass (host glass) overrides them while the feed is its -1 page.
            val lookRows = buildList {
                if (hostGlass != null) add("host")
                add("glass")
                if (glassOn) add("liquid")
                add("opacity")
            }
            preferenceGroupItems(
                items = lookRows,
                isFirstChild = false,
                heading = { context.getString(R.string.fold_feed_look_heading) },
                key = { _, row -> "look-$row" },
            ) { _, row ->
                when (row) {
                    "host" -> WarningPreference(text = stringResource(R.string.feed_glass_follows_launcher), info = true)
                    "glass" -> SwitchPreference(
                        checked = glassOn,
                        onCheckedChange = { on -> scope.launch { prefs.glassBlurEnabled.set(on) } },
                        label = stringResource(R.string.feed_glass_background),
                        description = stringResource(R.string.feed_glass_background_description),
                    )
                    "liquid" -> SwitchPreference(
                        checked = glassStyle == FeedPrefs.GLASS_STYLE_LIQUID,
                        onCheckedChange = { on ->
                            scope.launch { prefs.glassBlurStyle.set(if (on) FeedPrefs.GLASS_STYLE_LIQUID else FeedPrefs.GLASS_STYLE_STANDARD) }
                        },
                        label = stringResource(R.string.feed_liquid_glass),
                    )
                    else -> SliderPreference(
                        label = stringResource(R.string.fold_feed_background_opacity),
                        value = opacityValue,
                        onValueChangeFinished = { store.setBackgroundOpacity(it) },
                        valueRange = FeedStore.MIN_OPACITY..FeedStore.MAX_OPACITY,
                        step = 1,
                        showUnit = "%",
                    )
                }
            }

            // ---- Wallpaper (Origami's GlassWallpaperGroup, shown only while something is missing) ----
            if (glassOn || hostGlass?.enabled == true) {
                item(key = "wallpaper") { GlassWallpaperGroup(prefs, wallpaperTick) }
            }

            // ---- Launcher (-1 page) ----
            if (!overlayAllowed) {
                preferenceGroupItems(
                    count = 1,
                    isFirstChild = false,
                    heading = { context.getString(R.string.feed_launcher_heading) },
                ) {
                    PreferenceTemplate(
                        title = { Text(stringResource(R.string.feed_open_from_launcher_label)) },
                        description = { Text(stringResource(R.string.feed_open_from_launcher_description)) },
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                                )
                            }
                        },
                    )
                }
            }

            // ---- Permissions (only what is still missing) ----
            val missing = listOfNotNull(
                Manifest.permission.ACCESS_COARSE_LOCATION.takeIf { !locationGranted },
                Manifest.permission.READ_CONTACTS.takeIf { !contactsGranted },
            )
            if (missing.isNotEmpty()) {
                preferenceGroupItems(
                    items = missing,
                    isFirstChild = false,
                    heading = { context.getString(R.string.feed_permissions_heading) },
                    key = { _, p -> "perm-$p" },
                ) { _, permission ->
                    val location = permission == Manifest.permission.ACCESS_COARSE_LOCATION
                    PreferenceTemplate(
                        title = { Text(stringResource(if (location) R.string.feed_allow_location else R.string.feed_allow_contacts)) },
                        description = { Text(stringResource(if (location) R.string.feed_allow_location_description else R.string.feed_allow_contacts_description)) },
                        onClick = { permissionLauncher.launch(permission) },
                    )
                }
            }

            // ---- Learning ----
            preferenceGroupItems(
                count = muted.size + 2,
                isFirstChild = false,
                heading = { context.getString(R.string.fold_feed_learning_heading) },
            ) { index ->
                if (index == 0) {
                    PreferenceTemplate(
                        title = { Text(stringResource(R.string.feed_your_interests)) },
                        description = { Text(stringResource(R.string.feed_your_interests_description)) },
                        onClick = onInterests,
                    )
                } else if (index - 1 < muted.size) {
                    val publisher = muted[index - 1]
                    PreferenceTemplate(
                        title = { Text(publisher) },
                        description = { Text(stringResource(R.string.fold_feed_muted_publishers)) },
                        endWidget = {
                            TextButton(onClick = { store.unmute(FeedStore.publisherKey(publisher)) }) {
                                Text(stringResource(R.string.fold_feed_unmute))
                            }
                        },
                    )
                } else {
                    PreferenceTemplate(
                        title = { Text(stringResource(R.string.fold_feed_reset_learning)) },
                        description = { Text(stringResource(R.string.fold_feed_learning_description)) },
                        onClick = { confirmReset = true },
                    )
                }
            }

            // ---- About ----
            preferenceGroupItems(
                count = 2,
                isFirstChild = false,
                heading = { context.getString(R.string.feed_about_heading) },
            ) { index ->
                if (index == 0) {
                    PreferenceTemplate(
                        title = { Text(stringResource(R.string.feed_copy_diagnostics)) },
                        onClick = {
                            scope.launch {
                                val text = withContext(Dispatchers.IO) { FeedDiagnostics.statusText(context) }
                                context.getSystemService(ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText("Enhanced Feed diagnostics", text))
                                Toast.makeText(context, R.string.feed_diagnostics_copied, Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                } else {
                    PreferenceTemplate(
                        title = { Text(stringResource(R.string.feed_share_debug_logs)) },
                        description = { Text(stringResource(R.string.feed_share_debug_logs_description)) },
                        onClick = { scope.launch { FeedDebugReport.share(context) } },
                    )
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            text = { Text(stringResource(R.string.fold_feed_reset_learning_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    store.resetLearning()
                    confirmReset = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SourceRow(source: FeedSource, onToggle: (Boolean) -> Unit, onRemove: () -> Unit) {
    val favicon = remember(source.siteUrl, source.url) { FeedParser.faviconUrl(source.siteUrl ?: source.url) }
    PreferenceTemplate(
        title = { Text(source.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = {
            Text(
                if (source.kind == FeedSource.Kind.GOOGLE_NEWS) {
                    stringResource(R.string.fold_feed_google_news_topic, source.query ?: source.title)
                } else {
                    FeedParser.host(source.url) ?: source.url
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        startWidget = {
            if (favicon != null) {
                AsyncImage(model = favicon, contentDescription = null, modifier = Modifier.size(24.dp).clip(CircleShape))
            }
        },
        endWidget = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!source.builtIn) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.fold_feed_remove))
                    }
                }
                Switch(checked = source.enabled, onCheckedChange = onToggle)
            }
        },
        onClick = { onToggle(!source.enabled) },
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    SwitchPreference(checked = checked, onCheckedChange = onChange, label = label)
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
    val captureOn by prefs.glassLiveWallpaperCapture.flow.collectAsState(initial = prefs.glassLiveWallpaperCapture.getBlocking())
    val fps by prefs.glassLiveWallpaperFps.flow.collectAsState(initial = prefs.glassLiveWallpaperFps.getBlocking())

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
