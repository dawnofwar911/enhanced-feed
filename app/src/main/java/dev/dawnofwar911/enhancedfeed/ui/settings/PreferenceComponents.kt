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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.ui.rememberFeedHaptics
import kotlin.math.roundToInt

/*
 * Origami's preference layout components (PreferenceScaffold + TopBar, PreferenceLazyColumn,
 * preferenceGroupItems / PreferenceGroupItem / PreferenceGroupHeading, PreferenceTemplate on
 * Material's SegmentedListItem, SwitchPreference, SliderPreference, WarningPreference,
 * ExpandAndShrink), with the same spacing, shapes, colours and type styles, and the same call
 * shapes so the feed settings screens port across unchanged. The rest of Origami's controls
 * (PreferenceLayout, PreferenceGroup, PreferenceCategory, ListPreference, the search bar) are in
 * PreferenceControls.kt. The launcher-only parts (haptics through MSDL, per-screen selector) are
 * left out.
 */

/**
 * Origami's LocalIsExpandedScreen: set by the settings root while it shows two panes. Unset, a
 * screen is expanded when it is 840 dp wide or more and at least 480 dp tall (Origami's width
 * class Expanded with height class Medium or Expanded): the unfolded inner screen of a Fold.
 */
val LocalIsExpandedScreen = compositionLocalOf<Boolean?> { null }

@Composable
fun isExpandedScreen(): Boolean {
    LocalIsExpandedScreen.current?.let { return it }
    val c = LocalConfiguration.current
    return c.screenWidthDp >= 840 && c.screenHeightDp >= 480
}

/** A settings page with Origami's top bar: large and collapsing, pinned on expanded screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreferenceScaffold(
    label: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backArrowVisible: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val expanded = isExpandedScreen()
    val scroll = if (expanded) TopAppBarDefaults.pinnedScrollBehavior() else TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val back = @Composable {
        Box(Modifier.padding(horizontal = 4.dp)) {
            FilledTonalIconButton(
                onClick = onBack,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.feed_back))
            }
        }
    }
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            if (expanded) {
                TopAppBar(
                    title = { Text(label, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() }) },
                    navigationIcon = { if (backArrowVisible) back() },
                    actions = { Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { actions() } },
                    scrollBehavior = scroll,
                    colors = TopAppBarDefaults.topAppBarColors().copy(scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                )
            } else {
                LargeTopAppBar(
                    title = { Text(label, fontWeight = FontWeight.Medium, modifier = Modifier.semantics { heading() }) },
                    navigationIcon = { if (backArrowVisible) back() },
                    actions = { Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { actions() } },
                    scrollBehavior = scroll,
                    colors = TopAppBarDefaults.topAppBarColors().copy(scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) { content(padding) }
        }
    }
}

@Composable
fun PreferenceLazyColumn(padding: PaddingValues, content: LazyListScope.() -> Unit) {
    val nav = WindowInsets.navigationBars.asPaddingValues()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = padding.calculateTopPadding(),
            bottom = nav.calculateBottomPadding() + 16.dp,
        ),
        content = content,
    )
}

/** Origami's group heading: 48 dp tall, 32 dp in, titleSmall semi-bold in the primary colour. */
@Composable
fun PreferenceGroupHeading(heading: String?, modifier: Modifier = Modifier) {
    if (heading != null) {
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = modifier.height(48.dp).padding(horizontal = 32.dp).fillMaxWidth(),
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { this.heading() },
            )
        }
    } else {
        Spacer(modifier = modifier.requiredHeight(8.dp))
    }
}

/**
 * One piece of a group: 16 dp in from the sides, 16 dp corners on the group's outer ends only
 * ([cutTop] / [cutBottom] square the joins).
 */
@Composable
fun PreferenceGroupItem(
    modifier: Modifier = Modifier,
    cutTop: Boolean = false,
    cutBottom: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shape = remember(cutTop, cutBottom) {
        val top = if (cutTop) 0.dp else 16.dp
        val bottom = if (cutBottom) 0.dp else 16.dp
        RoundedCornerShape(top, top, bottom, bottom)
    }
    Surface(modifier = modifier.padding(horizontal = 16.dp), shape = shape) { content() }
}

/** A heading, then [count] rows joined into one group with 3 dp surface-coloured dividers. */
fun LazyListScope.preferenceGroupItems(
    count: Int,
    isFirstChild: Boolean,
    showDividers: Boolean = true,
    heading: (@Composable () -> String)? = null,
    key: ((index: Int) -> Any)? = null,
    itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
) {
    item {
        if (!isFirstChild) Spacer(modifier = Modifier.requiredHeight(8.dp))
        PreferenceGroupHeading(heading?.let { it() })
    }
    items(count, key) {
        PreferenceGroupItem(cutTop = it > 0, cutBottom = it < count - 1) {
            Column {
                if (showDividers && it > 0) {
                    HorizontalDivider(thickness = 3.dp, color = MaterialTheme.colorScheme.surface)
                }
                itemContent(it)
            }
        }
    }
}

/** [preferenceGroupItems] over a list. */
fun <T> LazyListScope.preferenceGroupItems(
    items: List<T>,
    isFirstChild: Boolean,
    showDividers: Boolean = true,
    heading: (@Composable () -> String)? = null,
    key: ((index: Int, item: T) -> Any)? = null,
    itemContent: @Composable LazyItemScope.(index: Int, item: T) -> Unit,
) {
    preferenceGroupItems(
        count = items.size,
        isFirstChild = isFirstChild,
        showDividers = showDividers,
        heading = heading,
        key = if (key != null) { index: Int -> key(index, items[index]) } else null,
    ) { itemContent(it, items[it]) }
}

/** Origami's row: Material's SegmentedListItem, titleMedium title and bodyMedium description. */
@Composable
fun PreferenceTemplate(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    enabled: Boolean = true,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    description: (@Composable () -> Unit)? = null,
    startWidget: (@Composable () -> Unit)? = null,
    endWidget: (@Composable () -> Unit)? = null,
    shapes: ListItemShapes = ListItemDefaults.shapes(),
    onClick: (() -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ),
    interactionSource: MutableInteractionSource? = null,
) {
    val titleContent = @Composable { ProvideTitleTextStyle { title() } }
    val descriptionContent = description?.let { @Composable { ProvideDescriptionTextStyle { it() } } }
    Column(modifier) {
        if (onClick == null) {
            SegmentedListItem(
                content = titleContent,
                shapes = shapes,
                modifier = contentModifier,
                enabled = enabled,
                leadingContent = startWidget,
                trailingContent = endWidget,
                supportingContent = descriptionContent,
                verticalAlignment = verticalAlignment,
                colors = colors,
            )
        } else {
            SegmentedListItem(
                onClick = onClick,
                content = titleContent,
                shapes = shapes,
                modifier = contentModifier,
                enabled = enabled,
                leadingContent = startWidget,
                trailingContent = endWidget,
                supportingContent = descriptionContent,
                verticalAlignment = verticalAlignment,
                colors = colors,
                interactionSource = interactionSource,
            )
        }
    }
}

@Composable
fun ProvideTitleTextStyle(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleMedium, content = content)
}

@Composable
fun ProvideDescriptionTextStyle(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium, content = content)
}

/** Origami's SwitchPreference: a check/close thumb; a divider before it when the row opens more. */
@Composable
fun SwitchPreference(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    icon: ImageVector? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberFeedHaptics()
    PreferenceTemplate(
        title = { Text(text = label) },
        modifier = modifier,
        enabled = enabled,
        description = description?.let { { Text(text = it) } },
        startWidget = icon?.let { { PreferenceIcon(it) } },
        endWidget = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onClick != null) VerticalDivider(modifier = Modifier.height(32.dp))
                PreferenceSwitch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    modifier = Modifier.padding(start = if (onClick != null) 12.dp else 0.dp),
                    enabled = enabled,
                    interactionSource = interactionSource,
                )
            }
        },
        onClick = {
            if (onClick != null) {
                onClick()
            } else {
                haptics.toggle(!checked)
                onCheckedChange(!checked)
            }
        },
        interactionSource = interactionSource,
    )
}

/** Origami's switch: a check or close icon in the thumb. For rows that aren't a [SwitchPreference]. */
@Composable
fun PreferenceSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val haptics = rememberFeedHaptics()
    Switch(
        modifier = modifier.height(24.dp),
        checked = checked,
        onCheckedChange = {
            haptics.toggle(it)
            onCheckedChange(it)
        },
        enabled = enabled,
        interactionSource = interactionSource,
        thumbContent = {
            Icon(
                imageVector = if (checked) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
    )
}

/** Origami's SliderPreference: label and value on one line, the slider as the description. */
@Composable
fun SliderPreference(
    label: String,
    value: Int,
    onValueChangeFinished: (Int) -> Unit,
    valueRange: IntRange,
    step: Int,
    modifier: Modifier = Modifier,
    showUnit: String = "",
    enabled: Boolean = true,
) {
    var sliderValue by remember { mutableFloatStateOf(value.toFloat()) }
    LaunchedEffect(value) { sliderValue = value.toFloat() }
    val start = valueRange.first.toFloat()
    val end = valueRange.last.toFloat()
    PreferenceTemplate(
        title = {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = label, modifier = Modifier.weight(1f).padding(end = 8.dp))
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                    LocalTextStyle provides MaterialTheme.typography.bodyLarge,
                ) {
                    val snapped = start + ((sliderValue - start) / step).roundToInt() * step
                    Text(text = snapped.roundToInt().toString() + " $showUnit", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        modifier = modifier,
        description = {
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { onValueChangeFinished(sliderValue.roundToInt()) },
                valueRange = start..end,
                steps = if (step <= 0) 0 else ((end - start) / step).toInt() - 1,
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp).height(24.dp),
                enabled = enabled,
            )
        },
    )
}

/** Origami's WarningPreference: an error-coloured note with a warning icon. */
@Composable
fun WarningPreference(text: String, modifier: Modifier = Modifier, info: Boolean = false) {
    val tint: Color = if (info) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    PreferenceTemplate(
        modifier = modifier,
        title = { ProvideDescriptionTextStyle { Text(text = text, color = if (info) MaterialTheme.colorScheme.onSurfaceVariant else tint) } },
        startWidget = { Icon(imageVector = if (info) Icons.Rounded.Info else Icons.Rounded.Warning, tint = tint, contentDescription = null) },
    )
}

/** Origami's ExpandAndShrink. */
@Composable
fun ExpandAndShrink(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) { content() }
}
