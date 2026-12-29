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

package dev.dawnofwar911.enhancedfeed.overlay

import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import com.google.android.libraries.launcherclient.ILauncherOverlay
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG
import dev.dawnofwar911.enhancedfeed.feed.FeedStore

/**
 * The -1 screen provider launchers bind to (action com.android.launcher3.WINDOW_OVERLAY, data
 * app://<launcher package>:<uid>?v=<api>&cv=<client version>), as Lawnchair/Origami's
 * LauncherClient does. Each binding gets its own [FeedOverlayWindow]; the binder calls arrive on
 * binder threads and are posted, in order, to the main thread.
 */
class FeedOverlayService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    /** One per launcher (bind intent data), so one launcher unbinding never affects another. */
    private val bindings = mutableMapOf<String, OverlayBinding>()

    override fun onBind(intent: Intent?): IBinder {
        val client = describe(intent)
        Log.i(FEED_TAG, "overlay: bound by $client")
        FeedDiagnostics.overlaySelected = true
        // Settings > Launcher: which launcher has the feed as its -1 page (app://<package>:<uid>).
        intent?.data?.host?.substringBefore(':')?.let { runCatching { FeedStore.get(this).noteLauncher(it) } }
        val key = intent?.data?.toString().orEmpty()
        // Android caches the binder per bind intent while this service lives, so a launcher that
        // binds again after unbinding can be handed the binder it had before. Bindings are
        // therefore never left dead: an existing one is reset to a fresh window and handed back.
        bindings[key]?.let { existing ->
            existing.reset("bound again by $client")
            return existing
        }
        val binding = OverlayBinding(client)
        bindings[key] = binding
        return binding
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(FEED_TAG, "overlay: unbound by ${intent?.data?.host ?: "?"}")
        // The window goes, the binder stays usable: if this service outlives the unbind (another
        // launcher still bound, or the system keeps it), the launcher's next bind is handed this
        // same binder without onBind, and it must work. True asks for onRebind then.
        bindings[intent?.data?.toString().orEmpty()]?.reset("unbound")
        FeedDiagnostics.overlayUnbinds++
        return true
    }

    override fun onRebind(intent: Intent?) {
        val key = intent?.data?.toString().orEmpty()
        Log.i(FEED_TAG, "overlay: rebound by ${describe(intent)} (reusing its binder)")
        FeedDiagnostics.overlaySelected = true
        bindings[key]?.reset("rebound")
    }

    override fun onDestroy() {
        // onDestroy runs on the main thread, so each window is torn down right here: anything
        // posted to [handler] would be dropped by the removeCallbacksAndMessages below (it used to
        // drop this very cleanup, leaking the window, the blur listener, the wallpaper copy and
        // the death link). Binder calls still queued are dropped after it, as they are now moot.
        bindings.values.forEach { it.destroyNow() }
        bindings.clear()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun describe(intent: Intent?): String =
        intent?.data?.let { "${it.host ?: "?"}${it.query?.let { q -> " ($q)" } ?: ""}" } ?: "unknown launcher"

    /**
     * ILauncherOverlay for one launcher. Asynchronous calls go to the main thread; the few
     * synchronous ones answer at once (no voice search, no search session, always has content).
     */
    private inner class OverlayBinding(private val client: String) : ILauncherOverlay.Stub() {

        @Volatile private var destroyed = false
        private var deathLink: Pair<IBinder, IBinder.DeathRecipient>? = null

        /** The window state for this launcher; replaced by [reset], never left dead. */
        private var overlay = FeedOverlayWindow(this@FeedOverlayService, client)

        private fun main(block: FeedOverlayWindow.() -> Unit) {
            if (destroyed) return
            handler.post {
                if (destroyed) return@post
                try {
                    overlay.block()
                } catch (e: RuntimeException) {
                    // One bad call must not take the launcher's -1 page (or this app) down.
                    Log.e(FEED_TAG, "overlay: call failed", e)
                    FeedDiagnostics.error("overlay call failed: $e")
                }
            }
        }

        /**
         * Service going: nothing more is accepted, and the window and its state go now, on the
         * calling (main) thread, not posted, so the service's handler clear can't skip it.
         */
        fun destroyNow() {
            check(Looper.myLooper() == Looper.getMainLooper()) { "destroyNow off the main thread" }
            destroyed = true
            unlinkDeath()
            try {
                overlay.destroy()
            } catch (e: RuntimeException) {
                Log.e(FEED_TAG, "overlay: cleanup on service destroy failed", e)
            }
        }

        /**
         * Unbound (or bound again): the old window and its state go, and the next windowAttached
         * starts from scratch on a fresh [FeedOverlayWindow]. Calls already queued before this run
         * on the old one, in order, so nothing from before the reset leaks into the new one.
         */
        fun reset(reason: String) {
            if (destroyed) return
            handler.post {
                if (destroyed) return@post
                unlinkDeath()
                Log.i(FEED_TAG, "overlay: reset for $client ($reason)")
                overlay.destroy()
                overlay = FeedOverlayWindow(this@FeedOverlayService, client)
            }
        }

        /** Cleans up when the launcher process dies without calling windowDetached. */
        private fun linkDeath(cb: ILauncherOverlayCallback?) {
            val binder = cb?.asBinder() ?: return
            if (deathLink?.first === binder) return
            unlinkDeath()
            val recipient = IBinder.DeathRecipient {
                handler.post { if (!destroyed) overlay.removeWindow("launcher died") }
            }
            try {
                binder.linkToDeath(recipient, 0)
                deathLink = binder to recipient
            } catch (e: Exception) {
                Log.w(FEED_TAG, "overlay: launcher already gone", e)
            }
        }

        private fun unlinkDeath() {
            deathLink?.let { (binder, recipient) -> runCatching { binder.unlinkToDeath(recipient, 0) } }
            deathLink = null
        }

        override fun windowAttached(lp: WindowManager.LayoutParams?, cb: ILauncherOverlayCallback?, flags: Int) = main {
            linkDeath(cb)
            attach(lp, cb, flags)
        }

        override fun windowAttached2(bundle: Bundle?, cb: ILauncherOverlayCallback?) {
            bundle?.classLoader = WindowManager.LayoutParams::class.java.classLoader
            val lp = bundle?.let { b -> runCatching { parcelable<WindowManager.LayoutParams>(b, "layout_params") }.getOrNull() }
            // Read here for completeness; the window follows the launcher's configuration itself.
            bundle?.let { b -> runCatching { parcelable<Configuration>(b, "configuration") } }
            val options = bundle?.getInt("client_options", 0) ?: 0
            // A launcher's own glass settings (dev.dawnofwar911.glass.*), see HostGlass.
            val host = runCatching { HostGlass.from(bundle) }.getOrNull()
            // Exactly what arrived, for diagnostics: every glass key with its type and value.
            val raw = runCatching { HostGlass.describeRaw(bundle) }.getOrElse { "unreadable (${it.javaClass.simpleName})" }
            main {
                linkDeath(cb)
                attach(lp, cb, options, host, raw)
            }
        }

        override fun windowDetached(isChangingConfigurations: Boolean) = main {
            unlinkDeath()
            detach(isChangingConfigurations)
        }

        override fun startScroll() = main { this.onLauncherScrollStart() }
        override fun onScroll(progress: Float) = main { this.onLauncherScroll(progress) }
        override fun endScroll() = main { this.onLauncherScrollEnd() }
        override fun openOverlay(flags: Int) = main { this.openOverlay(flags) }
        override fun closeOverlay(flags: Int) = main { this.closeOverlay(flags) }
        override fun onPause() = main { this.onPause() }
        override fun onResume() = main { this.onResume() }
        override fun setActivityState(flags: Int) = main { this.setActivityState(flags) }

        override fun requestVoiceDetection(start: Boolean) = Unit
        override fun getVoiceSearchLanguage(): String = "en"
        override fun isVoiceDetectionRunning(): Boolean = false
        override fun hasOverlayContent(): Boolean = true
        override fun unusedMethod() = Unit
        override fun startSearch(data: ByteArray?, bundle: Bundle?): Boolean = false
    }

}

private inline fun <reified T : android.os.Parcelable> parcelable(bundle: Bundle, key: String): T? =
    if (Build.VERSION.SDK_INT >= 33) {
        bundle.getParcelable(key, T::class.java)
    } else {
        @Suppress("DEPRECATION")
        bundle.getParcelable(key)
    }
