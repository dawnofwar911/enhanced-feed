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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.Lifecycle
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG
import dev.dawnofwar911.enhancedfeed.feed.FeedImages
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.feed.FeedLearning
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.FeedViewMemory
import java.util.function.Consumer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The feed as a launcher's -1 page: one launcher window's overlay, driven by [FeedOverlayService]
 * over the ILauncherOverlay protocol. Adapted from Origami's FoldFeedOverlay, which drew the same
 * feed inside the launcher; here the launcher is another app, so:
 *
 * - The panel lives in a window of our own, added on the launcher window's token (the
 *   LayoutParams the launcher passes to windowAttached/windowAttached2), drawn over the launcher.
 *   Its ComposeView gets Lifecycle/ViewModelStore/SavedState owners of ours ([OverlayOwners]).
 * - The opening swipe is the launcher's: it sends startScroll / onScroll(progress) / endScroll,
 *   we move the panel and settle it with Origami's velocity rule and curve, and every position is
 *   reported back with overlayScrollChanged, which is what slides the launcher's workspace.
 * - While closed the window is invisible, untouchable and unfocusable, so the launcher keeps every
 *   touch and key. Fully open, it takes touches and focus: the swipe left on the panel (Origami's
 *   close gesture) and system back (predictive back peek on Android 14+) close it.
 *
 * Everything here runs on the main thread ([FeedOverlayService] posts the binder calls).
 */
internal class FeedOverlayWindow(
    private val service: Context,
    private val clientDescription: String,
) {
    private val context: Context = android.view.ContextThemeWrapper(service, dev.dawnofwar911.enhancedfeed.R.style.Theme_App)
    private val windowManager = service.getSystemService(WindowManager::class.java)

    private var callback: ILauncherOverlayCallback? = null
    private var clientOptions = 0
    private var token: IBinder? = null
    private var root: OverlayRootView? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var owners: OverlayOwners? = null
    private var panel: FeedPanelView? = null

    /** The window size and density the panel was built for; see [onRootSizeChanged]. */
    private var panelDisplayKey: String? = null

    private var progress = 0f
    private var animator: ValueAnimator? = null

    /** Fully opened since it was last closed: the window takes touches and focus until it closes. */
    private var interactive = false

    /** The launcher's opening drag (startScroll..endScroll) and its recent samples for the fling. */
    private var launcherDrag = false
    private val samples = ArrayDeque<Pair<Long, Float>>()

    /** The panel's own closing drag. */
    private var dragging = false
    private var dragStartX = 0f
    private var dragStartProgress = 0f
    private var velocityTracker: VelocityTracker? = null

    /** The predictive-back peek (px), added to the panel's position by [applyTranslation] only. */
    private var peekPx = 0f

    /** The launcher activity's state, from setActivityState (or onResume/onPause on old clients). */
    private var started = true
    private var resumed = false

    private var glass = false
    private var liquid = false
    private var blurRadiusDp = MIN_BLUR_DP
    private var blurStep = -1
    private var blurListening = false
    private val blurListener = Consumer<Boolean> { blurStep = -1; updateWindowFlags() }

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var timerJob: Job? = null
    private val recoveries = ArrayDeque<Long>()

    /** Story opened in a Custom Tab, for the dwell signal when the launcher comes back. */
    private var openedItem: FeedItem? = null
    private var openedAt = 0L

    private val repository by lazy { FeedRepository.get(service) }
    private val store by lazy { FeedStore.get(service) }
    private val prefs by lazy { FeedPrefs.get(service) }
    private val density get() = context.resources.displayMetrics.density
    private val flingThreshold get() = 500 * density
    private val isRtl get() = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

    val isAttached get() = root != null

    // ---- Attach / detach (windowAttached, windowAttached2, windowDetached) ----

    /**
     * The launcher's window is ready ([launcherParams] carries its token). Called again for the
     * same window when the launcher redraws (api 7) or its feed setting changes: then only the
     * options and status are updated. A new token (the launcher was recreated) replaces the window.
     */
    fun attach(launcherParams: WindowManager.LayoutParams?, cb: ILauncherOverlayCallback?, options: Int) {
        callback = cb
        clientOptions = options
        val newToken = launcherParams?.token
        if (newToken == null) {
            Log.w(FEED_TAG, "overlay: attach without a window token from $clientDescription")
            reportStatus()
            return
        }
        if (root != null && newToken == token) {
            Log.i(FEED_TAG, "overlay: re-attached to the same launcher window (options=$options)")
            if (!feedEnabled) hideOverlay(0)
            reportStatus()
            reportScroll()
            return
        }
        if (root != null) removeWindow("new launcher window")
        token = newToken
        try {
            addWindow(newToken)
        } catch (e: RuntimeException) {
            // BadTokenException (the launcher window is already gone), or a launcher that doesn't
            // allow windows on its token: no -1 page rather than a crash.
            Log.e(FEED_TAG, "overlay: couldn't add the feed window for $clientDescription", e)
            FeedDiagnostics.error("overlay window failed: $e")
            removeWindow("add failed")
        }
        reportStatus()
        reportScroll()
    }

    private val feedEnabled get() = clientOptions and CLIENT_OPTION_FEED_ENABLED != 0

    private fun addWindow(windowToken: IBinder) {
        glass = prefs.glassBlurEnabled.getBlocking()
        liquid = prefs.glassBlurStyle.getBlocking() == FeedPrefs.GLASS_STYLE_LIQUID
        blurRadiusDp = maxOf(prefs.glassBlurRadius.getBlocking(), MIN_BLUR_DP)
        if (!scope.isActive) scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val newOwners = OverlayOwners()
        val view = OverlayRootView(context, this)
        newOwners.install(view)
        view.visibility = View.INVISIBLE
        val lp = WindowManager.LayoutParams().apply {
            token = windowToken
            type = WindowManager.LayoutParams.TYPE_DRAWN_APPLICATION
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.START or Gravity.TOP
            format = PixelFormat.TRANSLUCENT
            flags = BASE_FLAGS or CLOSED_FLAGS
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            windowAnimations = 0
            title = "EnhancedFeed"
        }
        owners = newOwners
        root = view
        windowParams = lp
        blurStep = -1
        ensurePanel()
        windowManager.addView(view, lp)
        if (glass && !blurListening) {
            windowManager.addCrossWindowBlurEnabledListener(service.mainExecutor, blurListener)
            blurListening = true
        }
        FeedDiagnostics.overlayAttached = true
        FeedDiagnostics.lastAttachAt = System.currentTimeMillis()
        FeedDiagnostics.lastAttachReason = "attached to $clientDescription"
        updateLifecycle()
        repository.refreshStripIfStale()
        Log.i(FEED_TAG, "overlay: window attached for $clientDescription (glass=$glass, options=$clientOptions)")
    }

    /** windowDetached: the launcher window is going (destroyed, or recreated for a config change). */
    fun detach(isChangingConfigurations: Boolean) {
        Log.i(FEED_TAG, "overlay: detached by $clientDescription (changingConfigurations=$isChangingConfigurations)")
        removeWindow("detached")
        callback = null
    }

    /** Removes the window and everything in it; safe to call more than once. */
    fun removeWindow(reason: String) {
        animator?.cancel()
        animator = null
        endPanelDrag()
        launcherDrag = false
        timerJob?.cancel()
        if (progress > 0f) FeedViewMemory.noteClosed()
        progress = 0f
        peekPx = 0f
        interactive = false
        unregisterBack()
        removePanel()
        root?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
                .onFailure { Log.w(FEED_TAG, "overlay: removing the window failed ($reason)", it) }
        }
        root = null
        windowParams = null
        token = null
        owners?.destroy()
        owners = null
        if (blurListening) {
            runCatching { windowManager.removeCrossWindowBlurEnabledListener(blurListener) }
            blurListening = false
        }
        scope.cancel()
        FeedDiagnostics.overlayAttached = false
        FeedDiagnostics.progress = 0f
        runCatching { FeedImages.persist(service) }
    }

    /** The service is going (unbound or the launcher died): nothing may outlive it. */
    fun destroy() {
        removeWindow("destroyed")
        callback = null
    }

    // ---- Panel ----

    private fun ensurePanel(): FeedPanelView? {
        panel?.let { return it }
        val parent = root ?: return null
        return try {
            val view = FeedPanelView(context, this, glass, liquid)
            parent.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            panel = view
            panelDisplayKey = displayKey(parent)
            FeedDiagnostics.panelBuilt = true
            applyTranslation(view)
            view.shownState.value = progress >= 1f
            updatePanelClock()
            view
        } catch (e: RuntimeException) {
            Log.e(FEED_TAG, "overlay: the feed panel couldn't be built", e)
            FeedDiagnostics.error("panel build failed: $e")
            null
        }
    }

    private fun removePanel() {
        panel?.let { p ->
            runCatching { p.release() }.onFailure { Log.w(FEED_TAG, "overlay: releasing the panel failed", it) }
            runCatching { (p.parent as? ViewGroup)?.removeView(p) }
        }
        panel = null
        panelDisplayKey = null
        FeedDiagnostics.panelBuilt = false
    }

    /** A new panel in the same open/closed state; a running settle is finished first, a drag dropped. */
    private fun rebuildPanel(reason: String) {
        if (root == null) return
        Log.i(FEED_TAG, "overlay: rebuilding the feed panel ($reason)")
        animator?.end()
        animator = null
        endPanelDrag()
        removePanel()
        ensurePanel()
    }

    private fun displayKey(view: View): String? {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return null
        return "${w}x${h}@${view.resources.configuration.densityDpi}"
    }

    /**
     * Fold/unfold (or any other display change): the window follows the launcher's, and the panel
     * is rebuilt for the new size exactly as Origami does, since a panel carried over from the other
     * screen kept the other screen's lane layout and fling configuration.
     */
    fun onRootSizeChanged() {
        val view = root ?: return
        val key = displayKey(view) ?: return
        applyTranslation()
        when (panelDisplayKey) {
            null -> panelDisplayKey = key
            key -> Unit
            else -> view.post { if (root === view && panel != null && panelDisplayKey != displayKey(view)) rebuildPanel("display ${panelDisplayKey} -> ${displayKey(view)}") }
        }
    }

    fun onRootConfigurationChanged(@Suppress("UNUSED_PARAMETER") config: Configuration) {
        onRootSizeChanged()
        updateSystemBars()
    }

    /** Called by the panel when its UI threw; more than [MAX_RECOVERIES] a minute closes it instead. */
    fun recoverPanel(from: FeedPanelView, e: Throwable) {
        Log.e(FEED_TAG, "overlay: feed UI failed, rebuilding the panel", e)
        FeedDiagnostics.error("feed UI failed: $e")
        val now = SystemClock.elapsedRealtime()
        while (recoveries.isNotEmpty() && now - recoveries.first() > 60_000L) recoveries.removeFirst()
        recoveries.addLast(now)
        FeedDiagnostics.recoveries = recoveries.size
        val view = root ?: return
        view.post {
            if (panel !== from) return@post
            if (recoveries.size > MAX_RECOVERIES) {
                Log.e(FEED_TAG, "overlay: feed UI keeps failing, closing the feed; the next open builds a new panel")
                animator?.cancel()
                animator = null
                endPanelDrag()
                setProgress(0f)
                removePanel()
            } else {
                rebuildPanel("recovery")
            }
        }
    }

    /**
     * Before the panel shows: after more than FeedViewMemory.KEEP_MS closed, back to the top with
     * the freshest ranking; otherwise exactly where it was. Returns false when there is no panel.
     */
    private fun prepareOpen(): Boolean {
        if (root == null) return false
        if (progress <= 0f) {
            // Glass switched in settings since the panel was built.
            val g = prefs.glassBlurEnabled.getBlocking()
            val l = prefs.glassBlurStyle.getBlocking() == FeedPrefs.GLASS_STYLE_LIQUID
            blurRadiusDp = maxOf(prefs.glassBlurRadius.getBlocking(), MIN_BLUR_DP)
            if (g != glass || l != liquid) {
                glass = g
                liquid = l
                blurStep = -1
                if (glass && !blurListening) {
                    windowManager.addCrossWindowBlurEnabledListener(service.mainExecutor, blurListener)
                    blurListening = true
                }
                rebuildPanel("glass setting changed")
            }
        }
        val view = ensurePanel() ?: return false
        if (progress > 0f) return true
        if (FeedViewMemory.takeExpired()) {
            FeedViewMemory.reset()
            FeedImages.forgetLayouts()
            repository.clearStoryHold()
            repository.scrolledDown = false
            repository.applyPending()
            view.scrollToTop()
        }
        return true
    }

    // ---- The launcher's drag (startScroll / onScroll / endScroll) ----

    fun onLauncherScrollStart() {
        if (root == null || !feedEnabled) return
        // Fully open, the window has the touches; a stray drag from the launcher is ignored.
        if (progress >= 1f && animator == null) return
        FeedDiagnostics.lastOpenAt = System.currentTimeMillis()
        if (!prepareOpen()) return
        animator?.cancel()
        animator = null
        endPanelDrag()
        launcherDrag = true
        peekPx = 0f
        samples.clear()
        // Shown (but still at its current position) before the first frame of the drag.
        root?.visibility = View.VISIBLE
        updatePanelClock()
        repository.refreshIfStale()
        repository.refreshStripIfStale()
    }

    fun onLauncherScroll(value: Float) {
        if (!launcherDrag) return
        val now = SystemClock.uptimeMillis()
        samples.addLast(now to value)
        while (samples.size > 2 && now - samples.first().first > VELOCITY_WINDOW_MS) samples.removeFirst()
        setProgress(value)
    }

    fun onLauncherScrollEnd() {
        if (!launcherDrag) return
        launcherDrag = false
        val v = launcherVelocity()
        samples.clear()
        settle(open = v > flingThreshold || (progress > 0.4f && v > -flingThreshold), velocity = abs(v))
    }

    /** The launcher drag's speed towards opening, in px/s, from its last [VELOCITY_WINDOW_MS]. */
    private fun launcherVelocity(): Float {
        if (samples.size < 2) return 0f
        val (t0, p0) = samples.first()
        val (t1, p1) = samples.last()
        val dt = (t1 - t0).coerceAtLeast(1L)
        return (p1 - p0) * panelWidth() / dt * 1000f
    }

    // ---- The panel's own drag (closing by swiping left) ----

    fun onPanelDragStart(ev: MotionEvent, x: Float, y: Float) {
        launcherDrag = false
        animator?.cancel()
        animator = null
        dragging = true
        peekPx = 0f
        dragStartX = x
        dragStartProgress = progress
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain().also { track(it, ev, x, y) }
    }

    fun onPanelDrag(ev: MotionEvent, x: Float, y: Float) {
        if (!dragging) return
        velocityTracker?.let { track(it, ev, x, y) }
        val dx = x - dragStartX
        val towardsOpen = if (isRtl) -dx else dx
        setProgress(dragStartProgress + towardsOpen / panelWidth())
    }

    fun onPanelDragEnd(ev: MotionEvent, x: Float, y: Float) {
        if (!dragging) return
        dragging = false
        val tracker = velocityTracker ?: return
        track(tracker, ev, x, y)
        tracker.computeCurrentVelocity(1000)
        val vx = if (isRtl) -tracker.xVelocity else tracker.xVelocity
        tracker.recycle()
        velocityTracker = null
        settle(open = vx > flingThreshold || (progress > 0.6f && vx > -flingThreshold), velocity = abs(vx))
    }

    private fun endPanelDrag() {
        dragging = false
        velocityTracker?.recycle()
        velocityTracker = null
    }

    /** Adds [ev] to [tracker] at ([x], [y]), so the moving panel can't skew the velocity. */
    private fun track(tracker: VelocityTracker, ev: MotionEvent, x: Float, y: Float) {
        val copy = MotionEvent.obtain(ev)
        copy.setLocation(x, y)
        tracker.addMovement(copy)
        copy.recycle()
    }

    private fun panelWidth(): Int =
        (panel?.width?.takeIf { it > 0 } ?: root?.width?.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels)
            .coerceAtLeast(1)

    // ---- openOverlay / closeOverlay ----

    fun openOverlay(flags: Int) {
        if (root == null || !feedEnabled) return
        FeedDiagnostics.lastOpenAt = System.currentTimeMillis()
        if (!prepareOpen()) return
        root?.visibility = View.VISIBLE
        if (flags and OVERLAY_FLAG_ANIMATE != 0) settle(open = true, velocity = 0f) else {
            animator?.cancel()
            animator = null
            setProgress(1f)
        }
    }

    /** closeOverlay: bit 0 animates; with it, bits 2+ may carry the launcher's duration in ms. */
    fun closeOverlay(flags: Int) {
        if (flags and OVERLAY_FLAG_ANIMATE != 0) {
            val duration = flags ushr 2
            hideOverlay(if (duration > 0) duration else DEFAULT_CLOSE_MS)
        } else {
            hideOverlay(0)
        }
    }

    private fun hideOverlay(duration: Int) {
        launcherDrag = false
        endPanelDrag()
        if (progress <= 0f) return
        if (duration <= 0) {
            animator?.cancel()
            animator = null
            setProgress(0f)
        } else {
            settle(open = false, velocity = 0f, maxDuration = duration.toLong())
        }
    }

    // ---- Progress ----

    private fun setProgress(value: Float) {
        val p = value.coerceIn(0f, 1f)
        val wasOpen = progress >= 1f
        val wasShowing = progress > 0f
        progress = p
        FeedDiagnostics.progress = p
        if (p <= 0f) peekPx = 0f
        root?.let { view ->
            val visibility = if (p > 0f || launcherDrag) View.VISIBLE else View.INVISIBLE
            if (view.visibility != visibility) view.visibility = visibility
        }
        panel?.let { view ->
            applyTranslation(view)
            val shown = p >= 1f
            if (view.shownState.value != shown) view.shownState.value = shown
        }
        if (p >= 1f) interactive = true else if (p <= 0f) interactive = false
        updateWindowFlags()
        updatePanelClock()
        reportScroll()
        if (p >= 1f && !wasOpen) onOpened()
        if (p <= 0f && wasShowing) onClosed()
    }

    /** The only writer of the panel's position; fully open and not peeking, it is exactly 0. */
    private fun applyTranslation(target: FeedPanelView? = panel) {
        val view = target ?: return
        val width = panelWidth()
        val direction = if (isRtl) 1f else -1f
        val tx = direction * (width * (1f - progress) + peekPx * progress)
        if (view.translationX != tx) view.translationX = tx
    }

    /** Origami's settle: emphasized-decelerate, at most [SETTLE_MAX_MS], faster for a fast fling. */
    private fun settle(open: Boolean, velocity: Float, maxDuration: Long = Long.MAX_VALUE) {
        animator?.cancel()
        animator = null
        val target = if (open) 1f else 0f
        val distance = abs(target - progress)
        if (distance == 0f) {
            setProgress(target)
            return
        }
        val width = panelWidth()
        val byVelocity = if (velocity > 0f) (distance * width / velocity * 1000f * 1.6f).toLong() else Long.MAX_VALUE
        val duration = minOf((SETTLE_MAX_MS * distance).toLong().coerceAtLeast(120L), byVelocity.coerceAtLeast(120L), maxDuration.coerceAtLeast(1L))
        animator = ValueAnimator.ofFloat(progress, target).apply {
            this.duration = duration
            interpolator = EMPHASIZED_DECELERATE
            addUpdateListener { setProgress(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator === animation) animator = null
                }
            })
            start()
        }
    }

    private fun onOpened() {
        FeedDiagnostics.lastOpenedAt = System.currentTimeMillis()
        FeedViewMemory.closedAt = 0L
        Log.i(FEED_TAG, "overlay: opened (${root?.width}x${root?.height})")
        repository.refreshIfStale()
        repository.refreshStripIfStale()
        startTimer()
        updateSystemBars()
    }

    private fun onClosed() {
        timerJob?.cancel()
        FeedViewMemory.noteClosed()
    }

    // ---- Window state ----

    /**
     * Touches and focus only while [interactive] (the launcher keeps them otherwise), system back
     * while it is, and the glass blur-behind in steps of the progress, so the window is only
     * relaid out a few times per open or close.
     */
    private fun updateWindowFlags() {
        val view = root ?: return
        val lp = windowParams ?: return
        val blurOn = glass && windowManager.isCrossWindowBlurEnabled
        val step = if (blurOn) (progress * BLUR_STEPS).roundToInt() else 0
        var flags = BASE_FLAGS or (if (interactive) 0 else CLOSED_FLAGS)
        if (step > 0) flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        val radius = if (step > 0) (blurRadiusDp * density * step / BLUR_STEPS).roundToInt() else 0
        if (lp.flags == flags && blurStep == step) return
        lp.flags = flags
        lp.blurBehindRadius = radius
        blurStep = step
        try {
            if (view.isAttachedToWindow || view.parent != null) windowManager.updateViewLayout(view, lp)
        } catch (e: RuntimeException) {
            Log.w(FEED_TAG, "overlay: window update failed", e)
        }
        if (interactive) registerBack() else unregisterBack()
    }

    /** Status bar and navigation bar icons readable over the feed while it is the window on top. */
    private fun updateSystemBars() {
        val view = root ?: return
        val controller = view.windowInsetsController ?: return
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        controller.setSystemBarsAppearance(if (dark) 0 else mask, mask)
    }

    /**
     * The feed's own frame clock and the owners' lifecycle: running while the launcher is started
     * or the feed is on screen; RESUMED only while both the launcher is resumed and the feed shows.
     */
    private fun updatePanelClock() {
        panel?.setFrameClockRunning(started || resumed || progress > 0f || launcherDrag)
        updateLifecycle()
    }

    private fun updateLifecycle() {
        val o = owners ?: return
        o.moveTo(
            when {
                resumed && progress > 0f -> Lifecycle.State.RESUMED
                started || progress > 0f || launcherDrag -> Lifecycle.State.STARTED
                else -> Lifecycle.State.CREATED
            },
        )
    }

    // ---- Launcher activity state (setActivityState, onResume, onPause) ----

    /** setActivityState: bit 0 started, bit 1 resumed (LauncherClient's mActivityState). */
    fun setActivityState(flags: Int) = applyActivityState(
        started = flags and ACTIVITY_STATE_STARTED != 0,
        resumed = flags and ACTIVITY_STATE_RESUMED != 0,
    )

    fun onResume() = applyActivityState(started = true, resumed = true)

    fun onPause() = applyActivityState(started = started, resumed = false)

    private fun applyActivityState(started: Boolean, resumed: Boolean) {
        val wasResumed = this.resumed
        val wasStarted = this.started
        this.started = started || resumed
        this.resumed = resumed
        updatePanelClock()
        if (resumed && !wasResumed) {
            openedItem?.let { item ->
                FeedLearning.dwell(store, item, SystemClock.elapsedRealtime() - openedAt)
                openedItem = null
            }
            if (progress >= 1f) {
                repository.refreshIfStale()
                repository.refreshStripIfStale()
                startTimer()
                updateSystemBars()
            }
        }
        if (!resumed && wasResumed) timerJob?.cancel()
        if (!this.started && wasStarted) runCatching { FeedImages.persist(service) }
    }

    /** While the feed is showing and the launcher resumed: the strip every 2 minutes, stories hourly. */
    private fun startTimer() {
        if (timerJob?.isActive == true || !resumed || progress < 1f) return
        timerJob = scope.launch {
            while (isActive) {
                delay(STRIP_REFRESH_MS)
                if (!resumed || progress < 1f) break
                repository.refreshStrip()
                repository.refreshIfStale()
            }
        }
    }

    // ---- Callbacks to the launcher ----

    /** overlayStatusChanged: bit 0 = attached with content, so the launcher enables its -1 page. */
    private fun reportStatus() {
        val status = if (root != null && panel != null && feedEnabled) STATUS_ATTACHED else 0
        try {
            callback?.overlayStatusChanged(status)
        } catch (e: Exception) {
            Log.w(FEED_TAG, "overlay: status callback failed", e)
        }
    }

    private fun reportScroll() {
        try {
            callback?.overlayScrollChanged(progress)
        } catch (e: Exception) {
            // DeadObjectException: the launcher died; FeedOverlayService cleans up on binder death.
            Log.w(FEED_TAG, "overlay: scroll callback failed", e)
            callback = null
        }
    }

    // ---- Back ----

    private var backCallback: Any? = null
    private var backGesture = false

    private fun registerBack() {
        if (backCallback != null || Build.VERSION.SDK_INT < 33) return
        val dispatcher = root?.findOnBackInvokedDispatcher() ?: return
        val cb: OnBackInvokedCallback = if (Build.VERSION.SDK_INT >= 34) backAnimationCallback() else OnBackInvokedCallback { onBackInvoked() }
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
        backCallback = cb
    }

    private fun unregisterBack() {
        val cb = backCallback ?: return
        backCallback = null
        backGesture = false
        if (Build.VERSION.SDK_INT < 33) return
        runCatching { root?.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb as OnBackInvokedCallback) }
    }

    @SuppressLint("NewApi")
    private fun backAnimationCallback(): OnBackInvokedCallback = object : OnBackAnimationCallback {
        override fun onBackStarted(backEvent: BackEvent) {
            backGesture = progress > 0f && panel != null
        }

        override fun onBackProgressed(backEvent: BackEvent) {
            if (!backGesture) return
            // A small peek, like predictive back elsewhere (Origami: 48dp at full progress).
            val p = panel ?: return
            if (animator == null && !dragging && progress > 0f) {
                peekPx = backEvent.progress * 48 * density
                applyTranslation(p)
            }
        }

        override fun onBackCancelled() {
            backGesture = false
            peekPx = 0f
            applyTranslation()
        }

        override fun onBackInvoked() = this@FeedOverlayWindow.onBackInvoked()
    }

    /** Back (gesture, 3-button navigation or the BACK key on older releases): close animated. */
    fun onBackInvoked() {
        backGesture = false
        if (progress > 0f) hideOverlay(DEFAULT_CLOSE_MS)
    }

    // ---- Actions from the panel ----

    fun openStory(item: FeedItem) {
        // First, so the learning nudge below doesn't reorder the list behind the story.
        repository.noteStoryOpened()
        FeedLearning.opened(store, item)
        openedItem = item
        openedAt = SystemClock.elapsedRealtime()
        openUrl(item.link)
    }

    fun openUrl(url: String) {
        val uri = Uri.parse(url)
        try {
            val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
            tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            tab.launchUrl(context, uri)
        } catch (e: Exception) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Log.w(FEED_TAG, "overlay: couldn't open $url", it) }
        }
    }

    fun openSettings() {
        runCatching {
            context.startActivity(Intent(context, FeedSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Log.w(FEED_TAG, "overlay: couldn't open settings", it) }
    }

    companion object {
        /** client_options bit the launcher sets when its feed setting is on. */
        const val CLIENT_OPTION_FEED_ENABLED = 1
        const val STATUS_ATTACHED = 1
        const val OVERLAY_FLAG_ANIMATE = 1
        const val ACTIVITY_STATE_STARTED = 1
        const val ACTIVITY_STATE_RESUMED = 2

        private const val MAX_RECOVERIES = 3
        private const val SETTLE_MAX_MS = 380f
        private const val DEFAULT_CLOSE_MS = 250
        private const val STRIP_REFRESH_MS = 2 * 60_000L
        private const val VELOCITY_WINDOW_MS = 100L
        private const val BLUR_STEPS = 4
        private const val MIN_BLUR_DP = 64
        private val EMPHASIZED_DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)

        private const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

        /** While closed: every touch and key stays with the launcher. */
        private const val CLOSED_FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    }
}

/**
 * The overlay window's root: tells the overlay about size and configuration changes (fold/unfold)
 * and turns the BACK key into closing on releases without OnBackInvokedDispatcher.
 */
@SuppressLint("ViewConstructor")
internal class OverlayRootView(context: Context, private val overlay: FeedOverlayWindow) : FrameLayout(context) {

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        overlay.onRootSizeChanged()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay.onRootConfigurationChanged(newConfig)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) overlay.onBackInvoked()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
