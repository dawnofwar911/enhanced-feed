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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedImages
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether Developer options are shown: hidden until the version in About & troubleshooting is
 * tapped seven times ([VersionTaps]), then a row in Troubleshooting until turned off on the page.
 * Kept in its own small preferences file, on this phone only.
 */
internal object DeveloperOptions {
    private const val PREFS = "developer_options"
    private const val KEY_SHOWN = "shown"
    private var state: MutableStateFlow<Boolean>? = null

    fun shown(context: Context): StateFlow<Boolean> = synchronized(this) {
        state ?: MutableStateFlow(prefs(context).getBoolean(KEY_SHOWN, false)).also { state = it }
    }

    fun set(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOWN, on).apply()
        (shown(context) as MutableStateFlow).value = on
    }

    /**
     * The one message on screen for the version taps. Android queues every Toast and shows each
     * for its full time, so separate toasts for fast taps fall behind ("3 taps away" still showing
     * after the last tap). Each new message cancels the one before, so it always says the current count.
     */
    private var toast: Toast? = null
    private var toastAt = Long.MIN_VALUE

    /** A tap on the version: counts towards showing Developer options, with Android's hints. */
    fun versionTapped(context: Context, taps: VersionTaps) {
        val now = SystemClock.elapsedRealtime()
        if (shown(context).value) {
            // Taps straight after unlocking (or on "already enabled") leave the message on screen
            // alone rather than stacking another one behind it.
            if (toastAt != Long.MIN_VALUE && now - toastAt in 0..MESSAGE_MS) return
            show(context, context.getString(R.string.developer_options_already), now)
            return
        }
        val left = taps.tap(now)
        when {
            left == 0 -> {
                set(context, true)
                show(context, context.getString(R.string.developer_options_shown), now)
            }
            VersionTaps.hint(left) -> show(
                context,
                context.resources.getQuantityString(R.plurals.developer_options_taps_left, left, left),
                now,
            )
        }
    }

    private fun show(context: Context, text: String, now: Long) {
        toast?.cancel()
        toast = Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).also { it.show() }
        toastAt = now
    }

    /** About how long a short Toast stays on screen. */
    private const val MESSAGE_MS = 2_000L

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * About & troubleshooting › Developer options: tools for working on the app rather than using it,
 * hidden until the version is tapped seven times. Picture sources (the test and the Bing News
 * switch) and the switch that hides this page again.
 */
@Composable
fun DeveloperSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    PreferenceLayout(label = stringResource(R.string.developer_options), onBack = navigator.back) {
        PictureSourcesGroup()
        PreferenceGroup {
            SwitchPreference(
                checked = true,
                onCheckedChange = { on ->
                    if (!on) {
                        DeveloperOptions.set(context, false)
                        navigator.back()
                    }
                },
                label = stringResource(R.string.developer_options_show),
                description = stringResource(R.string.developer_options_show_description),
                modifier = Modifier.searchTarget(SettingsOption.DEVELOPER_OPTIONS),
            )
        }
    }
}

/**
 * Developer options › Picture sources: the test that tries every way of finding a story's picture
 * once from this phone (FeedImages.testSources), and the Bing News switch (on by default; Bing is
 * only asked when a story's own page refuses the app or has no picture).
 */
@Composable
private fun PictureSourcesGroup() {
    val context = LocalContext.current
    val test by FeedImages.sourceTest.collectAsState()
    val bing by remember { FeedImages.bingSetting(context) }.collectAsState()
    var showResult by remember { mutableStateOf(false) }
    var wasRunning by remember { mutableStateOf(test.running) }
    // The test finished while this page was open: its table opens by itself.
    LaunchedEffect(test.running) {
        if (wasRunning && !test.running) {
            wasRunning = false
            if (test.lines.isNotEmpty()) showResult = true
        }
    }
    PreferenceGroup(
        heading = stringResource(R.string.picture_sources_heading),
        description = stringResource(R.string.picture_sources_note),
    ) {
        ClickablePreference(
            label = stringResource(R.string.picture_sources_test),
            subtitle = if (test.running) {
                stringResource(R.string.picture_sources_test_running, test.done, test.total)
            } else {
                stringResource(R.string.picture_sources_test_description)
            },
            icon = Icons.Rounded.Image,
            modifier = Modifier.searchTarget(SettingsOption.PICTURE_SOURCE_TEST),
            enabled = !test.running,
            onClick = {
                wasRunning = true
                val candidates = FeedRepository.get(context).state.value.items.map { it.lead }
                FeedImages.startSourceTest(context, candidates)
            },
        )
        if (!test.running && test.lines.isNotEmpty()) {
            ClickablePreference(
                label = stringResource(R.string.picture_sources_last_result),
                subtitle = test.lines.getOrNull(1)?.trim(),
                onClick = { showResult = true },
            )
        }
        SwitchPreference(
            checked = bing,
            onCheckedChange = { FeedImages.setBing(context, it) },
            label = stringResource(R.string.picture_sources_bing),
            description = stringResource(R.string.picture_sources_bing_description),
            modifier = Modifier.searchTarget(SettingsOption.BING_PICTURES),
        )
    }
    if (showResult) {
        val text = test.lines.joinToString("\n")
        AlertDialog(
            onDismissRequest = { showResult = false },
            title = { Text(stringResource(R.string.picture_sources_test)) },
            text = {
                Text(
                    text = text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("Enhanced Feed picture source test", text))
                    Toast.makeText(context, R.string.picture_sources_copied, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.picture_sources_copy)) }
            },
            dismissButton = { TextButton(onClick = { showResult = false }) { Text(stringResource(R.string.picture_sources_close)) } },
        )
    }
}

