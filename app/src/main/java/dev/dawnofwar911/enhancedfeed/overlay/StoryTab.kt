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

import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsCallback
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsSession

/**
 * The Custom Tab a story from the launcher's -1 page opens in: full screen, like Google Discover,
 * yet without hiding the launcher.
 *
 * A normal Custom Tab is an opaque activity: it hides the launcher, and the feed's window with it
 * (a child window of the launcher's activity), so coming back is One UI's return-to-home
 * transition: the wallpaper flashes and the whole feed zooms in again. The tab is therefore asked
 * for as a partial Custom Tab whose height is the whole window: Chrome clamps it to the display
 * height, so it covers the screen like any full-screen tab, but its window is the translucent
 * partial-tab window, so the launcher underneath never stops being visible and back simply takes
 * the tab away over the feed, where it was. Fixed height (no resizing into a sheet), square
 * corners, and the feed behind isn't touchable. No side sheet is asked for, so the unfolded inner
 * screen is full screen too.
 *
 * A browser without partial Custom Tabs ignores the extras and opens its ordinary full-screen tab:
 * the story still opens, with the old return-to-home transition.
 */
internal object StoryTab {
    data class Spec(
        /** Initial height, px: the whole window, which the browser clamps to its full height. */
        val heightPx: Int,
        val resizeBehavior: Int = CustomTabsIntent.ACTIVITY_HEIGHT_FIXED,
        val cornerRadiusDp: Int = 0,
    )

    /** The tab for a window [windowHeightPx] high (system bars included). */
    fun spec(windowHeightPx: Int): Spec = Spec(heightPx = windowHeightPx.coerceAtLeast(1))

    /**
     * The tab for [uri]; [session] (when bound) makes it open faster. [provider] is the Custom Tabs
     * browser ([StoryTabs.provider]): without a session the intent would otherwise carry no
     * package, so a link an app has claimed (YouTube, Reddit, BBC) opened that app instead of the
     * tab, and an app that starts in its own task answered startActivityForResult with
     * RESULT_CANCELED at once (a bogus ~0 ms dwell). A session's own browser wins ([packageFor]).
     */
    fun intent(
        uri: Uri,
        spec: Spec,
        session: CustomTabsSession?,
        provider: String? = null,
        configure: ((CustomTabsIntent.Builder) -> Unit)? = null,
    ): Intent {
        val b = builder(spec, session)
        configure?.invoke(b)
        val intent = b.build().intent.setData(uri)
        packageFor(intent.`package`, provider)?.let { intent.setPackage(it) }
        return intent
    }

    /** The package the story's intent is pinned to: the bound session's browser, else [provider]. */
    fun packageFor(sessionPackage: String?, provider: String?): String? =
        sessionPackage?.takeIf { it.isNotEmpty() } ?: provider?.takeIf { it.isNotEmpty() }

    /**
     * A tab's result this soon after the start is not the reader closing it: another app took the
     * link (or the start bounced). Its dwell is left to the launcher's resume.
     */
    const val IMMEDIATE_RESULT_MS = 1_000L

    fun isImmediateResult(elapsedMs: Long): Boolean = elapsedMs < IMMEDIATE_RESULT_MS

    fun builder(spec: Spec, session: CustomTabsSession?): CustomTabsIntent.Builder =
        (if (session != null) CustomTabsIntent.Builder(session) else CustomTabsIntent.Builder())
            .setShowTitle(true)
            .setInitialActivityHeightPx(spec.heightPx, spec.resizeBehavior)
            .setToolbarCornerRadiusDp(spec.cornerRadiusDp)
            .setBackgroundInteractionEnabled(false)

    /** The browser's [CustomTabsCallback.onActivityLayout] state, for the log and the debug report. */
    fun layoutName(state: Int): String = when (state) {
        CustomTabsCallback.ACTIVITY_LAYOUT_STATE_BOTTOM_SHEET -> "partial, initial height"
        CustomTabsCallback.ACTIVITY_LAYOUT_STATE_BOTTOM_SHEET_MAXIMIZED -> "partial, full height"
        CustomTabsCallback.ACTIVITY_LAYOUT_STATE_SIDE_SHEET -> "side sheet"
        CustomTabsCallback.ACTIVITY_LAYOUT_STATE_SIDE_SHEET_MAXIMIZED -> "side sheet, full width"
        CustomTabsCallback.ACTIVITY_LAYOUT_STATE_FULL_SCREEN -> "ordinary full-screen tab (launcher hidden)"
        else -> "unknown ($state)"
    }
}
