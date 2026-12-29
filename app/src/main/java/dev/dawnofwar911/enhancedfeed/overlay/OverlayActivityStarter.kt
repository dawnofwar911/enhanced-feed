/*
 * Copyright (c) 2026 dawnofwar911 (Enhanced Feed)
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
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.util.Log
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG

/**
 * Starts activities (settings, stories in Custom Tabs, the share sheet) from the launcher overlay.
 *
 * Origami started them from the launcher activity, which is in front, so nothing could block
 * them. Enhanced Feed is another app, and Android 14+ background activity launch (BAL) rules block
 * it. A log on a Samsung foldable (Android 17) shows why: our overlay window is an application
 * window on the launcher's activity token, so it counts neither as a visible activity
 * (callingUidHasVisibleActivity: false) nor as a non-app visible window
 * (callingUidHasNonAppVisibleWindow: false); BOUND_TOP alone grants nothing, and
 * resultIfPiSenderAllowsBal / resultIfPiCreatorAllowsBal were BAL_BLOCK too, so a PendingIntent we
 * create and send ourselves with the BAL opt-in modes doesn't pass either.
 *
 * What does work:
 * 1. **The host binds with Context.BIND_ALLOW_ACTIVITY_STARTS** (API 34+). Then, while the launcher
 *    is visible, our process may start activities (BAL_ALLOW_BOUND_BY_FOREGROUND). Origami's
 *    LauncherClient must add the flag; see docs/LAUNCHER_INTEGRATION.md. Nothing to do here.
 * 2. **Without the host: "Display over other apps".** When the user has granted it, a 1 x 1
 *    invisible-to-the-eye TYPE_APPLICATION_OVERLAY window ([VisibilityAnchor]) is shown first; a
 *    visible non-app window of our uid is a BAL exemption (BAL_ALLOW_VISIBLE_WINDOW / the SAW
 *    rule), and the start follows once it has been drawn.
 * 3. Every start is still sent as our own PendingIntent with the sender and creator opt-ins
 *    (Android 14+ / 15+), so whichever exemption we hold is passed on; plain start is the fallback.
 *
 * Whether a start was blocked can't be read back; [FeedOverlayWindow] infers it shortly after
 * ([LaunchCheck]: the launcher paused, the feed's window lost focus, or our activity is running)
 * and tells the user what to do if none of those happened.
 */
internal object OverlayActivityStarter {

    private var requestCode = 0
    private val main = Handler(Looper.getMainLooper())

    /** How long the anchor window gets to be drawn and seen by the window manager. */
    private const val ANCHOR_SETTLE_MS = 120L

    /**
     * Starts [intent] in a new task, after showing [anchor] when it can be shown. [onSent] runs once
     * the start has been sent (true) or failed outright (false).
     */
    fun start(context: Context, intent: Intent, what: String, anchor: VisibilityAnchor? = null, onSent: (Boolean) -> Unit = {}) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val newlyShown = anchor?.show() == true
        val send = Runnable { onSent(send(context, intent, what)) }
        if (newlyShown) main.postDelayed(send, ANCHOR_SETTLE_MS) else send.run()
    }

    private fun send(context: Context, intent: Intent, what: String): Boolean {
        val options = senderOptions()
        try {
            val pi = PendingIntent.getActivity(
                context,
                requestCode++ and 0xffff,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_ONE_SHOT,
                creatorOptions(),
            )
            pi.send(context, 0, null, null, null, null, options)
            Log.i(FEED_TAG, "overlay: sent start of $what")
            return true
        } catch (e: Exception) {
            // PendingIntent.CanceledException, or a ROM that refuses the options.
            Log.w(FEED_TAG, "overlay: starting $what through a PendingIntent failed, trying directly", e)
        }
        return try {
            context.startActivity(intent, options)
            Log.i(FEED_TAG, "overlay: started $what directly")
            true
        } catch (e: Exception) {
            Log.w(FEED_TAG, "overlay: couldn't start $what", e)
            FeedDiagnostics.error("couldn't start $what: $e")
            false
        }
    }

    @SuppressLint("NewApi", "WrongConstant")
    private fun mode(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
    } else {
        @Suppress("DEPRECATION")
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
    }

    @SuppressLint("NewApi", "WrongConstant")
    private fun senderOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return ActivityOptions.makeBasic().apply { setPendingIntentBackgroundActivityStartMode(mode()) }.toBundle()
    }

    @SuppressLint("NewApi", "WrongConstant")
    private fun creatorOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        return ActivityOptions.makeBasic().apply { setPendingIntentCreatorBackgroundActivityStartMode(mode()) }.toBundle()
    }
}

/**
 * A 1 x 1 px transparent, untouchable TYPE_APPLICATION_OVERLAY window, shown only around an
 * activity start from the overlay and only when the user granted "Display over other apps". It
 * makes the system see a visible non-app window of ours, which is what Android's background
 * activity launch rules accept when the launcher hasn't bound us with BIND_ALLOW_ACTIVITY_STARTS.
 */
internal class VisibilityAnchor(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private var view: View? = null

    val isAllowed: Boolean get() = Settings.canDrawOverlays(context)

    /** Shows the anchor; true when it was newly added (and needs a moment to be drawn). */
    fun show(): Boolean {
        if (view != null || !isAllowed) return false
        val v = View(context)
        val lp = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "EnhancedFeedAnchor"
            windowAnimations = 0
        }
        return try {
            wm.addView(v, lp)
            view = v
            true
        } catch (e: RuntimeException) {
            Log.w(FEED_TAG, "overlay: couldn't show the start anchor", e)
            false
        }
    }

    fun hide() {
        val v = view ?: return
        view = null
        runCatching { wm.removeViewImmediate(v) }
    }
}
