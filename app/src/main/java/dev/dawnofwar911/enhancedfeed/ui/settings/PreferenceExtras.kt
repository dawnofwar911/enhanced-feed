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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.ui.rememberFeedHaptics
import kotlinx.coroutines.delay

/*
 * The controls the reorganised settings add to Origami's set (PreferenceComponents.kt,
 * PreferenceControls.kt): the pill main switch at the top of a detail page (Origami's / Android
 * Settings' "Use ..." header), segmented buttons for short choices, radio rows on the page, and the
 * highlight a search result leaves on its row.
 */

/**
 * The main switch at the top of a detail page: a 28 dp pill, primary container when on. The whole
 * pill is one switch for accessibility (role Switch, its label read with the state).
 */
@Composable
fun MainSwitchPreference(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberFeedHaptics()
    val container by animateColorAsState(
        if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        label = "main switch",
    )
    Surface(
        color = container,
        contentColor = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.padding(horizontal = 16.dp).fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .toggleable(value = checked, enabled = enabled, role = Role.Switch) {
                    haptics.toggle(it)
                    onCheckedChange(it)
                }
                .heightIn(min = 72.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Text(text = label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(end = 16.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                thumbContent = {
                    Icon(
                        imageVector = if (checked) Icons.Filled.Check else Icons.Filled.Close,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        }
    }
}

/** A short choice as segmented buttons under the row's title (Text size, Glass style). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SegmentedPreference(
    label: String,
    entries: List<ListPreferenceEntry<T>>,
    value: T,
    onValueChange: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: String? = null,
) {
    val haptics = rememberFeedHaptics()
    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        enabled = enabled,
        description = {
            // Title, then the summary (any number of lines), then the buttons at full width below it.
            Column(Modifier.fillMaxWidth()) {
                if (description != null) Text(text = description)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
                    entries.forEachIndexed { index, entry ->
                        SegmentedButton(
                            selected = entry.value == value,
                            onClick = {
                                haptics.tap()
                                onValueChange(entry.value)
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = entries.size),
                            enabled = enabled && entry.enabled,
                            // Up to two lines at large font sizes on the narrow cover screen (Phone / 12-hour / 24-hour).
                            label = {
                                Text(text = entry.label, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            },
                        )
                    }
                }
            }
        },
    )
}

/** One choice of a radio group shown on the page (Look › Colours); read as a radio button. */
@Composable
fun RadioPreference(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        contentModifier = Modifier.semantics {
            role = Role.RadioButton
            this.selected = selected
        },
        enabled = enabled,
        description = description?.let { { Text(text = it) } },
        startWidget = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        onClick = onClick,
    )
}

/** A navigation row with an icon and the page's current values (two lines at most). */
@Composable
fun PagePreference(
    label: String,
    summary: String?,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        enabled = enabled,
        description = summary?.let { { Text(text = it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        startWidget = { PreferenceIcon(icon) },
        onClick = onClick,
    )
}

/**
 * The row a search result opened ([SettingsHighlight]): once the page has arrived it is scrolled
 * into view and flashes twice in the primary colour, then the highlight is cleared.
 */
object SettingsHighlight {
    var target: SettingsOption? by mutableStateOf(null)
        private set

    /** When [target] was set; a highlight whose row hasn't appeared within [MAX_AGE_NS] is dropped. */
    private var setAt = 0L

    /** A search result for [option] is opening its page. */
    fun show(option: SettingsOption?) {
        setAt = System.nanoTime()
        target = option
    }

    /** [option] is the highlight still waiting for its row (the row may be hidden on its page). */
    fun isPending(option: SettingsOption): Boolean = target == option && System.nanoTime() - setAt < MAX_AGE_NS

    fun clear(option: SettingsOption) {
        if (target == option) target = null
    }

    private const val MAX_AGE_NS = 3_000_000_000L
}

/** Marks a row as [option]'s, so a search result for it scrolls to it and highlights it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.searchTarget(option: SettingsOption): Modifier {
    if (!SettingsHighlight.isPending(option)) return this
    val requester = remember { BringIntoViewRequester() }
    val flash = remember { Animatable(0f) }
    val colour = MaterialTheme.colorScheme.primary
    LaunchedEffect(option) {
        // After the page's shared-axis arrival, so the row isn't moving.
        delay(SettingsFrames.SHARED_AXIS_MS.toLong())
        runCatching { requester.bringIntoView() }
        repeat(2) {
            flash.animateTo(0.22f, tween(durationMillis = 220))
            flash.animateTo(0f, tween(durationMillis = 480))
        }
        SettingsHighlight.clear(option)
    }
    return this
        .bringIntoViewRequester(requester)
        .drawWithContent {
            drawContent()
            drawRect(colour.copy(alpha = flash.value))
        }
}
