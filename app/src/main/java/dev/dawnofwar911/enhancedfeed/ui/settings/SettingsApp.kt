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
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Moves between settings pages; handed to every page. [upTo] goes back to a page above the open
 * one ([SettingsStack.upTo]), opening it with the pages above it when it isn't on the stack.
 */
class SettingsNavigator(
    val open: (SettingsRoute) -> Unit,
    val back: () -> Unit,
    val upTo: (SettingsRoute) -> Unit = open,
)

/**
 * Enhanced Feed's settings, with Origami's navigation: the home page of categories, each category a
 * page, Material's shared-axis X transition between them and predictive back. On an expanded screen
 * (the unfolded inner screen of a Fold) the home page stays on the left, 420 dp wide as in Origami,
 * and the open category fills the right.
 *
 * Predictive back (the same motion spec as Enhanced Glance, docs/SETTINGS.md): while you drag,
 * the current page shrinks toward 90% with its corners rounding to 28 dp and moves toward the edge
 * the swipe started from. Letting go carries the shrink on to 90% while the page fades out, then
 * the page you are going back to fades in, sliding in like a shared-axis back; it is the same page
 * (composed behind from the gesture's start), scroll position and all. Cancelling springs back.
 * When the system sends no usable progress (some One UI builds) the finger's travel is the
 * progress ([SettingsBackProgress]); when nothing moves, or for the back key, the release plays
 * the whole shrink from the still page.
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
    val touchSlop = with(density) { SettingsFrames.TOUCH_SLOP_DP.dp.toPx() }
    // The motion log (About › Developer options): a frame counter over the pages, every frame in logcat.
    val context = LocalContext.current
    remember { SettingsMotionDebug.load(context) }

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
    fun upTo(route: SettingsRoute) {
        val next = SettingsStack.upTo(stack, route)
        forward = route !in stack
        stack.filter { it !in next }.forEach { pageStates.removeState(it.name) }
        stack = next
    }
    val navigator = remember(twoPane) { SettingsNavigator(::open, ::back, ::upTo) }

    // In-app predictive back while there is a page to go back to; otherwise the system's own
    // back-to-the-feed animation (the activity finishes).
    PredictiveBackHandler(enabled = SettingsStack.pop(stack, twoPane) != null) { events ->
        val progress = SettingsBackProgress(touchRange, touchSlop)
        SettingsMotionDebug.event("back start shown=${stack.last()}")
        try {
            events.collect { e ->
                motion.edge = e.swipeEdge
                motion.active = true
                motion.progress = progress.onEvent(e.progress, e.touchX)
                SettingsMotionDebug.event(
                    "back event p=${e.progress} x=${e.touchX} y=${e.touchY} edge=${e.swipeEdge} " +
                        "-> shown=${motion.progress} system=${progress.followingSystem}",
                )
            }
            if (!motion.active) {
                // The back key, or no events at all: compose the page behind first (a frame; it
                // isn't drawn yet), so the commit's first frame has nothing new to compose.
                motion.edge = if (rtl) BackEventCompat.EDGE_RIGHT else BackEventCompat.EDGE_LEFT
                motion.active = true
                withFrameNanos { }
            }
            // The commit, one timeline from where the gesture left the page
            // (SettingsFrames.committing / behind): the open page shrinks on to 90% while it fades
            // out, then the page behind fades in, sliding in like a shared-axis back. With no usable
            // progress it starts from the still page: the played shrink.
            motion.commitFrom = motion.progress
            motion.commitMs = 0f
            motion.committing = true
            SettingsMotionDebug.event("back commit from=${motion.commitFrom} tracked=${progress.tracked}")
            playSettingsTimeline(SettingsFrames.COMMIT_MS) { ms ->
                motion.commitMs = ms
                SettingsMotionDebug.frame("commit", ms, "from=${motion.commitFrom}")
            }
            // Then the stack pops with no second transition. Everything below the animation is
            // plain state, written in one go, so the frame that shows the popped stack is the first
            // without the gesture, and it shows the page that arrived behind.
            motion.instant = true
            back()
            motion.reset()
            SettingsMotionDebug.event("back done shown=${stack.last()}")
        } catch (e: CancellationException) {
            SettingsMotionDebug.event("back cancelled at p=${motion.progress}")
            scope.launch {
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
        SettingsMotionDebug.Overlay()
    }
}

/** Predictive back's state, shared by the handler and the pages. */
@Stable
private class BackMotion {
    /** The swipe's progress, 0..1. */
    var progress by mutableFloatStateOf(0f)

    /** A back gesture is running (or finishing): the previous page is composed behind. */
    var active by mutableStateOf(false)
    var edge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)

    /** The back was let go (or is the back key): the commit is playing. */
    var committing by mutableStateOf(false)

    /** The commit's time, ms since it started (SettingsFrames.COMMIT_MS at the end). */
    var commitMs by mutableFloatStateOf(0f)

    /** The progress the commit started from: where the finger left the page, 0 for the played shrink. */
    var commitFrom by mutableFloatStateOf(0f)

    /** The next page change is the committed back: no shared-axis transition. */
    var instant by mutableStateOf(false)

    fun reset() {
        active = false
        committing = false
        progress = 0f
        commitMs = 0f
        commitFrom = 0f
    }
}

private class RouteRef(var value: SettingsRoute) {
    /** How far the page's own shared-axis arrival had got, in ms. */
    var ms: Float = SettingsFrames.SHARED_AXIS_MS.toFloat()
}

/**
 * The page stack on screen. Each page keeps its own composition by route ([key]) while it moves
 * between roles (behind the back gesture, then the current page), so the page you go back to is
 * the very page that was composed behind: same scroll position, same collapsed title. Pages that
 * leave the screen keep their state in [states] until back removes it.
 *
 * Every page and the floor are the same colour, and two pages' content never shows at once
 * (docs/SETTINGS.md, "Motion"):
 * - page changes are Material's shared axis X: the page being left fades out over the first 105 ms
 *   while its content slides 30 dp away, then the arriving page fades in while its content slides
 *   in from 30 dp, both slides 300 ms; the page being left stops being drawn when its alpha is 0;
 * - while a back gesture runs the open page shrinks toward 90% (corners 28 dp, 24 dp toward the
 *   swipe edge); the page behind is composed but not drawn, so only the page colour shows around;
 * - on commit the open page shrinks on to 90% while it fades out (105 ms), then the page behind
 *   arrives as in a shared-axis back; the stack then pops with no change on screen.
 * Every frame comes from [SettingsFrames] (stepped through in SettingsFramesTest), each timeline
 * from one clock ([playSettingsTimeline]); the roles are [SettingsPageLayers].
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

    // The page shown before [route], read during composition so a change is seen in its own frame,
    // with how far its own arrival had got (a change in the middle of a switch leaves from there).
    val last = remember { RouteRef(route) }
    val instant = motion.instant || route == last.value
    val from = remember(route) { if (instant) null else last.value }
    val fromAlpha = remember(route) { SettingsFrames.incomingAlpha(last.ms) }
    val total = SettingsFrames.SHARED_AXIS_MS.toFloat()
    val transition = remember(route) { mutableFloatStateOf(if (from == null) total else 0f) }
    val sign = if (forward != rtl) 1f else -1f
    SideEffect { last.value = route }
    LaunchedEffect(route) {
        if (transition.floatValue < total) {
            SettingsMotionDebug.event("axis start ${if (forward) "forward" else "back"} $from > $route")
            playSettingsTimeline(SettingsFrames.SHARED_AXIS_MS) { ms ->
                transition.floatValue = ms
                SettingsMotionDebug.frame("axis", ms, "$from>$route")
            }
        }
    }

    val ms = transition.floatValue
    last.ms = ms
    // The page being left is drawn only until it has faded out.
    val outgoing = from?.takeIf { SettingsFrames.outgoingDrawn(ms) }
    val toward = if (motion.edge == BackEventCompat.EDGE_LEFT) 1f else -1f
    // Clipped to the pages' own area: in two panes nothing slides over the home on the left.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        SettingsPageLayers.layers(route, behind, outgoing).forEach { (page, role) ->
            key(page) {
                val frame = {
                    when (role) {
                        // The page back returns to: composed while the gesture runs, arriving on commit.
                        SettingsPageLayers.Role.BEHIND ->
                            SettingsFrames.behind(if (motion.committing) motion.commitMs else null, toward, slide)
                        // The page being left: fading out, its content sliding away.
                        SettingsPageLayers.Role.OUTGOING -> SettingsFrames.outgoing(ms, sign, slide, fromAlpha)
                        // Arriving (shared axis), then predictive back: toward 90% with the gesture;
                        // on commit on to 90% while it fades out.
                        SettingsPageLayers.Role.CURRENT -> if (motion.committing) {
                            SettingsFrames.committing(motion.commitMs, motion.commitFrom, toward, shift, slide, SettingsFrames.incomingAlpha(ms))
                        } else {
                            SettingsFrames.current(ms, sign, slide, motion.progress, toward, shift)
                        }
                    }
                }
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
        SettingsRoute.TOPICS -> TopicsSettings(navigator)
        SettingsRoute.PUBLICATIONS -> PublicationsSettings(navigator)
        SettingsRoute.TOP_STORIES -> TopStoriesSettings(navigator)
        SettingsRoute.MUTED -> MutedSettings(navigator)
        SettingsRoute.SAVED -> SavedStoriesScreen(navigator)
        SettingsRoute.MUTED_WORDS -> MutedWordsSettings(navigator)
        SettingsRoute.INTERESTS -> InterestsLearningSettings(navigator)
        SettingsRoute.YOUR_INTERESTS -> InterestsScreen(onBack = navigator.back)
        SettingsRoute.TOP_STRIP -> TopStripSettings(navigator)
        SettingsRoute.FOOTBALL -> FootballSettings(navigator)
        SettingsRoute.ADD_TEAM -> AddTeamSettings(navigator)
        SettingsRoute.LOOK -> LookSettings(navigator)
        SettingsRoute.GLASS -> GlassSettings(navigator)
        SettingsRoute.LAUNCHER -> LauncherSettings(navigator)
        SettingsRoute.OTHER_LAUNCHERS -> OtherLaunchersSettings(navigator)
        SettingsRoute.ABOUT -> AboutSettings(navigator)
        SettingsRoute.UPDATES -> UpdateSettings(navigator)
        SettingsRoute.BACKUP -> BackupSettings(navigator)
        SettingsRoute.DEVELOPER -> DeveloperSettings(navigator)
        SettingsRoute.SEARCH -> SettingsSearchScreen(navigator)
    }
}

private val TWO_PANE_SPLIT = 420.dp

private val stackSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableState<List<SettingsRoute>>, String>(
    save = { s -> s.value.joinToString(",") { it.name } },
    restore = { text -> mutableStateOf(text.split(',').mapNotNull { SettingsRoute.fromName(it) }.ifEmpty { listOf(SettingsRoute.HOME) }) },
)
