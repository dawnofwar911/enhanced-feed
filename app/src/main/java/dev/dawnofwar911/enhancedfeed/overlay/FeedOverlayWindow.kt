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
import android.view.ViewConfiguration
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
import androidx.lifecycle.Lifecycle
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsDeepLinks
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.StoryTabActivity
import dev.dawnofwar911.enhancedfeed.blur.EffectiveGlass
import dev.dawnofwar911.enhancedfeed.blur.FoldScreenWallpapers
import dev.dawnofwar911.enhancedfeed.blur.GlassGrainSpec
import dev.dawnofwar911.enhancedfeed.blur.GlassPowerSave
import dev.dawnofwar911.enhancedfeed.blur.LiveWallpaperCapture
import dev.dawnofwar911.enhancedfeed.blur.WallpaperBackdrop
import dev.dawnofwar911.enhancedfeed.blur.canCopyWallpaper
import dev.dawnofwar911.enhancedfeed.blur.hasCompositorBlur
import dev.dawnofwar911.enhancedfeed.blur.isLiveWallpaper
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG
import dev.dawnofwar911.enhancedfeed.feed.FeedImages
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.feed.FeedLearning
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.FeedViewMemory
import dev.dawnofwar911.enhancedfeed.ui.FeedDarkness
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

    /** The launcher's grain over the glass while it blurs (EffectiveGlass.grain), or null. */
    private var grain: GlassGrainSpec? = null

    /** What blurs behind the glass on this screen, from [resolveGlass]; for diagnostics. */
    private var blurSource = EffectiveGlass.Blur.OFF
    /**
     * Blur radii, as Origami draws its own feed: the wallpaper copy (its HomeBackdrop) is blurred
     * at exactly the Glass & blur radius, while the compositor's blur-behind (GlassDrawable's own
     * blur) is at least [MIN_BLUR_DP].
     */
    private var copyRadiusDp = DEFAULT_RADIUS_DP
    private var blurRadiusDp = MIN_BLUR_DP
    private var blurStep = -1
    private var blurListening = false
    private val blurListener = Consumer<Boolean> { blurStep = -1; updateWindowFlags(); noteGlassMode() }

    /**
     * Battery saver on or off (as FeedActivity): the wallpaper copy, and with it the Shizuku live
     * capture, stops while it is on, and comes back when it goes off.
     */
    private var powerSaveListening = false
    private val powerSaveListener = Runnable { if (root != null) applyGlassLive("battery saver ${if (GlassPowerSave.isOn(context)) "on" else "off"}") }

    /**
     * The feed's own blurred copy of the wallpaper (Origami's HomeBackdrop), drawn by the panel.
     * Preferred over the compositor's blur-behind, which from a window above the launcher would
     * blur the sliding home screen too; also the fallback when the compositor can't blur. Null
     * when glass is off or the wallpaper can't be copied (no access, or a live wallpaper without
     * the Shizuku capture): then blur-behind, as before.
     */
    private var backdrop: WallpaperBackdrop? = null

    /**
     * Glass the launcher sent in windowAttached2 (see [HostGlass]); its keys override our
     * settings for this session. Null with the legacy windowAttached or a host that sends none.
     */
    private var hostGlass: HostGlass? = null

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var timerJob: Job? = null
    private val recoveries = ArrayDeque<Long>()

    /**
     * Story opened (in its tab), for the dwell signal: counted when the launcher resumes, or
     * when the tab reports it closed ([StoryTabs.onClosed]), whichever comes first.
     */
    private var openedItem: FeedItem? = null
    private var openedAt = 0L

    /** This window holds the shared Custom Tabs connection ([StoryTabs]) while its feed shows. */
    private var holdsStoryTabs = false
    private val storyTabClosed: () -> Unit = { countDwell("story tab closed") }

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
    fun attach(
        launcherParams: WindowManager.LayoutParams?,
        cb: ILauncherOverlayCallback?,
        options: Int,
        host: HostGlass? = null,
        rawBundle: String? = null,
    ) {
        FeedDiagnostics.attachCalls++
        if (rawBundle != null) {
            FeedDiagnostics.hostBundle = rawBundle
            FeedDiagnostics.hostBundleAt = System.currentTimeMillis()
            Log.i(FEED_TAG, "overlay: launcher bundle from $clientDescription: $rawBundle")
        }
        callback = cb
        clientOptions = options
        FeedDiagnostics.overlayClient = clientDescription
        FeedDiagnostics.overlayClientOptions = options
        FeedDiagnostics.overlayEnabled = feedEnabled
        val newToken = launcherParams?.token
        if (newToken == null) {
            Log.w(FEED_TAG, "overlay: attach without a window token from $clientDescription")
            setHostGlass(host)
            reportStatus()
            return
        }
        if (root != null && newToken == token) {
            Log.i(FEED_TAG, "overlay: re-attached to the same launcher window (options=$options)")
            val glassChanged = host != hostGlass
            setHostGlass(host)
            // A drag or settle the launcher never finished (it re-attaches after a recreate or a
            // rebind) must not leave the feed half open or deaf to the next startScroll.
            resetTransientState()
            // The host re-sends windowAttached2 when its glass settings change: restyle live.
            if (glassChanged) {
                FeedDiagnostics.hostGlassApplied = "re-attach (same window)"
                applyGlassLive("launcher glass changed")
            }
            // A panel dropped after repeated failures is built again, so the -1 page comes back.
            ensurePanel()
            if (!feedEnabled) hideOverlay(0)
            reportStatus()
            reportScroll()
            return
        }
        // A different launcher window (recreated launcher, or another launcher activity): the old
        // window goes first, and only then is the host's glass taken, as removing a window clears it.
        if (root != null) removeWindow("new launcher window")
        setHostGlass(host)
        FeedDiagnostics.hostGlassApplied = if (FeedDiagnostics.windowAdds == 0) "first attach" else "new window"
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

    /** Drops a launcher drag, own drag, settle or back peek in progress and puts the panel where [progress] says. */
    private fun resetTransientState() {
        val wasDragging = launcherDrag || dragging || animator != null
        animator?.cancel()
        animator = null
        endPanelDrag()
        launcherDrag = false
        samples.clear()
        peekPx = 0f
        if (wasDragging) {
            Log.i(FEED_TAG, "overlay: dropped an unfinished drag on re-attach (progress=$progress)")
            setProgress(if (progress >= 1f) 1f else 0f)
        }
    }

    /**
     * The launcher window this overlay sits on was shown or hidden (its activity started or
     * stopped). Hidden while the home screen shows means the launcher attached us to another,
     * hidden launcher activity: its swipes can't reach the feed until it attaches the right one.
     */
    fun onLauncherWindowVisibility(visible: Boolean) {
        if (root == null) return
        if (FeedDiagnostics.launcherWindowVisible == visible) return
        FeedDiagnostics.launcherWindowVisible = visible
        if (!visible) FeedDiagnostics.launcherWindowHiddenSince = System.currentTimeMillis()
        Log.i(FEED_TAG, "overlay: launcher window ${if (visible) "visible" else "hidden"} (started=$started resumed=$resumed)")
        if (!visible && resumed) {
            Log.w(FEED_TAG, "overlay: attached to a hidden launcher window while the launcher says it is resumed; its swipes won't reach the feed")
        }
    }

    private val feedEnabled get() = clientOptions and CLIENT_OPTION_FEED_ENABLED != 0

    private fun addWindow(windowToken: IBinder) {
        resolveGlass()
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
        updateBackdrop()
        ensurePanel()
        FeedDiagnostics.launcherWindowVisible = null
        windowManager.addView(view, lp)
        FeedDiagnostics.windowAdds++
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
        if (progress > 0f) {
            FeedViewMemory.noteClosed()
            repository.feedHidden()
        }
        progress = 0f
        holdStoryTabs(false)
        if (StoryTabs.onClosed === storyTabClosed) StoryTabs.onClosed = null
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
        if (powerSaveListening) {
            GlassPowerSave.removeListener(powerSaveListener)
            powerSaveListening = false
        }
        backdrop?.destroy()
        backdrop = null
        setHostGlass(null)
        FeedDiagnostics.glassMode = ""
        FeedDiagnostics.backdropSource = ""
        scope.cancel()
        FeedDiagnostics.overlayAttached = false
        FeedDiagnostics.progress = 0f
        runCatching { FeedImages.persist(service) }
    }

    /** The service is going (unbound or the launcher died): nothing may outlive it. */
    fun destroy() {
        mainHandler.removeCallbacksAndMessages(null)
        anchor.hide()
        removeWindow("destroyed")
        callback = null
    }

    // ---- Panel ----

    private fun ensurePanel(): FeedPanelView? {
        panel?.let { return it }
        val parent = root ?: return null
        return try {
            val view = FeedPanelView(context, this, glass, liquid)
            view.backdrop = backdrop
            view.setGlass(glass, liquid, hostGlass?.opacity, hostGlass?.tint, hostGlass?.dark, grain)
            parent.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            panel = view
            view.post { if (panel === view) logPanelState("built") }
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
        backdrop?.onWindowSizeChanged()
        when (panelDisplayKey) {
            null -> panelDisplayKey = key
            key -> Unit
            else -> view.post {
                if (root === view && panel != null && panelDisplayKey != displayKey(view)) {
                    // What blurs is decided again for the new screen: a foldable's cover and
                    // inner screens can have different wallpapers (Origami's FoldScreenWallpapers).
                    // The look (glass, opacity) doesn't change with the screen, so the new panel
                    // is built in the same glass state, and the window's blur-behind follows.
                    resolveGlass()
                    updateBackdrop()
                    blurStep = -1
                    updateWindowFlags()
                    rebuildPanel("display ${panelDisplayKey} -> ${displayKey(view)}")
                    updateSystemBars()
                }
            }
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
            // Glass switched in settings, or whether it can blur changed (access, wallpaper,
            // Shizuku), since the panel was built.
            applyGlassLive("before opening")
        }
        val view = ensurePanel() ?: return false
        if (progress > 0f) return true
        // Opening: cards laid out as text whose pictures arrived meanwhile take them before they show.
        FeedImages.reapplyPictures()
        if (FeedViewMemory.takeExpired()) {
            FeedViewMemory.reset()
            FeedImages.forgetLayouts()
            repository.clearStoryHold()
            repository.scrolledDown = false
            // A new view: what you saw last time goes below the new stories (FeedFreshness).
            repository.startNewView()
            view.scrollToTop()
        }
        return true
    }

    // ---- The launcher's drag (startScroll / onScroll / endScroll) ----

    fun onLauncherScrollStart() {
        FeedDiagnostics.lastStartScrollAt = System.currentTimeMillis()
        if (root == null || !feedEnabled) {
            Log.i(FEED_TAG, "overlay: startScroll ignored (window=${root != null} feedEnabled=$feedEnabled)")
            return
        }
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
        repository.fetchIfNoView()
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
        if (p > 0f && !wasShowing) holdStoryTabs(true)
        if (p >= 1f && !wasOpen) onOpened()
        if (p <= 0f && wasShowing) onClosed()
        if (p <= 0f) holdStoryTabs(false)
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
        logPanelState("opened")
        FeedViewMemory.closedAt = 0L
        Log.i(FEED_TAG, "overlay: opened (${root?.width}x${root?.height})")
        // Idempotent: a second "opened" in the same view keeps the same build and order (FeedViewLock).
        repository.feedShown()
        // Shows the stored view; fetches only when nothing is stored at all (FeedPrefetch).
        repository.fetchIfNoView()
        repository.refreshStripIfStale()
        startTimer()
        updateSystemBars()
    }

    private fun onClosed() {
        timerJob?.cancel()
        FeedViewMemory.noteClosed()
        repository.feedHidden()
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
        // The wallpaper copy, once ready, blurs only the wallpaper; the compositor would blur the
        // home screen behind the window too, so it is used only until (or unless) there is a copy.
        // A host that can't blur through the compositor either (wallpaper_capture) gets the copy
        // only, never blur-behind, while the copy loads too.
        val copyOnly = hostGlass?.wallpaperCapture == true && backdrop != null
        val blurOn = glass && windowManager.isCrossWindowBlurEnabled && backdrop?.isReady != true && !copyOnly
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

    /**
     * Status bar and navigation bar icons readable over the feed while it is the window on top,
     * by the same rule as the feed's theme and palette ([FeedDarkness]): the launcher's theme
     * (host glass dark) when it sends one, else the system's night mode.
     */
    private fun updateSystemBars() {
        val view = root ?: return
        val controller = view.windowInsetsController ?: return
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = FeedDarkness.resolve(systemDark, hostGlass?.dark, glass, hostGlass?.tint)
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
        updateBackdropRunning()
    }

    // ---- Glass ----

    /**
     * The glass for the screen the panel is on ([EffectiveGlass]): the look from the settings (ours,
     * overridden by the launcher's host glass), the same on both screens of a foldable; the screen
     * decides only what blurs behind it. Where nothing can blur on this screen (no compositor blur,
     * and a live wallpaper without the Shizuku capture) the scrim is a plain tint at the same
     * opacity, never opaque Material surfaces.
     */
    private fun resolveGlass() {
        val host = hostGlass
        val live = isLiveWallpaper(context, refresh = true)
        FoldScreenWallpapers.note(context, live)
        val compositor = hasCompositorBlur(context)
        val copy = canCopyWallpaper(context)
        val ownEnabled = prefs.glassBlurEnabled.getBlocking()
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val effective = EffectiveGlass.resolve(
            ownEnabled = ownEnabled,
            ownLiquid = prefs.glassBlurStyle.getBlocking() == FeedPrefs.GLASS_STYLE_LIQUID,
            ownRadiusDp = prefs.glassBlurRadius.getBlocking(),
            ownOpacityPercent = store.backgroundOpacity.value,
            // Same darkness as the feed UI and system bars (FeedDarkness), so Origami's theme wins.
            dark = EffectiveGlass.feedDark(systemDark, host, ownEnabled),
            host = host,
            compositorBlur = compositor,
            canCopyWallpaper = copy,
        )
        glass = effective.glass
        liquid = effective.liquid
        grain = effective.grain
        blurSource = effective.blur
        val radius = effective.radiusDp
        copyRadiusDp = radius.coerceAtLeast(1)
        blurRadiusDp = maxOf(radius, MIN_BLUR_DP)
        if (glass && !blurListening) {
            windowManager.addCrossWindowBlurEnabledListener(service.mainExecutor, blurListener)
            blurListening = true
        }
        if (!powerSaveListening) {
            GlassPowerSave.isOn(context)
            GlassPowerSave.addListener(powerSaveListener)
            powerSaveListening = true
        }
        Log.i(
            FEED_TAG,
            "glass: ${if (glass) "on" else "off"} blur=${effective.blur} opacity=${effective.opacity}${if (effective.opacityFromHost) " (launcher)" else ""} " +
                "(compositor=$compositor live=$live copy=$copy screen=${FoldScreenWallpapers.screenOf(context)})",
        )
    }

    /** Takes the launcher's glass for this session (null: ours), for the settings note too. */
    private fun setHostGlass(host: HostGlass?) {
        hostGlass = host
        HostGlass.setActive(host)
        // The host's wallpaper_capture stands in for our live wallpaper capture switch.
        LiveWallpaperCapture.sessionOverride = host?.wallpaperCapture
        FeedDiagnostics.hostGlass = host?.describe() ?: ""
    }

    /**
     * Glass decided again (settings, the host's bundle, what can blur now) and applied to the
     * window and the panel in place: no new panel, so the feed keeps its place and state.
     */
    private fun applyGlassLive(reason: String) {
        if (root == null) return
        val radius = copyRadiusDp
        resolveGlass()
        updateBackdrop(force = radius != copyRadiusDp)
        blurStep = -1
        updateWindowFlags()
        panel?.setGlass(glass, liquid, hostGlass?.opacity, hostGlass?.tint, hostGlass?.dark, grain)
        panel?.invalidate()
        noteGlassMode()
        // The launcher's theme (host glass dark) or tint may have changed: bar icons follow.
        updateSystemBars()
        Log.i(
            FEED_TAG,
            "glass applied ($reason): glass=$glass liquid=$liquid grain=${grain?.let { "${it.texture.wire}@${it.intensity}" } ?: "none"} copyRadius=${copyRadiusDp}dp blurBehindRadius=${blurRadiusDp}dp " +
                "opacity=${hostGlass?.opacity ?: "own"} host=${hostGlass?.describe() ?: "none"}",
        )
    }

    /**
     * Starts, keeps or drops the wallpaper copy to match [glass] and what can be copied now. Never
     * during battery saver (GlassPowerSave, as FeedActivity): the copy, and the Shizuku live
     * wallpaper capture inside it, would keep the GPU busy; the compositor pauses its own blur
     * then too, so the panel keeps its plain tint.
     */
    private fun updateBackdrop(force: Boolean = false) {
        val want = glass && !GlassPowerSave.isOn(context) && canCopyWallpaper(context)
        if (!want || force) {
            backdrop?.destroy()
            backdrop = null
        }
        if (want && backdrop == null) {
            val rtl = isRtl
            backdrop = WallpaperBackdrop(
                context = context,
                blurRadiusPx = copyRadiusDp * density,
                captureWithCompositor = true,
                windowSize = { root?.let { it.width to it.height } ?: (0 to 0) },
                // The -1 page sits beside the launcher's first page: wallpaper offset 0 (1 in RTL).
                wallpaperOffset = if (rtl) 1f else 0f,
            ).also { b ->
                b.onChanged = Runnable {
                    if (backdrop !== b) return@Runnable
                    blurStep = -1
                    updateWindowFlags()
                    panel?.invalidate()
                    noteGlassMode()
                    Log.i(FEED_TAG, "glass: wallpaper copy ${b.sourceName}")
                }
                b.start()
            }
            updateBackdropRunning()
        }
        panel?.backdrop = backdrop
        noteGlassMode()
    }

    /** The copy follows a live wallpaper only while the feed is on screen. */
    private fun updateBackdropRunning() {
        val b = backdrop ?: return
        if (progress > 0f || launcherDrag) b.onResume() else b.onPause()
    }

    private fun noteGlassMode() {
        FeedDiagnostics.glassMode = when {
            !glass -> "off (Material surfaces)"
            GlassPowerSave.isOn(context) -> "plain tint (battery saver)"
            backdrop?.isReady == true -> "wallpaper copy (wallpaper only)"
            windowManager.isCrossWindowBlurEnabled -> "compositor blur-behind" + if (backdrop != null) " until the copy is ready" else ""
            blurSource == EffectiveGlass.Blur.PLAIN_TINT -> "plain tint (nothing can blur on this screen: ${FoldScreenWallpapers.screenOf(context)})"
            else -> "plain tint (blur paused)"
        }
        FeedDiagnostics.backdropSource = backdrop?.sourceName ?: ""
        FeedDiagnostics.glassDrawn = if (!glass) {
            "material"
        } else {
            (if (liquid) "liquid" else "standard") + (grain?.let { " + ${it.texture.wire} grain ${(it.intensity * 100).toInt()}%" } ?: " no grain")
        }
    }

    /**
     * One line describing the panel as built for the current display, so a logcat after a
     * fold/unfold shows what the feed got (Origami's logPanelState): `adb logcat -s EnhancedFeed`.
     */
    fun logPanelState(reason: String) {
        val view = panel ?: return
        try {
            val dm = context.resources.displayMetrics
            val vc = ViewConfiguration.get(view.context)
            val window = runCatching { windowManager.currentWindowMetrics.bounds.let { "${it.width()}x${it.height()}" } }.getOrDefault("?")
            val r = root
            val loc = IntArray(2).also { view.getLocationOnScreen(it) }
            Log.i(
                FEED_TAG,
                "panel $reason: display=${view.display?.displayId ?: -1} key=$panelDisplayKey window=$window " +
                    "root=${r?.width}x${r?.height} panel=${view.width}x${view.height}@${loc[0]},${loc[1]} " +
                    "tx=${view.translationX} hwAccel=${view.isHardwareAccelerated} " +
                    "density=${dm.density} dpi=${dm.densityDpi} lanes=${view.lanes} " +
                    "glass=${view.isGlass} backdrop=${backdrop?.sourceName ?: "none"} maxFling=${vc.scaledMaximumFlingVelocity} " +
                    "minFling=${vc.scaledMinimumFlingVelocity} touchSlop=${vc.scaledTouchSlop} lifecycle=${owners?.lifecycle?.currentState} " +
                    "started=$started resumed=$resumed clockRunning=${view.isFrameClockRunning} " +
                    "progress=$progress visible=${view.visibility == View.VISIBLE} attached=${view.isAttachedToWindow}",
            )
        } catch (t: Throwable) {
            Log.w(FEED_TAG, "panel $reason: state unavailable", t)
        }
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

    /** Times the launcher left the resumed state, for [startFromOverlay]'s check. */
    private var launcherPauses = 0

    private fun applyActivityState(started: Boolean, resumed: Boolean) {
        val wasResumed = this.resumed
        if (wasResumed && !resumed) launcherPauses++
        val wasStarted = this.started
        this.started = started || resumed
        this.resumed = resumed
        updatePanelClock()
        if (resumed && !wasResumed) {
            countDwell("launcher resumed")
            if (backFromSettings) {
                backFromSettings = false
                // Glass, style or radius may have changed in settings: restyled in place, no new
                // panel, so the feed keeps its place.
                if (progress > 0f) applyGlassLive("back from settings")
            }
            if (progress >= 1f) {
                repository.feedShown()
                repository.fetchIfNoView()
                repository.refreshStripIfStale()
                startTimer()
                updateSystemBars()
            }
        }
        if (!resumed && wasResumed) timerJob?.cancel()
        if (!this.started && wasStarted) {
            runCatching { FeedImages.persist(service) }
            // Out of sight with the panel still open: the same list when you come back (FeedViewLock).
            if (progress > 0f) repository.feedHidden(panelClosed = false)
        }
    }

    /** The open story's dwell time, once: the first of the launcher's resume and the tab closing. */
    private fun countDwell(why: String) {
        val item = openedItem ?: return
        openedItem = null
        val ms = SystemClock.elapsedRealtime() - openedAt
        Log.i(FEED_TAG, "overlay: story dwell ${ms}ms ($why)")
        FeedLearning.dwell(store, item, ms)
    }

    /** The Custom Tabs connection, held while the feed shows so a story's tab opens fast. */
    private fun holdStoryTabs(hold: Boolean) {
        if (hold == holdsStoryTabs) return
        holdsStoryTabs = hold
        if (hold) StoryTabs.acquire(service) else StoryTabs.release(service)
    }

    /** While the feed is showing and the launcher resumed: the strip every 2 minutes (25 s during a live match). Stories only on a pull (FeedPrefetch). */
    private fun startTimer() {
        if (timerJob?.isActive == true || !resumed || progress < 1f) return
        timerJob = scope.launch {
            while (isActive) {
                // Live match: every 25 s (Enhanced Glance's live poll), else every 2 minutes.
                delay(repository.stripRefreshDelayMs(STRIP_REFRESH_MS))
                if (!resumed || progress < 1f) break
                repository.refreshStrip()
            }
        }
    }

    // ---- Callbacks to the launcher ----

    /** overlayStatusChanged: bit 0 = attached with content, so the launcher enables its -1 page. */
    private fun reportStatus() {
        // The panel is built on demand (prepareOpen), so a window is enough: reporting 0 while a
        // dropped panel waits to be rebuilt made the launcher disable its -1 page for good.
        val status = if (root != null && feedEnabled) STATUS_ATTACHED else 0
        FeedDiagnostics.workspaceHasOverlay = status == STATUS_ATTACHED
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
        StoryTabs.onClosed = storyTabClosed
        // A Google News story opens the publisher's article when it is known (FeedImages).
        open(FeedImages.shareLink(item), trackDwell = true, story = item)
    }

    // Every activity start from the overlay goes through OverlayActivityStarter (Android 14+
    // background activity launch rules). As in Origami, the feed stays open underneath: coming
    // back to the launcher shows it where it was, and the dwell time of a story counts on return.

    private val anchor by lazy { VisibilityAnchor(service) }
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val hideAnchor = Runnable { anchor.hide() }

    // A story opens full screen in a full-height partial Custom Tab from StoryTabActivity
    // (translucent, its own task), so the launcher never stops being visible and back takes the
    // tab away over the feed instead of playing One UI's return-to-home zoom. Without a Custom Tabs browser: the browser, as before.
    //
    // A link that isn't a story (strip pills: football, F1, weather) must not be credited to a
    // story: it drops any story still waiting for its dwell (stale: neither the launcher's resume
    // nor its tab's close came) and the tab-closed callback, and its tab doesn't report its close.
    fun openUrl(url: String) {
        if (openedItem != null) {
            Log.i(FEED_TAG, "overlay: stale story dwell dropped (another link opened)")
            openedItem = null
        }
        if (StoryTabs.onClosed === storyTabClosed) StoryTabs.onClosed = null
        open(url, trackDwell = false)
    }

    private fun open(url: String, trackDwell: Boolean, story: FeedItem? = null) {
        val uri = Uri.parse(url)
        if (StoryTabs.provider(context) != null) {
            startFromOverlay(StoryTabActivity.intent(context, uri, trackDwell, story), "story in a full-screen Custom Tab")
        } else {
            startFromOverlay(Intent(Intent.ACTION_VIEW, uri), "story in the browser")
        }
    }

    // Settings open translucent (OverlaySettingsActivity), so the launcher and this window stay on
    // screen under them: back uncovers the feed where it was, with no return-to-home transition.
    fun openSettings() {
        backFromSettings = true
        startFromOverlay(FeedSettingsActivity.intent(context, overlay = true), "Feed settings")
    }

    /** The three-dot menu's Settings: the settings home, translucent like [openSettings]. */
    fun openSettingsHome() {
        backFromSettings = true
        startFromOverlay(FeedSettingsActivity.intent(context, overlay = true, route = SettingsDeepLinks.MENU), "Settings")
    }

    fun openInterests() {
        backFromSettings = true
        startFromOverlay(FeedSettingsActivity.interestsIntent(context, overlay = true), "Your interests")
    }

    /** A story's "Mute words…": Muted words on their own, translucent like [openSettings]. */
    fun openMuteWords(title: String) {
        backFromSettings = true
        startFromOverlay(FeedSettingsActivity.muteWordsIntent(context, title, overlay = true), "Muted words")
    }

    /** The strip's "Saved" pill: Saved stories on their own, translucent like [openSettings]. */
    fun openSaved() {
        backFromSettings = true
        startFromOverlay(FeedSettingsActivity.intent(context, overlay = true, route = SettingsDeepLinks.SAVED_PILL), "Saved stories")
    }

    /** Settings were opened from the feed: glass changed there is applied when the launcher resumes. */
    private var backFromSettings = false

    fun startActivityFromFeed(intent: Intent) = startFromOverlay(intent, "share sheet")

    /** Times the feed's window lost focus, for [startFromOverlay]'s check. */
    private var focusLosses = 0

    /** From [OverlayRootView]: an activity that opens over or beside the launcher takes focus. */
    fun onRootWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) focusLosses++
    }

    /**
     * Starts [intent] from the overlay, then checks it really opened ([LaunchCheck]): the launcher
     * paused (full screen), the feed's window lost focus (split screen or pop-up view on the
     * Fold, where the launcher stays resumed), or our own activity is running. With none of
     * those a moment later, Android's background activity launch rules dropped it; the user is
     * told how to allow it.
     */
    private fun startFromOverlay(intent: Intent, what: String) {
        mainHandler.removeCallbacks(hideAnchor)
        OverlayActivityStarter.start(context, intent, what, anchor) { sent ->
            mainHandler.postDelayed(hideAnchor, ANCHOR_KEEP_MS)
            if (!sent) return@start
            // Taken when the start is sent (after the anchor settled), not before.
            val before = LaunchCheck.Before(launcherPauses, focusLosses, root?.hasWindowFocus() == true)
            val target = intent.component?.takeIf { it.packageName == service.packageName }
            mainHandler.postDelayed({
                val after = LaunchCheck.After(
                    attached = root != null,
                    launcherResumed = resumed,
                    launcherPauses = launcherPauses,
                    focusLosses = focusLosses,
                    hasFocus = root?.hasWindowFocus() == true,
                    ownActivityRunning = target != null && ownActivityRunning(target),
                )
                if (LaunchCheck.blocked(before, after)) {
                    onLaunchBlocked(what)
                } else {
                    Log.i(FEED_TAG, "overlay: $what opened ($before -> $after)")
                }
            }, BLOCK_CHECK_MS)
        }
    }

    /** Whether one of our tasks is running with [component] on top (e.g. Feed settings in a pop-up). */
    private fun ownActivityRunning(component: android.content.ComponentName): Boolean = runCatching {
        service.getSystemService(android.app.ActivityManager::class.java).appTasks.any { task ->
            val info = runCatching { task.taskInfo }.getOrNull() ?: return@any false
            info.isRunning && (info.topActivity == component || info.baseActivity == component)
        }
    }.getOrDefault(false)

    private fun onLaunchBlocked(what: String) {
        val reason = "Android blocked opening $what from the launcher overlay (background activity launch)"
        Log.w(FEED_TAG, "overlay: $reason; anchor allowed=${anchor.isAllowed}")
        FeedDiagnostics.error(reason)
        FeedDiagnostics.blockedStarts++
        val text = if (anchor.isAllowed) R.string.feed_launch_blocked_anchor else R.string.feed_launch_blocked
        runCatching { android.widget.Toast.makeText(service, text, android.widget.Toast.LENGTH_LONG).show() }
    }

    companion object {
        /** client_options bit the launcher sets when its feed setting is on. */
        const val CLIENT_OPTION_FEED_ENABLED = 1
        const val STATUS_ATTACHED = 1
        const val OVERLAY_FLAG_ANIMATE = 1
        const val ACTIVITY_STATE_STARTED = 1
        const val ACTIVITY_STATE_RESUMED = 2

        private const val MAX_RECOVERIES = 3
        private const val BLOCK_CHECK_MS = 1_200L
        private const val ANCHOR_KEEP_MS = 2_000L
        private const val SETTLE_MAX_MS = 380f
        private const val DEFAULT_CLOSE_MS = 250
        private const val STRIP_REFRESH_MS = 2 * 60_000L
        private const val VELOCITY_WINDOW_MS = 100L
        private const val BLUR_STEPS = 4
        private const val MIN_BLUR_DP = 64
        private const val DEFAULT_RADIUS_DP = 24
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

    /**
     * The window's visibility: this view's own (VISIBLE or INVISIBLE, never GONE) while the
     * launcher window under it is shown, GONE while that launcher activity is hidden (the system
     * hides child windows with their activity's token).
     */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        overlay.onLauncherWindowVisibility(visibility != View.GONE)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay.onRootConfigurationChanged(newConfig)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        overlay.onRootWindowFocusChanged(hasWindowFocus)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) overlay.onBackInvoked()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
