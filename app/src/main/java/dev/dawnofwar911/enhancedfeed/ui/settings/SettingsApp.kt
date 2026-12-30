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

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Moves between settings pages; handed to every page. */
class SettingsNavigator(val open: (SettingsRoute) -> Unit, val back: () -> Unit)

/**
 * Enhanced Feed's settings, with Origami's navigation: the home page of categories, each category a
 * page, Material's shared-axis X transition between them and predictive back (the page shrinks
 * toward the swipe edge while you drag, and goes back when you let go). On an expanded screen (the
 * unfolded inner screen of a Fold) the home page stays on the left, 420 dp wide as in Origami, and
 * the open category fills the right.
 *
 * [start] is where it opens ([SettingsStack.opening]): the settings home opens with normal back
 * inside it; any other page (Customise opens "Your feed", Why this story > Your interests) is a deep
 * link and the root of the back stack, so back returns straight to the feed.
 */
@Composable
fun SettingsApp(start: SettingsRoute, onExit: () -> Unit) {
    val twoPane = isExpandedScreen()
    var stack by rememberSaveable(saver = stackSaver) { mutableStateOf(SettingsStack.opening(start)) }
    // Two panes always show home on the left, so the right shows a category from the start.
    LaunchedEffect(twoPane, stack) {
        if (twoPane && stack == listOf(SettingsRoute.HOME)) stack = SettingsStack.push(stack, SettingsRoute.YOUR_FEED)
    }
    var forward by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val backProgress = remember { Animatable(0f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    fun open(route: SettingsRoute) {
        forward = true
        stack = SettingsStack.push(stack, route)
    }

    fun back() {
        val next = SettingsStack.pop(stack, twoPane)
        if (next == null) {
            onExit()
        } else {
            forward = false
            stack = next
        }
    }
    val navigator = remember(twoPane) { SettingsNavigator(::open, ::back) }

    // In-app predictive back while there is a page to go back to; otherwise the system's own
    // back-to-the-feed animation (the activity finishes).
    PredictiveBackHandler(enabled = SettingsStack.pop(stack, twoPane) != null) { events ->
        try {
            events.collect { e ->
                swipeEdge = e.swipeEdge
                backProgress.snapTo(e.progress)
            }
            back()
            backProgress.snapTo(0f)
        } catch (e: CancellationException) {
            scope.launch { backProgress.animateTo(0f) }
            throw e
        }
    }

    val shown = if (twoPane) SettingsStack.detail(stack) else stack.last()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxSize()) {
        if (twoPane) {
            CompositionLocalProvider(LocalIsExpandedScreen provides true) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(TWO_PANE_SPLIT).fillMaxHeight()) {
                        SettingsHome(navigator = navigator, selected = shown.category ?: shown, twoPane = true)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        Pages(shown, forward, backProgress.value, swipeEdge, navigator)
                    }
                }
            }
        } else {
            Pages(shown, forward, backProgress.value, swipeEdge, navigator)
        }
    }
}

@Composable
private fun Pages(route: SettingsRoute, forward: Boolean, progress: Float, edge: Int, navigator: SettingsNavigator) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val slide = with(LocalDensity.current) { 30.dp.roundToPx() }
    val shift = with(LocalDensity.current) { 24.dp.toPx() }
    AnimatedContent(
        targetState = route,
        transitionSpec = { sharedAxisX(forward = forward != rtl, slide) },
        label = "settings page",
    ) { page ->
        // Predictive back: the page shrinks to 90% and slides toward the edge the swipe started from.
        val p = if (page == route) progress else 0f
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val scale = 1f - 0.1f * p
                    scaleX = scale
                    scaleY = scale
                    translationX = (if (edge == BackEventCompat.EDGE_LEFT) 1f else -1f) * shift * p
                }
                .clip(RoundedCornerShape((28 * p).dp)),
        ) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                SettingsPage(page, navigator)
            }
        }
    }
}

/** Material's shared axis X (Origami's materialSharedAxisXIn/Out): slide 30 dp and cross-fade. */
private fun sharedAxisX(forward: Boolean, slide: Int): ContentTransform {
    val sign = if (forward) 1 else -1
    return (slideInHorizontally(tween(300)) { sign * slide } + fadeIn(tween(210, delayMillis = 90)))
        .togetherWith(slideOutHorizontally(tween(300)) { -sign * slide } + fadeOut(tween(90)))
}

@Composable
private fun SettingsPage(route: SettingsRoute, navigator: SettingsNavigator) {
    when (route) {
        SettingsRoute.HOME -> SettingsHome(navigator = navigator, selected = null, twoPane = false)
        SettingsRoute.YOUR_FEED -> YourFeedSettings(navigator)
        SettingsRoute.SAVED -> SavedStoriesScreen(navigator)
        SettingsRoute.INTERESTS -> InterestsLearningSettings(navigator)
        SettingsRoute.YOUR_INTERESTS -> InterestsScreen(onBack = navigator.back)
        SettingsRoute.TOP_STRIP -> TopStripSettings(navigator)
        SettingsRoute.FOOTBALL_TEAMS -> GlanceFootballTeamsPreferences(onBack = navigator.back)
        SettingsRoute.LOOK -> LookSettings(navigator)
        SettingsRoute.LAUNCHER -> LauncherSettings(navigator)
        SettingsRoute.ABOUT -> AboutSettings(navigator)
        SettingsRoute.SEARCH -> SettingsSearchScreen(navigator)
    }
}

private val TWO_PANE_SPLIT = 420.dp

private val stackSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableState<List<SettingsRoute>>, String>(
    save = { s -> s.value.joinToString(",") { it.name } },
    restore = { text -> mutableStateOf(text.split(',').mapNotNull { SettingsRoute.fromName(it) }.ifEmpty { listOf(SettingsRoute.HOME) }) },
)
