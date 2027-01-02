/*
 * Copyright (c) 2021-2024, Lawnchair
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

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.dawnofwar911.enhancedfeed.R
import kotlinx.coroutines.launch

/*
 * The rest of Origami's preference controls (lawnchair/ui/preferences/components), with its
 * spacing, shapes, colours and type: PreferenceLayout (a scrolling column of groups 8 dp apart),
 * PreferenceGroup (rows joined into one rounded card with Material's segmented gap, a heading above
 * and an optional description below), PreferenceCategory (the settings home's rows: a 24 dp icon in
 * a 32 dp box, a description, the open category highlighted on two panes), ClickablePreference,
 * ListPreference (a bottom sheet of radio rows) and PreferenceSearchScaffold (the pill search bar).
 * Enhanced Glance's settings use the same set, so the two apps' settings look alike.
 */

/** Origami's PreferenceLayout: [PreferenceScaffold] around a scrolling column of groups. */
@Composable
fun PreferenceLayout(
    label: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backArrowVisible: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    PreferenceScaffold(label = label, onBack = onBack, modifier = modifier, backArrowVisible = backArrowVisible, actions = actions) { padding ->
        val nav = WindowInsets.navigationBars.asPaddingValues()
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(top = 8.dp, bottom = nav.calculateBottomPadding() + 16.dp),
            content = content,
        )
    }
}

/** Origami's PreferenceGroup: a heading, the rows as one rounded card, then an optional description. */
@Composable
fun PreferenceGroup(
    modifier: Modifier = Modifier,
    heading: String? = null,
    description: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier) {
        PreferenceGroupHeading(heading)
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .clip(MaterialTheme.shapes.large),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            content = content,
        )
        PreferenceGroupDescription(description)
    }
}

@Composable
fun PreferenceGroupDescription(description: String?, modifier: Modifier = Modifier) {
    if (description == null) return
    Row(modifier = modifier.padding(start = 32.dp, end = 32.dp, top = 16.dp)) {
        Text(text = description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Origami's PreferenceCategory: a settings home row that opens a category. */
@Composable
fun PreferenceCategory(
    label: String,
    icon: ImageVector,
    onNavigate: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    description: String? = null,
) {
    PreferenceTemplate(
        title = { Text(text = label, color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
        modifier = modifier.background(if (isSelected) MaterialTheme.colorScheme.surfaceColorAtElevation(4.dp) else Color.Transparent),
        description = description?.let { { Text(text = it, maxLines = 2) } },
        startWidget = { PreferenceIcon(icon) },
        onClick = onNavigate,
    )
}

/** The 24 dp icon in a 32 dp box that Origami's category rows (and EF's other rows) start with. */
@Composable
fun PreferenceIcon(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(32.dp)) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = tint)
    }
}

/** Origami's ClickablePreference: a title, an optional subtitle, and an optional leading icon. */
@Composable
fun ClickablePreference(
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    endWidget: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        enabled = enabled,
        description = subtitle?.let { { Text(text = it) } },
        startWidget = icon?.let { { PreferenceIcon(it) } },
        endWidget = endWidget,
        onClick = onClick,
    )
}

class ListPreferenceEntry<T>(
    val value: T,
    val label: String,
    val description: String? = null,
    val enabled: Boolean = true,
)

/** Origami's ListPreference: the current choice as the description; a bottom sheet of radio rows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ListPreference(
    entries: List<ListPreferenceEntry<T>>,
    value: T,
    onValueChange: (T) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: String? = null,
    icon: ImageVector? = null,
) {
    var open by remember { mutableStateOf(false) }
    val current = description ?: entries.firstOrNull { it.value == value }?.label
    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        enabled = enabled,
        description = current?.let { { Text(text = it) } },
        startWidget = icon?.let { { PreferenceIcon(it) } },
        onClick = if (enabled) {
            { open = true }
        } else {
            null
        },
    )
    if (open) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        fun close() {
            scope.launch { sheet.hide() }.invokeOnCompletion { open = false }
        }
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp),
            )
            entries.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(start = 56.dp, end = 16.dp))
                PreferenceTemplate(
                    enabled = item.enabled,
                    title = { Text(item.label) },
                    description = item.description?.let { { Text(it) } },
                    startWidget = { RadioButton(selected = item.value == value, onClick = null, enabled = item.enabled) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent, disabledContainerColor = Color.Transparent),
                    onClick = {
                        if (item.enabled) {
                            onValueChange(item.value)
                            close()
                        }
                    },
                )
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
                // Cancel is a text button (DESIGN.md 4.4); picking a row is the confirm.
                TextButton(onClick = { close() }) { Text(stringResource(android.R.string.cancel)) }
            }
        }
    }
}

/** Origami's PreferenceSearchScaffold: the pill search bar (back, field, clear) above the results. */
@Composable
fun PreferenceSearchScaffold(
    value: String,
    onValueChange: (String) -> Unit,
    onBack: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = { SearchBar(value, onValueChange, onBack, placeholder) },
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(value: String, onValueChange: (String) -> Unit, onBack: () -> Unit, placeholder: String) {
    val focus = remember { FocusRequester() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .zIndex(1f)
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .padding(vertical = 8.dp)
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(56.dp)
            .background(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = CircleShape),
    ) {
        Box(Modifier.padding(horizontal = 4.dp)) {
            FilledTonalIconButton(
                onClick = onBack,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.feed_back))
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            val textColor = MaterialTheme.colorScheme.onSurfaceVariant
            val style: TextStyle = LocalTextStyle.current.merge(TextStyle(color = textColor))
            val interaction = remember { MutableInteractionSource() }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = style,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    OutlinedTextFieldDefaults.DecorationBox(
                        value = value,
                        innerTextField = inner,
                        enabled = true,
                        singleLine = true,
                        visualTransformation = VisualTransformation.None,
                        interactionSource = interaction,
                        placeholder = { Text(placeholder) },
                        colors = OutlinedTextFieldDefaults.colors(),
                        contentPadding = PaddingValues(4.dp),
                        container = {},
                    )
                },
            )
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
            Crossfade(value.isNotEmpty(), label = "clear") { show ->
                if (show) {
                    FilledTonalIconButton(
                        onClick = { onValueChange("") },
                        modifier = Modifier.padding(horizontal = 4.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.settings_search_clear))
                    }
                }
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** A semi-bold label for small inline headings inside a card (chip groups). */
@Composable
fun InlineHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

