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


package dev.dawnofwar911.enhancedfeed.ui

import android.content.Intent
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.ui.theme.FeedShapes
import dev.dawnofwar911.enhancedfeed.ui.theme.FeedTypography
import dev.dawnofwar911.enhancedfeed.ui.theme.rememberAppColorScheme

/**
 * What the feed UI needs from whatever shows it. In Origami this was the launcher's overlay
 * (FoldFeedOverlay) and its panel view; here it is [dev.dawnofwar911.enhancedfeed.FeedActivity]
 * and the launcher overlay window ([dev.dawnofwar911.enhancedfeed.overlay.FeedOverlayWindow]).
 */
interface FeedHost {
    /** The story list's scroll state, owned by the host so recomposition never resets it. */
    val gridState: LazyStaggeredGridState

    /** Whether the feed is fully shown; menus close when it stops being. */
    val shown: State<Boolean>

    /** Frosted glass over the blurred wallpaper (Origami's Glass & blur), else Material surfaces. */
    val isGlass: Boolean

    /**
     * Liquid glass style: Origami's liquid layers on cards and pills (frosted fill, top gloss,
     * inner glow, rim and corner speculars; [origamiGlassLayers]).
     */
    val liquidGlass: Boolean

    /**
     * The launcher's grain over the glass (host glass `texture`, e.g. Origami's paper grain), or
     * null for none. Read in composition: a change redraws the feed live.
     */
    val glassGrain: dev.dawnofwar911.enhancedfeed.blur.GlassGrainSpec? get() = null

    /**
     * The scrim opacity (0..1) the launcher asked for (host glass), or null for our own
     * "Background opacity" setting. Read in composition: a change redraws the feed live.
     */
    val glassOpacity: Float? get() = null

    /** The scrim tint (ARGB) the launcher asked for, or null for our default tint. */
    val glassTint: Int? get() = null

    /**
     * The launcher's light/dark theme (host glass dev.dawnofwar911.glass.dark), or null to follow
     * the system's night mode. Read in composition: a change restyles the feed live.
     */
    val hostDark: Boolean? get() = null

    fun openStory(item: FeedItem)

    fun openUrl(url: String)

    /** "Customise": the settings' "Your feed" page (home behind it). */
    fun openSettings()

    /** The three-dot menu's "Settings": the settings home (categories); back returns to the feed. */
    fun openSettingsHome() = openSettings()

    /** Saved stories (the strip's "Saved" pill, the snackbar's View): back returns to the feed. */
    fun openSaved() = openSettings()

    /** "Your interests" (feed learning v2), from "Why this story?"; settings when the host can't. */
    fun openInterests() = openSettings()

    /** A story's "Mute words…": Muted words with [title]'s names offered; back returns to the feed. */
    fun openMuteWords(title: String) = openSettings()

    /**
     * Starts [intent] (the share sheet) from the feed. The launcher overlay sends it in a way
     * Android's background activity launch rules allow; the activity starts it normally.
     */
    fun startActivityFromFeed(intent: Intent)

    /**
     * Where the pill row is, in the feed's root coordinates (null when there is none). The launcher
     * overlay leaves horizontal swipes there to the pills instead of closing the feed.
     */
    fun onStripBounds(bounds: android.graphics.Rect?) = Unit

    /**
     * The finger's velocity at the last release as the host measured it itself (px/s, positive
     * scrolls towards later cards), or null when it has none or the release is too old. Read once.
     * The launcher overlay measures it (Origami's FeedPanelView.takeReleaseVelocity) for
     * [FeedFlingBehavior]; the activity leaves Compose's own velocity alone.
     */
    fun takeReleaseVelocity(): Float? = null

    /** The story grid laid out [lanes] lanes (1 on the cover screen, 2 inside), for the log. */
    fun onLanes(lanes: Int) = Unit

    /** Lanes the grid laid out last, 0 before the first layout. */
    val lanes: Int get() = 0
}

/**
 * Origami's LawnchairTheme for the feed: Material 3 Expressive with Origami's Google Sans Flex
 * typography and shapes, so headlines, pills and buttons have Origami's font, weights and corners.
 * Colours: System by default (ui/theme/SystemColorScheme.kt): the system tonal palettes mapped like
 * Origami's default "System" accent, read from this window's context and recomputed on configuration
 * change. Look › Colours › Use launcher's colours switches to Origami's published scheme while Origami
 * is the home app (ui/theme/LauncherColorScheme.kt).
 */
@Composable
fun FeedTheme(dark: Boolean, content: @Composable () -> Unit) {
    val scheme = rememberAppColorScheme(dark, rememberColourPref())
    MaterialExpressiveTheme(
        colorScheme = scheme,
        typography = FeedTypography,
        shapes = FeedShapes,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/** The stored colour setting (FeedPrefs.colourSource), read before the first frame. */
@Composable
internal fun rememberColourPref(): String {
    val context = LocalContext.current
    val pref = remember { FeedPrefs.get(context).colourSource }
    val initial = remember { pref.getBlocking() }
    val value by pref.flow.collectAsState(initial = initial)
    return value
}
