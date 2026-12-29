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

package dev.dawnofwar911.enhancedfeed.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.PausableMonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.ui.FeedHost
import dev.dawnofwar911.enhancedfeed.ui.FeedScreen
import kotlin.math.abs
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The full-window container of the feed in the launcher overlay, ported from Origami's
 * FeedPanelView (FoldFeedOverlay.kt). Hosts the Compose UI on its own Recomposer, owns the list's
 * scroll state, and turns a leftward horizontal swipe into closing the feed (except over the
 * horizontally scrolling pills). One panel is built per display size: a fold/unfold builds a new
 * one (see [FeedOverlayWindow.onRootSizeChanged]).
 */
@SuppressLint("ViewConstructor")
internal class FeedPanelView(
    context: Context,
    private val overlay: FeedOverlayWindow,
    glass: Boolean,
    liquid: Boolean,
) : FrameLayout(context), FeedHost {

    // ---- FeedHost ----

    /**
     * The story list's scroll state, owned here rather than by the composition, so recomposing or
     * the launcher pausing for a story never resets it. A new panel (new display) starts a new one;
     * the list comes back at the same story through FeedViewMemory's anchor.
     */
    override val gridState = LazyStaggeredGridState()

    /** Whether the feed is fully open. Changes only at the end of a drag, never per frame. */
    val shownState = mutableStateOf(false)
    override val shown: State<Boolean> get() = shownState
    override val isGlass: Boolean = glass
    override val liquidGlass: Boolean = liquid

    override fun openStory(item: FeedItem) = overlay.openStory(item)
    override fun openUrl(url: String) = overlay.openUrl(url)
    override fun openSettings() = overlay.openSettings()

    override fun onStripBounds(bounds: Rect?) {
        if (bounds == null) stripBounds.setEmpty() else stripBounds.set(bounds)
    }

    /** Area (in this view's coordinates) where horizontal swipes belong to the pill row. */
    private val stripBounds = Rect()

    private val compose = ComposeView(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // ---- Own Recomposer ----
    //
    // As in Origami: the feed composes on a Recomposer of its own with its own pausable frame
    // clock, run whenever the overlay says so (while the launcher is started, and always while the
    // feed is on screen), so nothing outside can leave it paused and a rebuilt panel never
    // inherits a stopped clock.
    private val frameClock = PausableMonotonicFrameClock(
        AndroidUiDispatcher.CurrentThread[MonotonicFrameClock]
            ?: error("AndroidUiDispatcher has no frame clock"),
    )
    private val recomposerContext = AndroidUiDispatcher.CurrentThread + frameClock +
        CoroutineExceptionHandler { _, e ->
            // A failure inside the feed's composition: rebuild the panel instead of crashing.
            post { fail(e) }
        }
    private val recomposer = Recomposer(recomposerContext)
    private val recomposerJob: Job = CoroutineScope(recomposerContext).launch {
        recomposer.runRecomposeAndApplyChanges()
    }

    val isFrameClockRunning get() = !frameClock.isPaused

    fun setFrameClockRunning(running: Boolean) {
        if (released) return
        if (running) frameClock.resume() else frameClock.pause()
    }

    init {
        isClickable = true
        clipChildren = false
        compose.setParentCompositionContext(recomposer)
        compose.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
        compose.setContent { FeedScreen(host = this) }
        addView(compose, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private val viewScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Back to the first card, instantly (the panel is still hidden when this is called). */
    fun scrollToTop() {
        viewScope.launch { runCatching { gridState.scrollToItem(0) } }
    }

    fun release() {
        if (released) return
        released = true
        viewScope.cancel()
        compose.disposeComposition()
        recomposer.cancel()
        recomposerJob.cancel()
    }

    // ---- Recovery ----
    //
    // An exception from the feed's UI in touch handling, measure, layout or draw is caught here
    // and logged, and the overlay rebuilds the panel, instead of the app crashing (which would
    // also drop the launcher's -1 page until it reconnects).
    private var released = false
    private var failed = false

    private fun fail(e: Throwable) {
        if (failed || released) return
        failed = true
        overlay.recoverPanel(this, e)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        try {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        } catch (e: RuntimeException) {
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
            fail(e)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        try {
            super.onLayout(changed, left, top, right, bottom)
        } catch (e: RuntimeException) {
            fail(e)
        }
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        if (failed || released) return
        try {
            super.dispatchDraw(canvas)
        } catch (e: RuntimeException) {
            fail(e)
        }
    }

    // ---- Touch ----
    //
    // Every event of every gesture is seen here first, before any child. The close swipe is
    // decided once, the first time the finger leaves the slop circle. Positions are taken in the
    // parent's (window root's) coordinates, from this view's own position, so its slide can't skew
    // them.

    private enum class Gesture { NONE, UNDECIDED, STRIP, SCROLL, CLOSE }

    private var gesture = Gesture.NONE
    private var downX = 0f
    private var downY = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (failed || released) return true
        return try {
            routeTouch(ev)
        } catch (e: RuntimeException) {
            fail(e)
            true
        }
    }

    private fun routeTouch(ev: MotionEvent): Boolean {
        val px = ev.x + left + translationX
        val py = ev.y + top + translationY
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = px
                downY = py
                gesture = if (stripBounds.contains(ev.x.toInt(), ev.y.toInt())) Gesture.STRIP else Gesture.UNDECIDED
            }
            MotionEvent.ACTION_MOVE -> if (gesture == Gesture.UNDECIDED) {
                val dx = px - downX
                val dy = py - downY
                // A deliberate swipe towards closing (mostly horizontal) closes; anything else is
                // a scroll and never moves the panel for the rest of the gesture.
                if (dx * dx + dy * dy > touchSlop.toFloat() * touchSlop) {
                    val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
                    val closing = if (rtl) dx > 0 else dx < 0
                    if (closing && abs(dx) > touchSlop * 0.75f && abs(dx) > abs(dy) * 1.5f) {
                        gesture = Gesture.CLOSE
                        // The children lose this gesture: whatever they started is cancelled.
                        val cancel = MotionEvent.obtain(ev)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                        parent?.requestDisallowInterceptTouchEvent(true)
                        overlay.onPanelDragStart(ev, px, py)
                        return true
                    }
                    gesture = Gesture.SCROLL
                }
            }
        }
        if (gesture == Gesture.CLOSE) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> overlay.onPanelDrag(ev, px, py)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    overlay.onPanelDragEnd(ev, px, py)
                    Log.d(FEED_TAG, "overlay: close swipe")
                    gesture = Gesture.NONE
                }
            }
            return true
        }
        super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            gesture = Gesture.NONE
        }
        // The whole gesture stays here even where no child takes it.
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = true
}
