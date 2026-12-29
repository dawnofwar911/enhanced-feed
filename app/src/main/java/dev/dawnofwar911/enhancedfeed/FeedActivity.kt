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
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedImages
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.feed.FeedLearning
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.FeedViewMemory
import dev.dawnofwar911.enhancedfeed.ui.FeedHost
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
 * blurred wallpaper; the feed's own scrim keeps text readable where blur is off (battery saver).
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

    /** Decided when the window is created (the theme can't change after); a change recreates. */
    private var glassAtCreate = false
    override val isGlass: Boolean get() = glassAtCreate

    private var liquid by mutableStateOf(false)
    override val liquidGlass: Boolean get() = liquid

    /** Story opened in a Custom Tab, for the dwell signal when the feed comes back. */
    private var openedItem: FeedItem? = null
    private var openedAt = 0L

    private val blurListener = Consumer<Boolean> { enabled -> applyBlur(enabled) }
    private var blurListening = false

    override fun onCreate(savedInstanceState: Bundle?) {
        glassAtCreate = prefs.glassBlurEnabled.getBlocking()
        liquid = prefs.glassBlurStyle.getBlocking() == FeedPrefs.GLASS_STYLE_LIQUID
        setTheme(if (glassAtCreate) R.style.Theme_App_Glass else R.style.Theme_App)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (glassAtCreate) {
            windowManager.addCrossWindowBlurEnabledListener(mainExecutor, blurListener)
            blurListening = true
        }
        setContent { FeedScreen(host = this) }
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
        // Away longer than FeedViewMemory.KEEP_MS: back to the top with the freshest ranking.
        if (FeedViewMemory.takeExpired()) {
            FeedViewMemory.reset()
            FeedImages.forgetLayouts()
            repository.clearStoryHold()
            repository.scrolledDown = false
            repository.applyPending()
            scope.launch { runCatching { gridState.scrollToItem(0) } }
        }
        shownState.value = true
    }

    override fun onResume() {
        super.onResume()
        // Glass switched in settings: the window theme has to be made again.
        if (prefs.glassBlurEnabled.getBlocking() != glassAtCreate) {
            recreate()
            return
        }
        liquid = prefs.glassBlurStyle.getBlocking() == FeedPrefs.GLASS_STYLE_LIQUID
        if (glassAtCreate) applyBlur(windowManager.isCrossWindowBlurEnabled)
        openedItem?.let { item ->
            FeedLearning.dwell(store, item, SystemClock.elapsedRealtime() - openedAt)
            openedItem = null
        }
        FeedDiagnostics.lastOpenedAt = System.currentTimeMillis()
        FeedViewMemory.closedAt = 0L
        repository.refreshIfStale()
        repository.refreshStripIfStale()
        startTimer()
    }

    override fun onPause() {
        timerJob?.cancel()
        super.onPause()
    }

    override fun onStop() {
        shownState.value = false
        FeedViewMemory.noteClosed()
        FeedImages.persist(this)
        super.onStop()
    }

    override fun onDestroy() {
        if (blurListening) windowManager.removeCrossWindowBlurEnabledListener(blurListener)
        scope.cancel()
        super.onDestroy()
    }

    /** While the feed is showing: the strip every 2 minutes (live scores), stories when an hour old. */
    private fun startTimer() {
        if (timerJob?.isActive == true) return
        timerJob = scope.launch {
            while (isActive) {
                delay(STRIP_REFRESH_MS)
                repository.refreshStrip()
                repository.refreshIfStale()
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
        openUrl(item.link)
    }

    override fun openUrl(url: String) {
        val uri = Uri.parse(url)
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, uri)
        } catch (e: Exception) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        }
    }

    override fun openSettings() {
        runCatching { startActivity(Intent(this, FeedSettingsActivity::class.java)) }
    }

    private companion object {
        const val STRIP_REFRESH_MS = 2 * 60_000L

        /** The backdrop is blurred this much at least, so a see-through backdrop keeps text readable. */
        const val MIN_BLUR_DP = 64
    }
}
