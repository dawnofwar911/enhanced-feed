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

import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.platform.LocalContext
import dev.dawnofwar911.enhancedfeed.feed.FeedItem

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

    /** Liquid glass style: brighter top rims on cards and pills. */
    val liquidGlass: Boolean

    fun openStory(item: FeedItem)

    fun openUrl(url: String)

    fun openSettings()

    /**
     * Where the pill row is, in the feed's root coordinates (null when there is none). The launcher
     * overlay leaves horizontal swipes there to the pills instead of closing the feed.
     */
    fun onStripBounds(bounds: android.graphics.Rect?) = Unit
}

/** Material 3 with the wallpaper's dynamic colours, light or dark (Origami used the launcher theme). */
@Composable
fun FeedTheme(dark: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = scheme, content = content)
}
