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
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsSession
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * How a story opened from the launcher's -1 page is shown: a partial Custom Tab, which the
 * browser draws in a translucent window over its caller, so the launcher (and the feed's window
 * on it) never stops being visible and closing the story is not a return-to-home transition.
 *
 * - Narrow window (the Fold's cover screen, portrait): a bottom sheet almost to the top, leaving
 *   [TOP_GAP_DP] of the feed above it, with the browser's drag handle (drag up to fill the screen,
 *   down or back to close).
 * - Window at least [SIDE_SHEET_BREAKPOINT_DP] wide (the unfolded inner screen, or the cover
 *   screen in landscape): a side sheet on the end edge, [SIDE_SHEET_FRACTION] of the width (at
 *   least [MIN_SIDE_SHEET_DP]), with the feed showing beside it and a maximise button.
 *
 * The browser decides bottom or side sheet from the breakpoint; [isSideSheet] mirrors it for the
 * log. A browser without partial Custom Tabs ignores these extras and opens a normal full-screen
 * tab (as before). The values are worked out in [spec], a pure function, so they can be tested.
 */
internal object StorySheet {
    /** Feed left showing above the bottom sheet, under the status bar. */
    const val TOP_GAP_DP = 48
    /** The lowest breakpoint browsers accept (smaller values are raised to it). */
    const val SIDE_SHEET_BREAKPOINT_DP = 600
    const val SIDE_SHEET_FRACTION = 0.6f
    const val MIN_SIDE_SHEET_DP = 480
    /** Largest toolbar corner radius Chrome allows. */
    const val CORNER_RADIUS_DP = 16

    data class Spec(
        /** Initial height of the bottom sheet, px. */
        val heightPx: Int,
        /** Initial width of the side sheet, px. */
        val widthPx: Int,
        val breakpointDp: Int = SIDE_SHEET_BREAKPOINT_DP,
        val cornerRadiusDp: Int = CORNER_RADIUS_DP,
    )

    /**
     * The sheet for a window of [windowWidthPx] x [windowHeightPx] (the whole window, system bars
     * included) whose status bar (or cutout) takes [topInsetPx] at the top.
     */
    fun spec(windowWidthPx: Int, windowHeightPx: Int, topInsetPx: Int, density: Float): Spec {
        val d = if (density > 0f) density else 1f
        val gap = (TOP_GAP_DP * d).roundToInt()
        // Browsers raise anything under half the height to half; never ask for less.
        val height = (windowHeightPx - topInsetPx.coerceAtLeast(0) - gap).coerceAtLeast(windowHeightPx / 2).coerceAtLeast(1)
        val width = max((windowWidthPx * SIDE_SHEET_FRACTION).roundToInt(), (MIN_SIDE_SHEET_DP * d).roundToInt())
            .coerceAtMost(windowWidthPx).coerceAtLeast(1)
        return Spec(heightPx = height, widthPx = width)
    }

    /** Whether a browser following [Spec.breakpointDp] shows a side sheet in this window. */
    fun isSideSheet(windowWidthPx: Int, density: Float, spec: Spec): Boolean =
        windowWidthPx / (if (density > 0f) density else 1f) >= spec.breakpointDp

    /** The partial Custom Tab for [uri]; [session] (when bound) makes the tab faster to open. */
    fun intent(uri: Uri, spec: Spec, session: CustomTabsSession?): Intent =
        builder(spec, session).build().intent.setData(uri)

    fun builder(spec: Spec, session: CustomTabsSession?): CustomTabsIntent.Builder =
        (if (session != null) CustomTabsIntent.Builder(session) else CustomTabsIntent.Builder())
            .setShowTitle(true)
            .setInitialActivityHeightPx(spec.heightPx, CustomTabsIntent.ACTIVITY_HEIGHT_ADJUSTABLE)
            .setInitialActivityWidthPx(spec.widthPx)
            .setActivitySideSheetBreakpointDp(spec.breakpointDp)
            .setActivitySideSheetPosition(CustomTabsIntent.ACTIVITY_SIDE_SHEET_POSITION_END)
            .setActivitySideSheetDecorationType(CustomTabsIntent.ACTIVITY_SIDE_SHEET_DECORATION_TYPE_SHADOW)
            .setActivitySideSheetRoundedCornersPosition(CustomTabsIntent.ACTIVITY_SIDE_SHEET_ROUNDED_CORNERS_POSITION_TOP)
            .setActivitySideSheetMaximizationEnabled(true)
            .setToolbarCornerRadiusDp(spec.cornerRadiusDp)
            // The feed beside or above the sheet isn't live: a tap there would bring the launcher
            // to the front over the story (and open another one under it).
            .setBackgroundInteractionEnabled(false)
}
