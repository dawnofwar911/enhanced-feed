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

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RecordingCanvas
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import dev.blurengine.mrsluffy.core.BlurBackend
import dev.blurengine.mrsluffy.core.BlurConfig
import dev.blurengine.mrsluffy.core.blurConfig
import dev.blurengine.mrsluffy.platform.BitmapImage
import dev.blurengine.mrsluffy.platform.DeviceCapabilitiesDetector
import dev.blurengine.mrsluffy.platform.SoftwareBlurBackend
import dev.blurengine.mrsluffy.render.BlurBackendSelector
import java.util.WeakHashMap
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A blurred copy of the wallpaper that the feed draws itself: Origami's HomeBackdrop, adapted to
 * a feed that is not inside the launcher.
 *
 * Origami's launcher blurred the wallpaper once (blur-engine, on the CPU) and kept it in a
 * [RenderNode] that its glass surfaces drew slices of when the compositor couldn't blur. The feed
 * does the same, for two reasons:
 * - **Fallback**: without compositor blur (developer option off, or a ROM without it) glass still
 *   blurs, as in Origami.
 * - **Wallpaper only** (launcher overlay): the overlay is a window above the launcher, so the
 *   compositor's blur-behind would blur the sliding home screen too. The copy holds only the
 *   wallpaper, so the overlay prefers it whenever it can have one.
 *
 * A static wallpaper needs wallpaper access ("All files access"); a live one is captured through
 * Shizuku ([LiveWallpaperCapture]): frame by frame ([LiveWallpaperStream]), or twice a second if
 * frames don't work. Captures run only while the feed shows ([onResume] / [onPause]).
 *
 * Differences from HomeBackdrop: one backdrop per feed window instead of one per launcher; the
 * wallpaper offset is not reported by another app's launcher, so it is the one the launcher's first
 * page uses ([wallpaperOffset], 0 left-to-right); and no depth blur (the feed has no drawer).
 */
class WallpaperBackdrop(
    private val context: Context,
    /** Blur radius of the copy, in pixels. */
    private val blurRadiusPx: Float,
    /** Whether a live wallpaper is captured even when the compositor could blur it (overlay). */
    private val captureWithCompositor: Boolean,
    /** The feed window's size in pixels, or 0 x 0 before it is laid out. */
    private val windowSize: () -> Pair<Int, Int>,
    /** The wallpaper offset (0 to 1) of the launcher page the feed sits next to. */
    private val wallpaperOffset: Float = 0f,
) {

    private val node = RenderNode("FeedWallpaperBackdrop")
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var bitmap: Bitmap? = null
    private var panWidth = 0
    private var offset = wallpaperOffset

    // Window size the copy was rendered for; a different size needs a new copy.
    private var renderedWidth = 0
    private var renderedHeight = 0
    private var generation = 0
    private var destroyed = false

    /** Called on the main thread when the backdrop becomes ready, changes or goes. */
    var onChanged: Runnable? = null

    /** Whether there is a blurred wallpaper to draw. */
    val isReady: Boolean get() = bitmap != null || streamReady

    /** Follows a live wallpaper frame by frame; see [startStream]. */
    private var stream: LiveWallpaperStream? = null
    private var streamWidth = 0
    private var streamHeight = 0
    private var streamReady = false
    private var streamFailed = false

    /** Whether the first load hasn't finished yet. */
    var isLoading = false
        private set

    /** Where the copy came from, for diagnostics: none, static, capture or stream. */
    val sourceName: String
        get() = when {
            streamReady -> "live stream"
            bitmap != null && fromCapture -> "live capture"
            bitmap != null -> "static copy"
            isLoading -> "loading"
            else -> "none"
        }

    // Views that draw a slice, with the window-to-view matrix their slice was recorded with.
    private val hosts = WeakHashMap<View, Matrix>()
    private val tmpMatrix = Matrix()

    private var observedRoot: View? = null
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        invalidateMovedHosts()
        true
    }

    private val colorsListener = WallpaperManager.OnColorsChangedListener { _, which ->
        // Colors change with the wallpaper; reload the copy.
        if (which and WallpaperManager.FLAG_SYSTEM != 0) load()
    }

    private val handler = Handler(Looper.getMainLooper())

    /** Whether the feed shows; a captured live wallpaper only refreshes meanwhile. */
    private var resumed = false
    private var fromCapture = false
    private var captureMode = false
    private var capturing = false

    private val refreshCapture = Runnable {
        if (destroyed || !resumed) return@Runnable
        if (capturing) scheduleCaptureRefresh() else load()
    }

    // The capture service connected, or capture was allowed or revoked.
    private val captureListener = Runnable {
        if (destroyed) return@Runnable
        if (usesCapture()) {
            if (LiveWallpaperCapture.isConnected) {
                if (!capturing && resumed) load()
            } else {
                LiveWallpaperCapture.connect(context)
            }
        } else if (fromCapture) {
            generation++
            apply(null, 0, 0)
        }
    }

    fun start() {
        WallpaperManager.getInstance(context)
            .addOnColorsChangedListener(colorsListener, Handler(Looper.getMainLooper()))
        LiveWallpaperCapture.init(context)
        LiveWallpaperCapture.addListener(captureListener)
        load()
    }

    /**
     * The feed is showing: loads again if access was granted since the last try, drops the copy
     * if it was revoked, and keeps a captured live wallpaper moving.
     */
    fun onResume() {
        if (destroyed) return
        resumed = true
        if (usesCapture()) {
            val s = stream
            if (s != null) {
                s.resume()
            } else if (!capturing) {
                load()
            }
            return
        }
        val access = hasWallpaperAccess(context)
        when {
            isReady && (!access || fromCapture) -> {
                generation++
                apply(null, 0, 0)
                if (access) load()
            }

            !isReady && !isLoading && access -> load()
        }
    }

    /** The feed is hidden: stop refreshing a captured live wallpaper. */
    fun onPause() {
        resumed = false
        handler.removeCallbacks(refreshCapture)
        stream?.pause()
    }

    private fun startStream(width: Int, height: Int, radiusPx: Float) {
        stream?.let {
            if (streamWidth == width && streamHeight == height) {
                if (resumed) it.resume()
                return
            }
        }
        stopStream()
        generation++
        handler.removeCallbacks(refreshCapture)
        captureMode = false
        val factor = (radiusPx / 3f).toInt().coerceIn(1, 4)
        streamWidth = width
        streamHeight = height
        stream = LiveWallpaperStream(
            width = width,
            height = height,
            scale = 1f / factor,
            blurRadius = radiusPx / factor,
            frameRate = { LiveWallpaperCapture.frameRate(context) },
            listener = object : LiveWallpaperStream.Listener {
                override fun onFirstFrame() = showStream(width, height)

                override fun onFrame() {
                    observedRoot?.invalidate()
                    hosts.keys.toList().forEach { it.invalidate() }
                }

                override fun onFailed() {
                    Log.w(TAG, "No live wallpaper frames; capturing twice a second instead")
                    stopStream()
                    streamFailed = true
                    load()
                }
            },
        ).also { if (resumed) it.resume() }
    }

    private fun showStream(width: Int, height: Int) {
        val old = bitmap
        bitmap = null
        old?.recycle()
        streamReady = true
        fromCapture = true
        renderedWidth = width
        renderedHeight = height
        panWidth = 0
        destRect.set(0f, 0f, width.toFloat(), height.toFloat())
        node.setPosition(0, 0, width, height)
        recordNode()
        updateTranslation()
        isLoading = false
        invalidateHosts()
        onChanged?.run()
    }

    private fun stopStream() {
        stream?.stop()
        stream = null
        streamReady = false
    }

    /**
     * Whether the wallpaper is live and the user allowed it to be captured through Shizuku. Origami
     * captured only when the compositor couldn't blur; the overlay captures either way, since the
     * compositor can't blur the wallpaper alone from a window above the launcher.
     */
    private fun usesCapture(): Boolean = isLiveWallpaper(context, refresh = true) &&
        (captureWithCompositor || !hasCompositorBlur(context)) && LiveWallpaperCapture.canCapture(context)

    private fun scheduleCaptureRefresh() {
        handler.removeCallbacks(refreshCapture)
        if (!destroyed && resumed && captureMode) handler.postDelayed(refreshCapture, CAPTURE_INTERVAL_MS)
    }

    /** The window changed size (fold/unfold, rotation): render a new copy. */
    fun onWindowSizeChanged() {
        val (width, height) = windowSize()
        if (width <= 0 || height <= 0) return
        if (width == renderedWidth && height == renderedHeight) return
        if (!isReady && !isLoading) {
            load()
            return
        }
        generation++
        apply(null, 0, 0)
        load()
    }

    private fun invalidateHosts() {
        hosts.keys.toList().forEach { it.invalidate() }
        hosts.clear()
    }

    private fun load() {
        if (destroyed) return
        val capture = usesCapture()
        if (!(capture || (!isLiveWallpaper(context) && hasWallpaperAccess(context)))) {
            finishLoading()
            return
        }
        val (width, height) = windowSize()
        if (width <= 0 || height <= 0) {
            // Loaded once the window is laid out; see onWindowSizeChanged.
            finishLoading()
            return
        }
        val radiusPx = blurRadiusPx
        if (!isReady) isLoading = true
        if (capture && !LiveWallpaperCapture.isConnected) {
            // captureListener loads once the service is up.
            LiveWallpaperCapture.connect(context)
            handler.postDelayed({ if (!isReady && !LiveWallpaperCapture.isConnected) finishLoading() }, CONNECT_TIMEOUT_MS)
            return
        }
        if (capture && !streamFailed) {
            startStream(width, height, radiusPx)
            return
        }
        val gen = ++generation
        capturing = capture
        captureMode = capture
        EXECUTOR.execute {
            val result = try {
                if (capture) renderCapture(width, height, radiusPx) else render(width, height, radiusPx)
            } catch (t: Throwable) {
                Log.w(TAG, "Wallpaper backdrop unavailable", t)
                null
            }
            handler.post {
                if (gen != generation || destroyed) {
                    result?.bitmap?.recycle()
                    return@post
                }
                capturing = false
                if (windowSize() != (width to height)) {
                    result?.bitmap?.recycle()
                    load()
                } else if (result != null && !result.fromCapture && !hasWallpaperAccess(context)) {
                    result.bitmap.recycle()
                    apply(null, 0, 0)
                } else if (result == null && capture && isReady) {
                    // One capture failed, for example while the wallpaper was hidden; keep the last.
                    scheduleCaptureRefresh()
                } else if (result != null && result.fromCapture && fromCapture && isReady) {
                    swapFrame(result)
                    scheduleCaptureRefresh()
                } else {
                    apply(result, width, height)
                    scheduleCaptureRefresh()
                }
            }
        }
    }

    private class Rendered(
        val bitmap: Bitmap,
        val fullWidth: Int,
        val top: Int,
        val fullHeight: Int,
        val fromCapture: Boolean = false,
    )

    /** A blurred capture of the live wallpaper as shown now; it fills the window, nothing to pan. */
    private fun renderCapture(width: Int, height: Int, radiusPx: Float): Rendered? {
        val factor = (radiusPx / 3f).toInt().coerceIn(1, 4)
        val w = ceil(width / factor.toFloat()).toInt()
        val h = ceil(height / factor.toFloat()).toInt()
        val shot = LiveWallpaperCapture.capture(w) ?: return null
        val small = if (shot.width == w && shot.height == h) {
            shot
        } else {
            Bitmap.createScaledBitmap(shot, w, h, true).also { if (it !== shot) shot.recycle() }
        }
        val blurred = blur(small, radiusPx / factor, log = false)
        if (blurred !== small) small.recycle()
        return Rendered(blurred, width, 0, height, fromCapture = true)
    }

    private fun swapFrame(result: Rendered) {
        val old = bitmap
        bitmap = result.bitmap
        recordNode()
        if (old != null && old !== bitmap) old.recycle()
        hosts.keys.toList().forEach { it.invalidate() }
    }

    @SuppressLint("MissingPermission")
    private fun render(width: Int, height: Int, radiusPx: Float): Rendered? {
        val wm = WallpaperManager.getInstance(context)
        if (wm.wallpaperInfo != null) return null
        val drawable = try {
            wm.drawable
        } catch (e: SecurityException) {
            Log.w(TAG, "Wallpaper access denied", e)
            null
        } ?: return null
        val dw = drawable.intrinsicWidth
        val dh = drawable.intrinsicHeight
        if (dw <= 0 || dh <= 0) return null

        // Cover the screen like the system wallpaper does: extra width pans with the offset.
        val scale = max(width / dw.toFloat(), height / dh.toFloat())
        val fullWidth = max(width, (dw * scale).roundToInt())
        val fullHeight = max(height, (dh * scale).roundToInt())
        val top = (height - fullHeight) / 2

        // A strong blur has no fine detail, so it is blurred, kept and drawn at a reduced size.
        val factor = (radiusPx / 3f).toInt().coerceIn(1, 4)
        val small = Bitmap.createBitmap(
            ceil(fullWidth / factor.toFloat()).toInt(),
            ceil(fullHeight / factor.toFloat()).toInt(),
            Bitmap.Config.ARGB_8888,
        )
        Canvas(small).apply {
            scale(1f / factor, 1f / factor)
            drawable.setBounds(0, 0, fullWidth, fullHeight)
            drawable.draw(this)
        }
        val blurred = blur(small, radiusPx / factor)
        if (blurred !== small) small.recycle()
        return Rendered(blurred, fullWidth, top, fullHeight)
    }

    private fun blur(source: Bitmap, radius: Float, log: Boolean = true): Bitmap {
        val config = blurConfig(BlurConfig()) {
            this.radius = radius
            downsample = 1
        }
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val input = BitmapImage(source)
        val out = BitmapImage(output)
        val caps = DeviceCapabilitiesDetector.detect(context)
        // Once per wallpaper, off the main thread, on a small image: the CPU backend is fast
        // enough and gives the same result everywhere. The library's pick is a fallback.
        val backends = sequence<() -> BlurBackend> {
            yield { SoftwareBlurBackend.fastFactory.create().also { it.initialize(config) } }
            yield { BlurBackendSelector().selectAndInitialize(config, caps) }
        }
        for (create in backends) {
            val backend = try {
                create()
            } catch (t: Throwable) {
                Log.w(TAG, "Blur backend unavailable", t)
                continue
            }
            try {
                if (!backend.supports(input, out)) continue
                backend.render(input, out)
                if (!isOpaque(output)) {
                    Log.w(TAG, "Blur backend ${backend.id} returned an empty image")
                    output.eraseColor(0)
                    continue
                }
                if (log) Log.d(TAG, "Wallpaper blurred with ${backend.id}, ${output.width}x${output.height}, radius $radius")
                return output
            } catch (t: Throwable) {
                Log.w(TAG, "Blur backend ${backend.id} failed", t)
            } finally {
                backend.release()
            }
        }
        output.recycle()
        throw IllegalStateException("No blur backend could blur the wallpaper")
    }

    /** Where the bitmap is drawn in the node, in window pixels. */
    private val destRect = RectF()

    /** Records the node from the bitmap or the live frame (display lists drop in the background). */
    private fun recordNode() {
        val live = stream.takeIf { streamReady }
        val bmp = bitmap
        if (live == null && bmp == null) return
        val canvas = node.beginRecording()
        try {
            if (live != null) {
                live.draw(canvas, destRect.width(), destRect.height())
            } else if (bmp != null) {
                canvas.drawBitmap(bmp, null, destRect, paint)
            }
        } finally {
            node.endRecording()
        }
    }

    private fun isOpaque(bitmap: Bitmap): Boolean {
        val w = bitmap.width - 1
        val h = bitmap.height - 1
        val points = listOf(w / 2 to h / 2, w / 4 to h / 4, 3 * w / 4 to 3 * h / 4, 0 to 0, w to h)
        return points.all { (x, y) -> android.graphics.Color.alpha(bitmap.getPixel(x, y)) > 0 }
    }

    private fun apply(result: Rendered?, width: Int, height: Int) {
        stopStream()
        val old = bitmap
        fromCapture = result?.fromCapture == true
        if (result == null) {
            bitmap = null
            renderedWidth = 0
            renderedHeight = 0
            node.discardDisplayList()
        } else {
            bitmap = result.bitmap
            renderedWidth = width
            renderedHeight = height
            panWidth = result.fullWidth - width
            destRect.set(0f, result.top.toFloat(), result.fullWidth.toFloat(), (result.top + result.fullHeight).toFloat())
            node.setPosition(0, 0, result.fullWidth, result.top + result.fullHeight)
            recordNode()
            updateTranslation()
        }
        if (old != null && old !== bitmap) old.recycle()
        isLoading = false
        invalidateHosts()
        onChanged?.run()
    }

    private fun finishLoading() {
        if (!isLoading) return
        isLoading = false
        onChanged?.run()
    }

    private fun updateTranslation() {
        val tx = -offset * panWidth
        node.translationX = tx
        // At home the system draws the wallpaper at its max zoom scale (config_wallpaperMaxScale);
        // a capture already shows it as the system scaled it.
        val scale = if (fromCapture) 1f else maxWallpaperScale
        node.pivotX = renderedWidth / 2f - tx
        node.pivotY = renderedHeight / 2f
        node.scaleX = scale
        node.scaleY = scale
    }

    /**
     * Draws the part of the backdrop behind [host] into [canvas], at [alpha]. Returns false when
     * there is nothing to draw, so the caller can fall back to the compositor blur.
     */
    fun drawSlice(canvas: Canvas, host: View, alpha: Float = 1f): Boolean {
        if (!isReady || !host.isAttachedToWindow) return false
        if (alpha <= 0f) return true
        if (canvas !is RecordingCanvas) return drawSliceSoftware(canvas, host, alpha)
        if (!node.hasDisplayList()) recordNode()
        stream?.ensureRecorded()
        val matrix = hosts.getOrPut(host) { Matrix() }
        matrix.reset()
        host.transformMatrixToLocal(matrix)
        observe(host.rootView)
        val save = if (alpha < 1f) {
            canvas.saveLayerAlpha(0f, 0f, host.width.toFloat(), host.height.toFloat(), (alpha * 255).roundToInt())
        } else {
            canvas.save()
        }
        canvas.concat(matrix)
        canvas.drawRenderNode(node)
        canvas.restoreToCount(save)
        return true
    }

    private fun drawSliceSoftware(canvas: Canvas, host: View, alpha: Float): Boolean {
        val bmp = bitmap ?: return false
        tmpMatrix.reset()
        host.transformMatrixToLocal(tmpMatrix)
        val save = canvas.save()
        canvas.concat(tmpMatrix)
        canvas.translate(node.translationX, node.translationY)
        canvas.scale(node.scaleX, node.scaleY, node.pivotX, node.pivotY)
        val previous = paint.alpha
        paint.alpha = (alpha * 255).roundToInt()
        canvas.drawBitmap(bmp, null, destRect, paint)
        paint.alpha = previous
        canvas.restoreToCount(save)
        return true
    }

    private fun observe(root: View) {
        if (observedRoot === root) return
        observedRoot?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnPreDrawListener(preDraw)
        observedRoot = root
        root.viewTreeObserver.addOnPreDrawListener(preDraw)
    }

    /** A slice is recorded with its view's position; a view that moved (the sliding panel) redraws. */
    private fun invalidateMovedHosts() {
        if (hosts.isEmpty()) return
        val entries = hosts.entries.iterator()
        while (entries.hasNext()) {
            val (view, recorded) = entries.next()
            if (!view.isAttachedToWindow) {
                entries.remove()
                continue
            }
            tmpMatrix.reset()
            view.transformMatrixToLocal(tmpMatrix)
            if (tmpMatrix != recorded) view.invalidate()
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        generation++
        runCatching { WallpaperManager.getInstance(context).removeOnColorsChangedListener(colorsListener) }
        LiveWallpaperCapture.removeListener(captureListener)
        handler.removeCallbacksAndMessages(null)
        stopStream()
        observedRoot?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnPreDrawListener(preDraw)
        observedRoot = null
        hosts.clear()
        node.discardDisplayList()
        bitmap?.recycle()
        bitmap = null
    }

    companion object {
        private const val TAG = "FeedBackdrop"

        /** How often a captured live wallpaper is taken again while the feed shows. */
        private const val CAPTURE_INTERVAL_MS = 500L

        /** How long to wait for the capture service before giving up on this load. */
        private const val CONNECT_TIMEOUT_MS = 3_000L

        private val EXECUTOR = Executors.newSingleThreadExecutor { r -> Thread(r, "FeedBackdrop").apply { isDaemon = true } }

        /**
         * The system wallpaper's scale at zoom 0 (config_wallpaperMaxScale, 1.1 on AOSP). 1 when
         * the platform doesn't say, which means no zoom.
         */
        private val maxWallpaperScale: Float by lazy {
            try {
                val res = android.content.res.Resources.getSystem()
                @SuppressLint("DiscouragedApi")
                val id = res.getIdentifier("config_wallpaperMaxScale", "dimen", "android")
                if (id != 0) res.getFloat(id).takeIf { it >= 1f } ?: 1f else 1f
            } catch (t: Throwable) {
                1f
            }
        }
    }
}
