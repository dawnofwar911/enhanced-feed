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

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.view.WindowManager
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArraySet

/*
 * The parts of Origami's GlassBlur.kt the feed's glass depends on: whether the compositor can blur,
 * whether the wallpaper is live, battery saver, wallpaper access and which screen of a foldable
 * the feed is on. Origami read these for the launcher; here they're read for the feed's window.
 */

/**
 * Whether the wallpaper is live. A live wallpaper animates in its own window and can't be read as
 * an image, so only a Shizuku capture can copy it (LiveWallpaperCapture). Cached for a moment.
 */
fun isLiveWallpaper(context: Context, refresh: Boolean = false): Boolean {
    val now = android.os.SystemClock.uptimeMillis()
    if (refresh || now - liveWallpaperCheckedAt > LIVE_WALLPAPER_CACHE_MS) {
        liveWallpaper = try {
            WallpaperManager.getInstance(context.applicationContext).wallpaperInfo != null
        } catch (t: Throwable) {
            false
        }
        liveWallpaperCheckedAt = now
    }
    return liveWallpaper
}

@Volatile private var liveWallpaper = false

@Volatile private var liveWallpaperCheckedAt = Long.MIN_VALUE / 2
private const val LIVE_WALLPAPER_CACHE_MS = 2_000L

/**
 * Whether the window compositor can blur behind a window. Battery saver turns it off only for a
 * while, and glass shows its plain tint meanwhile, so it counts as available then.
 */
fun hasCompositorBlur(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val wm = context.getSystemService(WindowManager::class.java) ?: return false
    return wm.isCrossWindowBlurEnabled || (GlassPowerSave.isOn(context) && deviceHasWindowBlur(context))
}

/**
 * Whether this device can blur behind windows at all (API 31+, supported by the ROM). Battery
 * saver only pauses it, so it doesn't count here.
 */
fun deviceHasWindowBlur(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    return try {
        // Hidden in the SDK; read by reflection, as Origami read it directly.
        Class.forName("android.view.CrossWindowBlurListeners").getField("CROSS_WINDOW_BLUR_SUPPORTED").getBoolean(null)
    } catch (t: Throwable) {
        context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
    }
}

/**
 * Whether the app may read the static wallpaper (WallpaperManager.getDrawable). Apps targeting
 * Android 13+ need "All files access" for it, the same access Origami asks for; a launcher has no
 * special right here, so this works the same in a separate app.
 */
fun hasWallpaperAccess(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = Environment.isExternalStorageManager()

/**
 * Whether the feed's glass can blur its own copy of the wallpaper: a static wallpaper with
 * wallpaper access, or a live one with the Shizuku capture on.
 */
fun canCopyWallpaper(context: Context): Boolean =
    if (isLiveWallpaper(context)) LiveWallpaperCapture.canCapture(context) else hasWallpaperAccess(context)

/**
 * Origami's canBlurLauncherSurfaces for the feed: glass has a way to blur, the window compositor
 * or the cached wallpaper copy. Without either the feed keeps its Material surfaces.
 */
fun canBlurFeed(context: Context): Boolean = hasCompositorBlur(context) || canCopyWallpaper(context)

/**
 * Battery saver state, which turns every glass blur off (the surfaces keep a plain tint). The
 * system compositor follows it on its own; the wallpaper copy reads it here. Main thread.
 */
object GlassPowerSave {
    @Volatile
    private var on = false
    private var registered = false
    private val listeners = CopyOnWriteArraySet<Runnable>()

    @JvmStatic
    fun isOn(context: Context): Boolean {
        if (!registered) register(context.applicationContext)
        return on
    }

    fun addListener(listener: Runnable) {
        listeners.add(listener)
    }

    fun removeListener(listener: Runnable) {
        listeners.remove(listener)
    }

    private fun register(app: Context) {
        registered = true
        val power = app.getSystemService(PowerManager::class.java) ?: return
        on = power.isPowerSaveMode
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val now = power.isPowerSaveMode
                if (now == on) return
                on = now
                listeners.forEach { it.run() }
            }
        }
        ContextCompat.registerReceiver(
            app,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
    }
}

/**
 * Whether glass should use the wallpaper copy instead of the compositor right now: the compositor
 * can't blur behind the window (window blur unsupported or turned off in developer options), and
 * battery saver is off. With battery saver on, surfaces keep a plain tint instead.
 */
fun useGlassFallback(context: Context): Boolean {
    if (GlassPowerSave.isOn(context)) return false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val wm = context.getSystemService(WindowManager::class.java)
    return wm?.isCrossWindowBlurEnabled != true
}

/**
 * Whether the wallpaper was live on each screen of a foldable, ported from Origami. The cover and
 * inner screens can have different wallpapers (a static one outside, a live one inside), so glass
 * can blur on one screen and need the live wallpaper capture on the other. The feed notes what it
 * finds on each screen (when it opens and after a fold/unfold), so Feed settings opened on one
 * screen can still say what the other needs.
 */
object FoldScreenWallpapers {
    private const val PREFS = "fold_glass_screens"

    enum class Screen { COVER, INNER }

    /** The screen [context] is on now: the inner screen is the large one (600 dp and wider). */
    fun screenOf(context: Context): Screen =
        if (context.resources.configuration.smallestScreenWidthDp >= 600) Screen.INNER else Screen.COVER

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Records whether the wallpaper on the screen [context] is on is live. */
    fun note(context: Context, live: Boolean) {
        val key = screenOf(context).name
        val p = prefs(context)
        if (!p.contains(key) || p.getBoolean(key, false) != live) p.edit().putBoolean(key, live).apply()
    }

    /** Whether the wallpaper was live the last time the feed was on [screen], or null if never seen. */
    fun wasLive(context: Context, screen: Screen): Boolean? {
        val p = prefs(context)
        return if (p.contains(screen.name)) p.getBoolean(screen.name, false) else null
    }
}
