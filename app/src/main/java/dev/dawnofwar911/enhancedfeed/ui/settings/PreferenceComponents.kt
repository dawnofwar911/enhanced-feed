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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedfeed.R

/*
 * Small stand-ins for the launcher's preference layout components (PreferenceScaffold,
 * PreferenceLazyColumn, PreferenceGroupItem, PreferenceTemplate, preferenceGroupItems), with the
 * same call shapes so the feed settings screens port across nearly unchanged.
 */

private val GroupCorner = 20.dp
private val ItemCorner = 4.dp

/** A settings page: large collapsing title with a back arrow; content is centred on wide screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreferenceScaffold(
    label: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(label) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.feed_back))
                    }
                },
                scrollBehavior = scroll,
            )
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
            bottom = nav.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/** One rounded group surface on its own. */
@Composable
fun PreferenceGroupItem(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(GroupCorner),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) { content() }
}

@Composable
private fun GroupHeading(text: String, first: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = if (first) 8.dp else 24.dp, bottom = 8.dp),
    )
}

private fun shapeFor(index: Int, count: Int): RoundedCornerShape {
    val top = if (index == 0) GroupCorner else ItemCorner
    val bottom = if (index == count - 1) GroupCorner else ItemCorner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
private fun GroupRow(index: Int, count: Int, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = shapeFor(index, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) { content() }
}

/** A heading, then one group row per item. */
fun <T> LazyListScope.preferenceGroupItems(
    items: List<T>,
    isFirstChild: Boolean,
    heading: (@Composable () -> String)? = null,
    key: ((Int, T) -> Any)? = null,
    content: @Composable (Int, T) -> Unit,
) {
    if (heading != null) item { GroupHeading(heading(), isFirstChild) }
    items.forEachIndexed { index, value ->
        item(key = key?.invoke(index, value)) {
            GroupRow(index, items.size) { content(index, value) }
        }
    }
}

/** A heading, then [count] group rows. */
fun LazyListScope.preferenceGroupItems(
    count: Int,
    isFirstChild: Boolean,
    heading: (@Composable () -> String)? = null,
    content: @Composable (Int) -> Unit,
) {
    if (heading != null) item { GroupHeading(heading(), isFirstChild) }
    for (index in 0 until count) {
        item { GroupRow(index, count) { content(index) } }
    }
}

/** One settings row: optional icon, title and description, optional trailing control. */
@Composable
fun PreferenceTemplate(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    description: (@Composable () -> Unit)? = null,
    startWidget: (@Composable () -> Unit)? = null,
    endWidget: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .alpha(if (enabled) 1f else 0.38f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (startWidget != null) {
            startWidget()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodyLarge,
            ) { title() }
            if (description != null) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodyMedium,
                    androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
                ) { description() }
            }
        }
        if (endWidget != null) {
            Spacer(Modifier.width(8.dp))
            endWidget()
        }
    }
}
