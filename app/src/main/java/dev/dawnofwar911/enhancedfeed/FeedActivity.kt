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


package dev.dawnofwar911.enhancedfeed

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.dawnofwar911.enhancedfeed.ui.settings.SettingsDeepLinks
import dev.dawnofwar911.enhancedfeed.blur.EffectiveGlass
import dev.dawnofwar911.enhancedfeed.blur.FoldScreenWallpapers
import dev.dawnofwar911.enhancedfeed.blur.GlassPowerSave
import dev.dawnofwar911.enhancedfeed.blur.WallpaperBackdrop
import dev.dawnofwar911.enhancedfeed.blur.canBlurFeed
import dev.dawnofwar911.enhancedfeed.blur.canCopyWallpaper
import dev.dawnofwar911.enhancedfeed.blur.isLiveWallpaper
import dev.dawnofwar911.enhancedfeed.blur.useGlassFallback
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedImages
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.feed.FeedLearning
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.FeedViewMemory
import dev.dawnofwar911.enhancedfeed.feed.SaveStoryReceiver
import dev.dawnofwar911.enhancedfeed.ui.FeedHost
import dev.dawnofwar911.enhancedfeed.ui.FeedTheme
import dev.dawnofwar911.enhancedfeed.setup.FirstRun
import dev.dawnofwar911.enhancedfeed.setup.SetupActivity
import dev.dawnofwar911.enhancedfeed.setup.SetupPrefs
import dev.dawnofwar911.enhancedfeed.setup.WhatsNewAfterUpdate
import androidx.compose.foundation.isSystemInDarkTheme
import dev.dawnofwar911.enhancedfeed.ui.FeedScreen
import java.util.function.Consumer
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The launcher-less reader: Origami's -1 feed as a normal app. It does here what Origami's
 * FoldFeedOverlay did around the feed panel: owns the list's scroll state, refreshes when the feed
 * shows and every [STRIP_REFRESH_MS] while it stays on screen, opens stories in Custom Tabs and
 * feeds the dwell time back into the on-device learning when you come back.
 *
 * Glass: with the glass background on, the window shows the wallpaper and asks the compositor to
 * blur it (window background blur, Android 12+), the standalone equivalent of the launcher's
 * blurred wallpaper. Where the compositor can't blur (window blur off in developer options, or a
 * ROM without it), the feed draws its own blurred copy of the wallpaper instead, as Origami's
 * launcher did ([WallpaperBackdrop]: a static wallpaper with wallpaper access, a live one through
 * the Shizuku capture). With neither (on a foldable that can be one screen only, such as a live
 * wallpaper inside without the capture), the glass stays on with a plain tint at the same
 * "Background opacity", as in battery saver, so the look is the same folded and unfolded
 * ([EffectiveGlass]); only what blurs behind it follows the screen, live on fold/unfold.
 */
class FeedActivity : ComponentActivity(), FeedHost {

    private val repository by lazy { FeedRepository.get(this) }
    private val store by lazy { FeedStore.get(this) }
    private val prefs by lazy { FeedPrefs.get(this) }
    private val scope = MainScope()
    private var timerJob: Job? = null

    override val gridState = LazyStaggeredGridState()

    private val shownState = mutableStateOf(false)
    override val shown: State<Boolean> get() = shownState

    /**
     * Decided when the window is created (the theme can't change after); a change of the setting
     * recreates. Only the setting decides it, never the screen (see [EffectiveGlass]), so the
     * window theme stays right across fold/unfold, which doesn't recreate this activity.
     */
    private var glassAtCreate = false
    private var glassPrefAtCreate = false

    /** The blurred wallpaper copy, only while the compositor can't blur; see [updateBackdrop]. */
    private var backdrop: WallpaperBackdrop? = null
    private var frame: BackdropFrame? = null
    private var backdropDpi = 0
    private val powerSaveListener = Runnable { applyGlassState() }
    override val isGlass: Boolean get() = glassAtCreate

    private var liquid by mutableStateOf(false)
    override val liquidGlass: Boolean get() = liquid

    /** Story opened in a Custom Tab, for the dwell signal when the feed comes back. */
    private var openedItem: FeedItem? = null
    private var openedAt = 0L

    private val blurListener = Consumer<Boolean> { applyGlassState() }
    private var blurListening = false

    override fun onCreate(savedInstanceState: Bundle?) {
        glassPrefAtCreate = prefs.glassBlurEnabled.getBlocking()
        FoldScreenWallpapers.note(this, isLiveWallpaper(this, refresh = true))
        // The setting alone decides the look, whatever this screen can blur (EffectiveGlass).
        glassAtCreate = glassPrefAtCreate
        backdropDpi = resources.configuration.densityDpi
        liquid = prefs.glassBlurStyle.getBlocking() == FeedPrefs.GLASS_STYLE_LIQUID
        setTheme(if (glassAtCreate) R.style.Theme_App_Glass else R.style.Theme_App)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (glassAtCreate) {
            windowManager.addCrossWindowBlurEnabledListener(mainExecutor, blurListener)
            blurListening = true
            GlassPowerSave.isOn(this)
            GlassPowerSave.addListener(powerSaveListener)
        }
        val compose = ComposeView(this).apply {
            setContent {
                FeedScreen(host = this@FeedActivity)
                // Once after an update (switchable in About › Updates).
                FeedTheme(dark = isSystemInDarkTheme()) { WhatsNewAfterUpdate() }
            }
        }
        val root = BackdropFrame(this) { backdrop?.onWindowSizeChanged() }
        root.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame = root
        setContentView(root)
        // A fresh install's first launch: the first-run setup (never for existing users).
        if (savedInstanceState == null && FirstRun.shouldShow(SetupPrefs.state(this))) {
            runCatching { startActivity(SetupActivity.intent(this)) }
        }
    }

    /**
     * Fold/unfold (the activity handles screen size and density itself): the other screen can have
     * another wallpaper (live inside, static outside) and density, so what blurs is decided again
     * here, in place; the glass look and its opacity stay as they are, so nothing flashes.
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        FoldScreenWallpapers.note(this, isLiveWallpaper(this, refresh = true))
        // Folded or unfolded (the activity handles that itself, so no onResume): weather that
        // didn't load yet is tried again.
        repository.refreshStripIfStale()
        if (!glassAtCreate) return
        if (newConfig.densityDpi != backdropDpi) {
            // The copy's blur radius is in pixels of the old density: made again for this one.
            backdropDpi = newConfig.densityDpi
            backdrop?.destroy()
            backdrop = null
            frame?.backdrop = null
        }
        applyGlassState()
        Log.i(FeedDiagnostics.FEED_TAG, "glass: screen ${FoldScreenWallpapers.screenOf(this)}, ${FeedDiagnostics.glassMode}")
    }

    /** Compositor blur on or off (developer option, battery saver): blur radius and the copy. */
    private fun applyGlassState() {
        if (!glassAtCreate || isDestroyed) return
        applyBlur(windowManager.isCrossWindowBlurEnabled)
        updateBackdrop()
    }

    /**
     * Origami's fallback: without compositor blur the feed blurs its own copy of the wallpaper.
     * With the compositor the window's own background blur already shows only the wallpaper, so
     * no copy is kept then.
     */
    private fun updateBackdrop() {
        val want = glassAtCreate && useGlassFallback(this) && canCopyWallpaper(this)
        if (!want) {
            if (backdrop != null) {
                backdrop?.destroy()
                backdrop = null
                frame?.backdrop = null
            }
            noteGlassMode()
            return
        }
        if (backdrop == null) {
            val dp = maxOf(prefs.glassBlurRadius.getBlocking(), MIN_BLUR_DP)
            backdrop = WallpaperBackdrop(
                context = this,
                blurRadiusPx = dp * resources.displayMetrics.density,
                captureWithCompositor = false,
                windowSize = { frame?.let { it.width to it.height } ?: (0 to 0) },
                // An app window over the wallpaper sees it centred.
                wallpaperOffset = 0.5f,
            ).also { b ->
                b.onChanged = Runnable {
                    if (backdrop === b) {
                        frame?.invalidate()
                        noteGlassMode()
                        Log.i(FeedDiagnostics.FEED_TAG, "glass: wallpaper copy ${b.sourceName}")
                    }
                }
                b.start()
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) b.onResume()
            }
            frame?.backdrop = backdrop
        }
        noteGlassMode()
    }

    private fun noteGlassMode() {
        FeedDiagnostics.glassMode = when {
            !glassAtCreate -> "off (Material surfaces)"
            backdrop?.isReady == true -> "wallpaper copy (no compositor blur)"
            windowManager.isCrossWindowBlurEnabled -> "compositor window blur"
            !GlassPowerSave.isOn(this) && !canBlurFeed(this) -> "plain tint (nothing can blur on this screen: ${FoldScreenWallpapers.screenOf(this)})"
            else -> "plain tint (blur paused)"
        }
        FeedDiagnostics.backdropSource = backdrop?.sourceName ?: ""
    }

    /** Blurs the wallpaper behind the window at least [MIN_BLUR_DP], as Origami's feed backdrop was. */
    private fun applyBlur(enabled: Boolean) {
        if (!glassAtCreate) return
        val dp = maxOf(prefs.glassBlurRadius.getBlocking(), MIN_BLUR_DP)
        val px = if (enabled) (dp * resources.displayMetrics.density).roundToInt() else 0
        window.setBackgroundBlurRadius(px)
        Log.i(FeedDiagnostics.FEED_TAG, "glass: blur ${if (enabled) "${dp}dp" else "off (compositor blur disabled)"}")
    }

    override fun onStart() {
        super.onStart()
        FeedDiagnostics.lastOpenAt = System.currentTimeMillis()
        // Cards laid out as text whose pictures arrived meanwhile take them as the feed shows again.
        FeedImages.reapplyPictures()
        // Away longer than FeedViewMemory.KEEP_MS: back to the top with the freshest ranking.
        if (FeedViewMemory.takeExpired()) {
            FeedViewMemory.reset()
            FeedImages.forgetLayouts()
            repository.clearStoryHold()
            repository.scrolledDown = false
            // A new view: what you saw last time goes below the new stories (FeedFreshness).
            repository.startNewView()
            scope.launch { runCatching { gridState.scrollToItem(0) } }
        }
        shownState.value = true
    }

    override fun onResume() {
        super.onResume()
        // Glass switched in settings, or whether it can blur changed (wallpaper access, a live
        // wallpaper, the Shizuku capture): the window theme has to be made again.
        val pref = prefs.glassBlurEnabled.getBlocking()
        FoldScreenWallpapers.note(this, isLiveWallpaper(this, refresh = true))
        if (pref != glassPrefAtCreate) {
            recreate()
            return
        }
        liquid = prefs.glassBlurStyle.getBlocking() == FeedPrefs.GLASS_STYLE_LIQUID
        applyGlassState()
        backdrop?.onResume()
        openedItem?.let { item ->
            FeedLearning.dwell(store, item, SystemClock.elapsedRealtime() - openedAt)
            openedItem = null
        }
        FeedDiagnostics.lastOpenedAt = System.currentTimeMillis()
        FeedViewMemory.closedAt = 0L
        // Idempotent: resuming again in the same view keeps the same build and order (FeedViewLock).
        repository.feedShown()
        // Shows the stored view; fetches only when nothing is stored at all (FeedPrefetch).
        repository.fetchIfNoView()
        repository.refreshStripIfStale()
        startTimer()
    }

    override fun onPause() {
        timerJob?.cancel()
        backdrop?.onPause()
        super.onPause()
    }

    override fun onStop() {
        shownState.value = false
        FeedViewMemory.noteClosed()
        repository.feedHidden()
        FeedImages.persist(this)
        super.onStop()
    }

    override fun onDestroy() {
        if (blurListening) windowManager.removeCrossWindowBlurEnabledListener(blurListener)
        GlassPowerSave.removeListener(powerSaveListener)
        backdrop?.destroy()
        backdrop = null
        scope.cancel()
        super.onDestroy()
    }

    /** While the feed is showing: the strip every 2 minutes (25 s during a live match). Stories only on a pull (FeedPrefetch). */
    private fun startTimer() {
        if (timerJob?.isActive == true) return
        timerJob = scope.launch {
            while (isActive) {
                // Live match: every 25 s (Enhanced Glance's live poll), else every 2 minutes.
                delay(repository.stripRefreshDelayMs(STRIP_REFRESH_MS))
                repository.refreshStrip()
            }
        }
    }

    // ---- FeedHost ----

    override fun openStory(item: FeedItem) {
        // First, so the learning nudge below doesn't reorder the list behind the story.
        repository.noteStoryOpened()
        FeedLearning.opened(store, item)
        openedItem = item
        openedAt = SystemClock.elapsedRealtime()
        // A Google News story opens the publisher's article when it is known (FeedImages).
        val uri = Uri.parse(FeedImages.shareLink(item))
        try {
            // The tab's menu has "Save story" (SaveStoryReceiver).
            val builder = SaveStoryReceiver.addMenuItem(this, CustomTabsIntent.Builder().setShowTitle(true), item)
            builder.build().launchUrl(this, uri)
        } catch (e: Exception) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        }
    }

    override fun openUrl(url: String) {
        val uri = Uri.parse(url)
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, uri)
        } catch (e: Exception) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        }
    }

    override fun startActivityFromFeed(intent: Intent) {
        runCatching { startActivity(intent) }
    }

    override fun openSettings() {
        runCatching { startActivity(FeedSettingsActivity.intent(this)) }
    }

    override fun openSettingsHome() {
        runCatching { startActivity(FeedSettingsActivity.intent(this, route = SettingsDeepLinks.MENU)) }
    }

    override fun openInterests() {
        runCatching { startActivity(FeedSettingsActivity.interestsIntent(this)) }
    }

    override fun openMuteWords(title: String) {
        runCatching { startActivity(FeedSettingsActivity.muteWordsIntent(this, title)) }
    }

    override fun openSaved() {
        runCatching { startActivity(FeedSettingsActivity.intent(this, route = SettingsDeepLinks.SAVED_PILL)) }
    }

    private companion object {
        const val STRIP_REFRESH_MS = 2 * 60_000L

        /** The backdrop is blurred this much at least, so a see-through backdrop keeps text readable. */
        const val MIN_BLUR_DP = 64
    }
}

/** The activity's root: draws the wallpaper copy (when there is one) behind the feed. */
@SuppressLint("ViewConstructor")
private class BackdropFrame(context: Context, private val onSize: () -> Unit) : FrameLayout(context) {
    var backdrop: WallpaperBackdrop? = null
        set(value) {
            field = value
            setWillNotDraw(value == null)
            invalidate()
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onSize()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        runCatching { backdrop?.drawSlice(canvas, this) }
            .onFailure { Log.w(FeedDiagnostics.FEED_TAG, "glass: drawing the wallpaper copy failed", it) }
    }
}
