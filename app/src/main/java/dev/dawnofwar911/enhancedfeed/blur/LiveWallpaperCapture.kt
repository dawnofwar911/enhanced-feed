/*
 * Copyright 2026, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedfeed.blur

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.Display
import dev.dawnofwar911.enhancedfeed.BuildConfig
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

/**
 * Copies a live wallpaper through Shizuku so glass can blur it, ported from Origami. A live
 * wallpaper animates in its own window, which an app can't read; the shell user that Shizuku runs
 * as can, see [WallpaperCaptureService]. Nothing here needs launcher privileges: Shizuku runs the
 * capture service for whichever app holds its permission, so it works the same for Enhanced Feed.
 *
 * Opt-in: the user turns it on in Settings > Look, which asks for the Shizuku permission.
 */
object LiveWallpaperCapture {

    private const val TAG = "LiveWallpaperCapture"
    private const val PERMISSION_REQUEST = 7809
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val SHIZUKU_DOWNLOAD = "https://shizuku.rikka.app/download/"

    @Volatile
    private var service: IWallpaperCapture? = null
    private var binding = false
    private var initialized = false
    private var appContext: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Called on the main thread when [canCapture] or [isConnected] may have changed. */
    private val listeners = CopyOnWriteArraySet<Runnable>()

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, WallpaperCaptureService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("glass_capture")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
            binding = false
            if (binder == null || !binder.pingBinder()) return
            service = IWallpaperCapture.Stub.asInterface(binder)
            notifyChanged()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            binding = false
            service = null
            notifyChanged()
        }
    }

    /** Remembers the app context the setting is read from. Safe to call often. */
    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        init()
    }

    private fun init() {
        if (initialized) return
        initialized = true
        try {
            Shizuku.addBinderReceivedListenerSticky { notifyChanged() }
            Shizuku.addBinderDeadListener {
                binding = false
                service = null
                notifyChanged()
            }
            Shizuku.addRequestPermissionResultListener { requestCode, result ->
                if (requestCode != PERMISSION_REQUEST) return@addRequestPermissionResultListener
                val context = appContext ?: return@addRequestPermissionResultListener
                scope.launch {
                    FeedPrefs.get(context).glassLiveWallpaperCapture.set(result == PackageManager.PERMISSION_GRANTED)
                    notifyChanged()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Shizuku listeners unavailable", t)
        }
    }

    /** Whether the Shizuku service is running, so it can be asked for permission. */
    fun isShizukuRunning(): Boolean {
        init()
        return try {
            Shizuku.pingBinder() && !Shizuku.isPreV11()
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * The fix for "Needs Shizuku", which is outside this app: opens Shizuku so it can be started, or
     * its download page when it isn't installed (the manifest's `<queries>` lists its package).
     */
    fun openShizuku(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            ?: Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_DOWNLOAD))
        runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Frame rates to offer for the capture: 30 and each refresh rate the display supports. */
    fun frameRateChoices(context: Context): List<Int> {
        val display = displayOf(context) ?: return listOf(30, 60)
        val supported = display.supportedModes.map { it.refreshRate.roundToInt() }
        return (supported + 30).filter { it >= 30 }.distinct().sorted()
    }

    /**
     * Frames per second to capture: the chosen rate, but never faster than the display shows
     * frames right now. 0, the default, follows the display.
     */
    fun frameRate(context: Context): Float {
        val display = displayOf(context)?.refreshRate?.takeIf { it > 1f } ?: 60f
        val chosen = FeedPrefs.get(context).glassLiveWallpaperFps.getBlocking()
        return if (chosen > 0) minOf(chosen.toFloat(), display) else display
    }

    private fun displayOf(context: Context): Display? = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)

    /** Whether Enhanced Feed holds the Shizuku permission. */
    fun hasPermission(): Boolean = isShizukuRunning() &&
        try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (t: Throwable) {
            false
        }

    /**
     * The launcher's say on capture for the current overlay session (host glass
     * dev.dawnofwar911.glass.wallpaper_capture), or null for our own setting.
     */
    @Volatile var sessionOverride: Boolean? = null

    /** Whether capture is turned on (here, or by the launcher) and Shizuku allows it. */
    fun canCapture(context: Context): Boolean {
        init(context)
        val on = sessionOverride ?: FeedPrefs.get(context).glassLiveWallpaperCapture.getBlocking()
        return on && hasPermission()
    }

    /** Whether the capture service is connected and [capture] can return frames. */
    val isConnected: Boolean get() = service != null

    /** Asks Shizuku for permission; the result turns the setting on or off. Main thread. */
    fun requestPermission(context: Context) {
        init(context)
        if (!isShizukuRunning()) return
        try {
            Shizuku.requestPermission(PERMISSION_REQUEST)
        } catch (t: Throwable) {
            Log.w(TAG, "Shizuku permission request failed", t)
        }
    }

    /** Starts the capture service if capture is allowed and it isn't running. Main thread. */
    fun connect(context: Context) {
        if (service != null || binding || !canCapture(context)) return
        binding = true
        try {
            Shizuku.bindUserService(userServiceArgs, connection)
        } catch (t: Throwable) {
            binding = false
            Log.w(TAG, "Couldn't start the wallpaper capture service", t)
        }
    }

    /** Stops the capture service, when the setting is turned off. Main thread. */
    fun disconnect() {
        binding = false
        if (service == null) return
        service = null
        try {
            Shizuku.unbindUserService(userServiceArgs, connection, true)
        } catch (t: Throwable) {
            Log.w(TAG, "Couldn't stop the wallpaper capture service", t)
        }
        notifyChanged()
    }

    /** The wallpaper as shown now, at most [maxWidth] wide, or null. Blocks; not the main thread. */
    fun capture(maxWidth: Int): Bitmap? {
        val s = service ?: return null
        return try {
            s.capture(maxWidth)
        } catch (e: RemoteException) {
            Log.w(TAG, "Wallpaper capture failed", e)
            null
        }
    }

    /**
     * The current wallpaper frame, [width] by [height] scaled by [scale], as a GPU buffer the
     * caller closes. Null when the device can't capture frames. Blocks; not the main thread.
     */
    fun captureFrame(width: Int, height: Int, scale: Float): HardwareBuffer? {
        val s = service ?: return null
        return try {
            s.captureFrame(width, height, scale)
        } catch (e: RemoteException) {
            Log.w(TAG, "Wallpaper frame capture failed", e)
            null
        }
    }

    fun addListener(listener: Runnable) {
        listeners.add(listener)
    }

    fun removeListener(listener: Runnable) {
        listeners.remove(listener)
    }

    private fun notifyChanged() {
        main.post { listeners.forEach { it.run() } }
    }
}
