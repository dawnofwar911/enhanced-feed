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
 *
 * SegmentedPreference's look is adapted from Origami's OrigamiSegmentedRow,
 * lawnchair/src/app/lawnchair/ui/preferences/components/controls/OrigamiChoiceRows.kt
 * (https://github.com/dawnofwar911/origami, Copyright (C) 2026 dawnofwar911, Apache 2.0).
 */
package dev.dawnofwar911.enhancedfeed.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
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

/**
 * A short choice (two or three, each short) as connected buttons under the row's title: Origami's
 * segmented style (origami-core DESIGN.md 4.2; drift D1 settled on it). The chosen button is filled
 * with the accent and keeps its check (D2); the others sit on surfaceContainerHighest. The grey
 * description, if any, goes under the buttons. Each button reads as a radio button with its
 * selected state, inside one selectable group.
 *
 * The look is copied from Origami's `OrigamiSegmentedRow`
 * (lawnchair/src/app/lawnchair/ui/preferences/components/controls/OrigamiChoiceRows.kt,
 * github.com/dawnofwar911/origami, Apache 2.0), with EF's haptics in place of the launcher's MSDL.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    // Labels never truncate: measure each at the current width and font scale, and when one wouldn't
    // fit its button (with room for the check), show the list-choice row instead (title + value,
    // opens the choice sheet), with the grey line after the value.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge
        val density = LocalDensity.current
        val fits = with(density) {
            SegmentedFit.fits(
                labelWidthsPx = entries.map { measurer.measure(it.label, style, maxLines = 1, softWrap = false).size.width },
                rowWidthPx = (maxWidth - SegmentedFit.ROW_PADDING).roundToPx(),
                gapPx = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx(),
                reservedPx = (SegmentedFit.BUTTON_PADDING * 2 + SegmentedFit.CHECK_ROOM).roundToPx(),
            )
        }
        if (fits) {
            SegmentedButtonsRow(label, entries, value, onValueChange, modifier, enabled, description)
        } else {
            val current = entries.firstOrNull { it.value == value }?.label
            ListPreference(
                entries = entries,
                value = value,
                onValueChange = onValueChange,
                label = label,
                modifier = modifier,
                enabled = enabled,
                description = listOfNotNull(current, description).joinToString(" · ").ifEmpty { null },
            )
        }
    }
}

/**
 * Whether segmented buttons fit without cutting a label (pure, JVM-tested in SegmentedFitTest):
 * the row splits into equal buttons, and each label needs its width plus [reservedPx] (the button's
 * side padding and the selected check, reserved for every button so picking one never reflows).
 */
object SegmentedFit {
    /** The row's own side padding (Material list item: 16 dp each side) plus a little slack. */
    val ROW_PADDING = 36.dp

    /** Each button's side padding (set on the buttons, so the measurement matches). */
    val BUTTON_PADDING = 12.dp

    /** The selected button's check and its gap. */
    val CHECK_ROOM = 24.dp

    fun fits(labelWidthsPx: List<Int>, rowWidthPx: Int, gapPx: Int, reservedPx: Int): Boolean {
        if (labelWidthsPx.isEmpty()) return true
        val n = labelWidthsPx.size
        val button = (rowWidthPx - gapPx * (n - 1)) / n
        return labelWidthsPx.all { it + reservedPx <= button }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> SegmentedButtonsRow(
    label: String,
    entries: List<ListPreferenceEntry<T>>,
    value: T,
    onValueChange: (T) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    description: String?,
) {
    val haptics = rememberFeedHaptics()
    val colors = MaterialTheme.colorScheme
    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        enabled = enabled,
        description = {
            Column {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .padding(top = 10.dp, bottom = 4.dp),
                ) {
                    entries.forEachIndexed { index, entry ->
                        val checked = entry.value == value
                        ToggleButton(
                            checked = checked,
                            onCheckedChange = {
                                if (!checked) {
                                    haptics.tap()
                                    onValueChange(entry.value)
                                }
                            },
                            enabled = enabled && entry.enabled,
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            colors = ToggleButtonDefaults.colors(
                                containerColor = colors.surfaceContainerHighest,
                                contentColor = colors.onSurface,
                                checkedContainerColor = colors.primary,
                                checkedContentColor = colors.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = SegmentedFit.BUTTON_PADDING),
                            modifier = Modifier
                                // A single choice: announced as a radio button and its selection,
                                // not as a checkbox (outer semantics win over the button's own).
                                .semantics {
                                    role = Role.RadioButton
                                    selected = checked
                                }
                                .weight(1f)
                                .height(40.dp),
                        ) {
                            if (checked) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (description != null) {
                    Text(text = description, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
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
