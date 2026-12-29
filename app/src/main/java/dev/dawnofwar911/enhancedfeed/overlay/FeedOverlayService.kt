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
import android.os.Bundle
import android.os.IBinder
import android.view.WindowManager
import com.google.android.libraries.launcherclient.ILauncherOverlay
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback

/**
 * The -1 screen provider launchers bind to (action com.android.launcher3.WINDOW_OVERLAY).
 * Scaffold: answers the protocol but reports no content, so a launcher that binds it keeps its
 * own page. Milestone 2 attaches a window over the launcher and draws the feed in it.
 */
class FeedOverlayService : Service() {

    private val binder = object : ILauncherOverlay.Stub() {
        override fun startScroll() {}
        override fun onScroll(progress: Float) {}
        override fun endScroll() {}
        override fun windowAttached(lp: WindowManager.LayoutParams?, cb: ILauncherOverlayCallback?, flags: Int) {}
        override fun windowDetached(isChangingConfigurations: Boolean) {}
        override fun closeOverlay(flags: Int) {}
        override fun onPause() {}
        override fun onResume() {}
        override fun openOverlay(flags: Int) {}
        override fun requestVoiceDetection(start: Boolean) {}
        override fun getVoiceSearchLanguage(): String = "en"
        override fun isVoiceDetectionRunning(): Boolean = false
        override fun hasOverlayContent(): Boolean = false
        override fun windowAttached2(bundle: Bundle?, cb: ILauncherOverlayCallback?) {}
        override fun unusedMethod() {}
        override fun setActivityState(flags: Int) {}
        override fun startSearch(data: ByteArray?, bundle: Bundle?): Boolean = false
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
