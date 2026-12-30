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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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
 * page, Material's shared-axis X transition between them and predictive back. On an expanded screen
 * (the unfolded inner screen of a Fold) the home page stays on the left, 420 dp wide as in Origami,
 * and the open category fills the right.
 *
 * Predictive back (Enhanced Glance's motion spec, docs/SETTINGS.md): while you drag, the page you
 * are going back to is drawn behind, and the current page shrinks toward 90% with its corners
 * rounding to 28 dp and moves toward the edge the swipe started from. Letting go finishes the
 * exit (the page slides on and fades out) and the page behind simply stays: it is the same page,
 * scroll position and all, so nothing slides in again. Cancelling springs back. When the system
 * sends no usable progress (some One UI builds keep it at 0) the finger's travel is the progress
 * ([SettingsBackProgress]); when nothing moves, or for the back key, the shrink is played on release.
 *
 * [start] is where it opens ([SettingsStack.opening]): the settings home opens with normal back
 * inside it; any other page (Customise opens "Your feed", Why this story > Your interests, the
 * Saved pill opens Saved stories) is a deep link and the root of the back stack, so back returns
 * straight to the feed.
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
    val motion = remember { BackMotion() }
    val pageStates = rememberSaveableStateHolder()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The finger's travel that counts as full progress when the system sends none.
    val windowWidth = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val touchRange = minOf(windowWidth * 0.5f, with(density) { SettingsFrames.TOUCH_RANGE_DP.dp.toPx() })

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
            // The page left behind starts at the top when opened again (as in Enhanced Glance).
            stack.lastOrNull()?.let { if (it !in next) pageStates.removeState(it.name) }
            stack = next
        }
    }
    val navigator = remember(twoPane) { SettingsNavigator(::open, ::back) }

    // In-app predictive back while there is a page to go back to; otherwise the system's own
    // back-to-the-feed animation (the activity finishes).
    PredictiveBackHandler(enabled = SettingsStack.pop(stack, twoPane) != null) { events ->
        val progress = SettingsBackProgress(touchRange)
        try {
            events.collect { e ->
                motion.active = true
                motion.edge = e.swipeEdge
                motion.progress = progress.onEvent(e.progress, e.touchX)
            }
            if (!progress.tracked) {
                // No usable progress reached us (the back key, or a gesture whose progress this
                // device doesn't send): play the gesture's shrink ourselves so back looks the same
                // either way. The page behind is composed first (a frame), then the page shrinks.
                if (!motion.active) {
                    motion.edge = if (rtl) BackEventCompat.EDGE_RIGHT else BackEventCompat.EDGE_LEFT
                    motion.active = true
                    withFrameNanos { }
                }
                // The shrink and the commit as one timeline (SettingsFrames.played).
                val from = motion.progress
                val total = SettingsFrames.PLAYED_BACK_MS.toFloat()
                animate(0f, total, animationSpec = tween(SettingsFrames.PLAYED_BACK_MS, easing = LinearEasing)) { ms, _ ->
                    val (p, e) = SettingsFrames.played(ms, from)
                    motion.progress = p
                    motion.exit = e
                }
            } else {
                // Committed from where the finger left it: the page finishes leaving
                // (SettingsFrames.commitExit).
                val total = SettingsFrames.COMMIT_MS.toFloat()
                animate(0f, total, animationSpec = tween(SettingsFrames.COMMIT_MS, easing = LinearEasing)) { ms, _ ->
                    motion.exit = SettingsFrames.commitExit(ms)
                }
            }
            // Then the stack pops with no second transition. Everything below the animation is
            // plain state, written in one go, so the frame that shows the popped stack is the first
            // without the gesture (no flash in between), and it shows the page that was behind.
            motion.instant = true
            back()
            motion.reset()
        } catch (e: CancellationException) {
            scope.launch {
                motion.exit = 0f
                animate(motion.progress, 0f, animationSpec = spring()) { v, _ -> motion.progress = v }
                motion.reset()
            }
            throw e
        }
    }
    // The pop above has been composed: later page changes animate again.
    LaunchedEffect(stack) { motion.instant = false }

    val shown = if (twoPane) SettingsStack.detail(stack) else stack.last()
    // The page predictive back returns to, drawn behind the shrinking page while the gesture runs.
    val previous = if (motion.active) SettingsStack.previous(stack, twoPane) else null
    // The floor under the pages is the pages' own colour, so a sliding page's uncovered strip matches.
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        if (twoPane) {
            CompositionLocalProvider(LocalIsExpandedScreen provides true) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(TWO_PANE_SPLIT).fillMaxHeight()) {
                        SettingsHome(navigator = navigator, selected = shown.category ?: shown, twoPane = true)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        Pages(shown, previous, forward, motion, navigator, pageStates)
                    }
                }
            }
        } else {
            Pages(shown, previous, forward, motion, navigator, pageStates)
        }
    }
}

/** Predictive back's state, shared by the handler and the pages. */
@Stable
private class BackMotion {
    /** The swipe's progress, 0..1. */
    var progress by mutableFloatStateOf(0f)

    /** The committed page's exit, 0..1. */
    var exit by mutableFloatStateOf(0f)

    /** A back gesture is running (or finishing): the previous page is drawn behind. */
    var active by mutableStateOf(false)
    var edge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)

    /** The next page change is the committed back: no shared-axis transition. */
    var instant by mutableStateOf(false)

    fun reset() {
        active = false
        progress = 0f
        exit = 0f
    }
}

private class RouteRef(var value: SettingsRoute)

/**
 * The page stack on screen. Each page keeps its own composition by route ([key]) while it moves
 * between roles (behind the back gesture, then the current page), so the page you go back to is
 * the very page that was drawn behind: same scroll position, same collapsed title. Pages that
 * leave the screen keep their state in [states] until back removes it.
 *
 * Page changes are Material's shared axis X: the arriving page fades in over the leaving one
 * (opaque by 90 ms, after which the leaving page isn't drawn) while the content of each slides
 * 30 dp on its own full-size background, so the leaving page never shows beside the arriving one
 * and no frame is without a page. Every frame of every page comes from [SettingsFrames] (stepped
 * through frame by frame in SettingsFramesTest); the roles are [SettingsPageLayers].
 */
@Composable
private fun Pages(
    route: SettingsRoute,
    behind: SettingsRoute?,
    forward: Boolean,
    motion: BackMotion,
    navigator: SettingsNavigator,
    states: SaveableStateHolder,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val slide = with(density) { SettingsFrames.SLIDE_DP.dp.toPx() }
    val shift = with(density) { SettingsFrames.GESTURE_SHIFT_DP.dp.toPx() }
    val exitShift = with(density) { SettingsFrames.COMMIT_SHIFT_DP.dp.toPx() }

    // The page shown before [route], read during composition so a change is seen in its own frame.
    val last = remember { RouteRef(route) }
    val instant = motion.instant || route == last.value
    val from = remember(route) { if (instant) null else last.value }
    val transition = remember(route) { Animatable(if (from == null) 1f else 0f) }
    val sign = if (forward != rtl) 1f else -1f
    SideEffect { last.value = route }
    LaunchedEffect(route) {
        if (transition.value < 1f) transition.animateTo(1f, tween(SettingsFrames.SHARED_AXIS_MS, easing = LinearEasing))
    }

    val ms = transition.value * SettingsFrames.SHARED_AXIS_MS
    // The page being left is drawn only until the arriving page is opaque over it.
    val outgoing = from?.takeIf { SettingsFrames.outgoingDrawn(ms) }
    // Clipped to the pages' own area: in two panes nothing slides over the home on the left.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        SettingsPageLayers.layers(route, behind, outgoing).forEach { (page, role) ->
            key(page) {
                val frame = {
                    when (role) {
                        // The page back returns to: still and full size, under the shrinking page.
                        SettingsPageLayers.Role.BEHIND -> SettingsFrames.behind()
                        // The page being left: opaque, its content sliding away, under the arriving page.
                        SettingsPageLayers.Role.OUTGOING -> SettingsFrames.outgoing(ms, sign, slide)
                        // Arriving (shared axis), then predictive back: 90% at full progress,
                        // toward the swipe's edge; on commit on out, fading.
                        SettingsPageLayers.Role.CURRENT -> SettingsFrames.current(
                            ms = ms,
                            sign = sign,
                            slidePx = slide,
                            progress = motion.progress,
                            exit = motion.exit,
                            toward = if (motion.edge == BackEventCompat.EDGE_LEFT) 1f else -1f,
                            shiftPx = shift,
                            exitShiftPx = exitShift,
                        )
                    }
                }
                // The page's background is full size and moves only with the back gesture, so the
                // strip a sliding page's content leaves is still the page's own opaque background:
                // the page being left never shows beside it.
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val f = frame()
                        translationX = f.backgroundX
                        scaleX = f.scale
                        scaleY = f.scale
                        alpha = f.alpha
                        val corner = f.cornerDp.dp.toPx()
                        shape = RoundedCornerShape(corner)
                        clip = corner > 0f
                    },
                ) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = frame().slideX }) {
                            states.SaveableStateProvider(page.name) { SettingsPage(page, navigator) }
                        }
                    }
                }
            }
        }
    }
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
