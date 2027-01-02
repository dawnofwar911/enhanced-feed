/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.max
import kotlin.math.min
import android.provider.ContactsContract
import android.text.format.DateFormat
import androidx.core.text.util.LocalePreferences
import androidx.compose.ui.graphics.RectangleShape
import dev.dawnofwar911.enhancedfeed.blur.GlassGrainSpec
import dev.dawnofwar911.enhancedfeed.feed.TemperatureUnit
import dev.dawnofwar911.enhancedfeed.feed.Units
import dev.dawnofwar911.enhancedfeed.feed.UnitsSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.SpeakerNotesOff
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.platform.LocalLayoutDirection
import dev.dawnofwar911.enhancedfeed.feed.FeedCluster
import dev.dawnofwar911.enhancedfeed.feed.FeedImages
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.feed.FeedLearning
import dev.dawnofwar911.enhancedfeed.feed.FeedParser
import dev.dawnofwar911.enhancedfeed.feed.FeedRepository
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.feed.FeedStrip
import dev.dawnofwar911.enhancedfeed.feed.ReadingFont
import dev.dawnofwar911.enhancedfeed.feed.ReadingStyle
import dev.dawnofwar911.enhancedfeed.feed.StoryLanguage
import dev.dawnofwar911.enhancedfeed.feed.TopStories
import dev.dawnofwar911.enhancedfeed.feed.ReadingAdds
import androidx.compose.material.icons.rounded.AutoAwesome
import dev.dawnofwar911.enhancedfeed.feed.PictureSize
import dev.dawnofwar911.enhancedfeed.learning.StorySubjects
import dev.dawnofwar911.enhancedfeed.learning.WhyThis
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material3.HorizontalDivider
import dev.dawnofwar911.enhancedfeed.ui.theme.AtkinsonHyperlegible
import dev.dawnofwar911.enhancedfeed.feed.FeedViewMemory
import dev.dawnofwar911.enhancedfeed.feed.StripItem
import dev.dawnofwar911.enhancedfeed.glance.GlanceF1
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballClock
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.delay
import dev.dawnofwar911.enhancedfeed.learning.ImpressionTracker
import dev.dawnofwar911.enhancedfeed.feed.SeenDivider
import dev.dawnofwar911.enhancedfeed.feed.PendingStories
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import dev.dawnofwar911.enhancedfeed.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CardShape = RoundedCornerShape(24.dp)
private val PillShape = RoundedCornerShape(percent = 50)
private val Papaya = Color(0xFFFF8000)

/**
 * How cards look: frosted glass over the blurred wallpaper, or Material 3 surfaces. [grain] is the
 * launcher's texture over its glass (Origami's film or paper grain), drawn over the scrim and on
 * every card and pill, as Origami draws it on each glass surface; null for none.
 */
private data class FeedLook(val glass: Boolean, val liquid: Boolean, val grain: GlassGrainSpec? = null)

/**
 * The feed's colours, all derived from the background the feed itself draws, never from the
 * launcher's workspace text colour. With glass on, the background is the blurred wallpaper under
 * a strong [scrim] (dark 80% or light 88%), so even an unblurred white or black wallpaper ends up
 * a calm, near-solid surface; without glass it is the Material surface.
 *
 * Surfaces (glass): dark cards are 14% white with a 19% white rim and pills 16% white, which keeps
 * a card at >= 1.44:1 against the page over any wallpaper. Light cards are 94% white (pills 98%)
 * over a slightly grey scrim (#D8DBE1 at 88%) with an 8% black rim, >= 1.31:1 even over a white
 * wallpaper.
 *
 * Text: headlines are the full text colour. Secondary text (date/weather, snippet, source and age,
 * pill detail) starts at 80% and is raised until it reads at 7:1 on the page, a card and a pill
 * over a mid-grey wallpaper (the usual blurred case), and never below 4.5:1 over the worst
 * wallpaper (white under the dark scrim, black under the light one). Footer icons are 88% and
 * checked to 4.5:1 the same way. The accent is checked against the page and the card at runtime.
 */
@Immutable
private data class FeedPalette(
    val dark: Boolean,
    /** Drawn over the (blurred) wallpaper; null when the feed has a solid surface. */
    val scrim: Color?,
    val page: Color,
    val card: Color,
    val text: Color,
    val textSecondary: Color,
    /** Footer action icons (heart, share, overflow). */
    val icon: Color,
    val accent: Color,
    val cardFill: Color,
    val cardRim: Color,
    val pillFill: Color,
    /** The top strip's pills: one solid colour, so a pill's shade never changes as it slides ([StripPillFill]). */
    val stripPillFill: Color,
    /** The small circle behind team crests and site icons, so dark logos show on a dark card. */
    val badge: Color,
    val badgeRim: Color,
    val placeholder: Color,
    val shimmer: Color,
)

private val LocalFeedPalette = staticCompositionLocalOf<FeedPalette> { error("FeedPalette not provided") }

/**
 * Whether the feed is fully open. Menus close as soon as it starts closing: a Compose popup is its
 * own focused window with its own back callback, and one left open over the home screen took the
 * next back swipe there and was torn down mid-gesture.
 */
private val LocalFeedShown = compositionLocalOf { true }

/** Settings › Look › Units & formats, for the strip's times and the temperatures. */
private val LocalFeedUnits = compositionLocalOf { UnitsSettings() }

private val ScrimDark = Color(0xFF0E0F12)
private val ScrimLight = Color(0xFFD8DBE1)
private val InkLight = Color(0xFF15161A)

private fun contrast(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
}

/** [color], moved towards [toward] until it reads at [min]:1 on every one of [backgrounds]. */
private fun readable(color: Color, backgrounds: List<Color>, toward: Color, min: Float = 4.5f): Color {
    val base = color.copy(alpha = 1f)
    var c = base
    var t = 0f
    while (t < 1f && backgrounds.any { contrast(c, it) < min }) {
        t += 0.1f
        c = lerp(base, toward, t.coerceAtMost(1f))
    }
    return c
}

/** The lowest alpha of [text] from [from] that reads at [min]:1 on every one of [backgrounds]. */
private fun alphaFor(text: Color, backgrounds: List<Color>, from: Float, min: Float): Float {
    var a = from
    while (a < 1f && backgrounds.any { contrast(text.copy(alpha = a).compositeOver(it), it) < min }) a += 0.02f
    return a.coerceAtMost(1f)
}

/**
 * One colour equal to [black] of black, then [white] of white, layered over anything: what a card
 * draws behind its text so it stays readable however bright the wallpaper under the glass is.
 */
private fun layeredTint(black: Float, white: Float): Color {
    val alpha = 1f - (1f - white) * (1f - black)
    if (alpha <= 0f) return Color.Transparent
    val grey = (white / alpha).coerceIn(0f, 1f)
    return Color(grey, grey, grey, alpha)
}

/** The lightest black tint (with [white] on top) that keeps [text] at [min]:1 over [page]. */
private fun darkSurface(text: Color, page: Color, white: Float, from: Float, min: Float = 4.5f): Color {
    var black = from
    while (black < 0.85f && contrast(text, layeredTint(black, white).compositeOver(page)) < min) black += 0.02f
    return layeredTint(black, white)
}

@Composable
private fun rememberFeedPalette(look: FeedLook, dark: Boolean, opacity: Float, tint: Color? = null, highContrast: Boolean = false): FeedPalette {
    val cs = MaterialTheme.colorScheme
    // [dark] comes from FeedDarkness (a launcher's tint, the launcher's theme, or the system), the
    // same value FeedTheme gets, so Material popups and snackbars match the palette.
    return remember(look, dark, cs, opacity, tint, highContrast) {
        // High contrast (Look › Reading & touch): pure white or black text, full strength
        // everywhere, on solid cards with a firm rim.
        val text = if (highContrast) (if (dark) Color.White else Color.Black) else if (dark) Color.White else InkLight
        val scrim: Color?
        val page: Color
        val pageTypical: Color
        var cardFill: Color
        var cardRim: Color
        var pillFill: Color
        val placeholder: Color
        if (look.glass) {
            // The "Background opacity" setting: how much of the blurred wallpaper the scrim hides.
            scrim = (tint ?: if (dark) ScrimDark else ScrimLight).copy(alpha = opacity)
            // Worst case behind the scrim: the opposite extreme of wallpaper.
            page = scrim.compositeOver(if (dark) Color.White else Color.Black)
            // The usual case: a blurred wallpaper averages out to something mid-grey.
            pageTypical = scrim.compositeOver(StripPillFill.TYPICAL_BACKDROP)
            // Dark cards: a black tint under a faint white frost, as dark as it must be for the
            // headline to read at 4.5:1 even over a white wallpaper at this opacity.
            cardFill = if (dark) darkSurface(text, page, white = 0.10f, from = 0.20f) else Color.White.copy(alpha = 0.94f)
            cardRim = if (dark) Color.White.copy(alpha = 0.19f) else Color.Black.copy(alpha = 0.08f)
            pillFill = if (dark) darkSurface(text, page, white = 0.13f, from = 0.16f) else Color.White.copy(alpha = 0.98f)
            placeholder = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
        } else {
            scrim = null
            page = cs.surface
            pageTypical = page
            cardFill = cs.surfaceContainer
            cardRim = Color.Transparent
            pillFill = cs.secondaryContainer
            placeholder = cs.surfaceContainerHighest
        }
        if (highContrast) {
            cardFill = if (dark) Color.Black else Color.White
            pillFill = cardFill
            cardRim = if (dark) Color.White.copy(alpha = 0.5f) else Color.Black.copy(alpha = 0.5f)
        }
        val card = cardFill.compositeOver(page)
        val pill = pillFill.compositeOver(page)
        val worst = listOf(page, card, pill)
        val typical = listOf(pageTypical, cardFill.compositeOver(pageTypical), pillFill.compositeOver(pageTypical))
        val secondaryAlpha = alphaFor(text, worst, alphaFor(text, typical, 0.80f, 7f), 4.5f)
        val iconAlpha = alphaFor(text, worst, 0.88f, 4.5f)
        FeedPalette(
            dark = dark,
            scrim = scrim,
            page = page,
            card = card,
            text = text,
            textSecondary = if (highContrast) text else text.copy(alpha = secondaryAlpha),
            icon = if (highContrast) text else text.copy(alpha = iconAlpha),
            accent = readable(cs.primary, listOf(page, card), toward = text),
            cardFill = cardFill,
            cardRim = cardRim,
            pillFill = pillFill,
            stripPillFill = StripPillFill.steady(pillFill, scrim, page),
            badge = Color.White,
            badgeRim = if (dark) Color.Transparent else Color.Black.copy(alpha = 0.10f),
            placeholder = placeholder,
            shimmer = if (dark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.7f),
        )
    }
}

/** A logo on a small light circle, so a dark crest or icon shows on a dark surface. */
@Composable
private fun LogoBadge(model: Any, size: Dp, padding: Dp = 2.dp) {
    val palette = LocalFeedPalette.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(palette.badge, CircleShape)
            .border(1.dp, palette.badgeRim, CircleShape)
            .padding(padding),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().clip(CircleShape))
    }
}

/**
 * Card and pill surfaces: with glass a faint fill and rim over the scrim, else Material containers.
 * [strip] is a pill in the top strip, which slides sideways and so gets a solid fill ([StripPillFill]).
 */
@Composable
private fun Modifier.feedSurface(look: FeedLook, shape: Shape, tonal: Boolean = false, strip: Boolean = false): Modifier {
    val palette = LocalFeedPalette.current
    val fill = when {
        strip -> palette.stripPillFill
        tonal -> palette.pillFill
        else -> palette.cardFill
    }
    return if (look.glass) {
        // Liquid: Origami's liquid layers (origamiGlassLayers) bring their own white rim, so the
        // palette's rim is only kept where it separates a light card from a light page.
        val rim = if (look.liquid && palette.dark) null else palette.cardRim
        this
            .clip(shape)
            .background(fill, shape)
            .origamiGlassLayers(shape, look.liquid, look.grain)
            .then(if (rim != null) Modifier.border(1.dp, SolidColor(rim), shape) else Modifier)
    } else {
        this.clip(shape).background(fill, shape)
    }
}

/**
 * Fold Launcher: the feed's UI. Greeting and date/weather, a row of compact pills (football,
 * F1, weather), then "For you": one large story, the rest compact. Two columns on the inner
 * screen (600 dp and wider). Pull down to refresh; each story has More/Less like this, Not
 * interested in its source, and Hide.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(host: FeedHost) {
    val context = LocalContext.current
    val grain = host.glassGrain
    val look = remember(host.isGlass, host.liquidGlass, grain) { FeedLook(glass = host.isGlass, liquid = host.liquidGlass, grain = if (host.isGlass) grain else null) }
    // The feed paints its own background (a scrim over the wallpaper, or the surface), so it can
    // follow any theme: the launcher's (host glass dark) when it sends one, else the system's.
    val systemDark = isSystemInDarkTheme()

    val store = remember { FeedStore.get(context) }
    val opacitySetting by store.backgroundOpacity.collectAsState()
    val units by store.units.collectAsState()
    // A launcher's host glass (opacity, tint, dark) overrides ours for its overlay session.
    val hostOpacity = host.glassOpacity
    val hostTintArgb = host.glassTint
    val hostTint = hostTintArgb?.let { Color(it).copy(alpha = 1f) }
    // One decision for the Material theme and the palette alike (and the overlay's bar icons).
    val dark = FeedDarkness.resolve(systemDark, host.hostDark, look.glass, hostTintArgb)
    val opacity = remember(opacitySetting, dark, hostOpacity) { hostOpacity ?: store.backgroundOpacityFor(dark) }

    FeedTheme(dark = dark) {
        val reading by store.reading.collectAsState()
        val palette = rememberFeedPalette(look, dark, opacity, hostTint, reading.highContrast)
        MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = palette.accent, onSurface = palette.text, onSurfaceVariant = palette.textSecondary)) {
            CompositionLocalProvider(
                LocalFeedPalette provides palette,
                LocalContentColor provides palette.text,
                LocalFeedShown provides host.shown.value,
                LocalFeedUnits provides units,
            ) {
                FeedContent(host, look)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedContent(host: FeedHost, look: FeedLook) {
    val context = LocalContext.current
    val palette = LocalFeedPalette.current
    run {
        val repo = remember { FeedRepository.get(context) }
        val store = remember { FeedStore.get(context) }
        val state by repo.state.collectAsState()
        val liked by store.liked.collectAsState()
        val saved by store.saved.collectAsState()
        val savedKeys = remember(saved) { saved.flatMapTo(HashSet()) { listOf(it.id, it.link) } }
        val stripSettings by store.strip.collectAsState()
        val reading by store.reading.collectAsState()
        val light by store.lighterFeed.collectAsState()
        val appLocale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
        val haptics = rememberFeedHaptics()
        // The strip row also carries the "Saved" pill, so it shows when only that pill does.
        val savedPill = stripSettings.savedPill && saved.isNotEmpty()
        val showStrip = state.strip.isNotEmpty() || savedPill
        val snackbar = remember { SnackbarHostState() }
        // Closing the feed (swipe, back, Home, opening a story) drops a pending Undo, as nothing
        // of it is on screen any more.
        val feedShown = host.shown.value
        LaunchedEffect(feedShown) { if (!feedShown) snackbar.currentSnackbarData?.dismiss() }
        val scope = rememberCoroutineScope()
        // From your reading (ReadingAdds): an automatic addition is told once, with Undo; a
        // suggestion is a card at the top of For you.
        val readingAdds by store.readingAdds.collectAsState()
        val readingNotice = readingAdds.notice
        LaunchedEffect(readingNotice, feedShown) {
            val added = readingNotice ?: return@LaunchedEffect
            if (!feedShown) return@LaunchedEffect
            store.clearReadingNotice()
            // In the screen's own scope: clearing the notice restarts this effect, which mustn't cut the bar short.
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val text = context.getString(
                    if (added.kind == ReadingAdds.Kind.TOPIC) R.string.reading_added_topic else R.string.reading_added_publication,
                    added.label,
                )
                val result = snackbar.showSnackbar(text, actionLabel = context.getString(R.string.fold_feed_undo), duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) store.undoReadingAdd(added)
            }
        }
        // Owned by the host (the activity), not this composition, so recomposing never resets it.
        val gridState = host.gridState
        // The activity draws edge to edge: system bars and display cutouts, as the launcher's insets were.
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val layoutDirection = LocalLayoutDirection.current
        val density = LocalDensity.current
        val top = insets.calculateTopPadding()
        val bottom = insets.calculateBottomPadding()
        val start = insets.calculateStartPadding(layoutDirection)
        val end = insets.calculateEndPadding(layoutDirection)

        // Cards are revealed progressively: the first screen at once, each later one only when its
        // picture question is settled (decoded, or none) or after REVEAL_TIMEOUT_MS, so a card
        // never appears and then changes shape. Appending at the end never moves what is above.
        val allStories = state.items
        // The cards a tap on "New stories" brought to the top flash once, then the flag clears.
        val freshIds = state.freshIds
        LaunchedEffect(freshIds) {
            if (freshIds.isNotEmpty()) {
                delay(FRESH_HIGHLIGHT_MS)
                repo.clearFresh()
            }
        }
        // The lighter feed has no pictures to wait for: every card shows at once.
        val revealedCount = if (light) allStories.size else FeedViewMemory.revealed.value.coerceAtLeast(FIRST_SCREEN)
        val stories = if (allStories.size > revealedCount) allStories.take(revealedCount) else allStories
        val gated = stories.size < allStories.size

        // Remember where the list is (first visible key + offset), and tell the repository
        // whether it may reorder (only while the list sits at the top, within NEAR_TOP). At the
        // top, new stories appear in place; back at the top with the pill showing, they go in too.
        val nearTopPx = with(density) { NEAR_TOP.roundToPx() }
        LaunchedEffect(gridState, nearTopPx) {
            snapshotFlow {
                val index = gridState.firstVisibleItemIndex
                val offset = gridState.firstVisibleItemScrollOffset
                val key = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key
                Triple(index, offset, key)
            }.collect { (index, offset, key) ->
                val atTop = PendingStories.nearTop(index, offset, nearTopPx)
                repo.scrolledDown = !atTop
                if (atTop) repo.onReachedTop()
                if (key != null) {
                    FeedViewMemory.anchorKey = key
                    FeedViewMemory.anchorOffset = offset
                }
            }
        }

        // Feed learning v2: stories on screen (mostly visible) feed the impression tracker; a card
        // seen for a second and scrolled past unopened counts once a session (FeedLearning.scrolledPast).
        LaunchedEffect(gridState, feedShown) {
            if (!feedShown) {
                FeedLearning.impressions.endSession()
                return@LaunchedEffect
            }
            snapshotFlow {
                val info = gridState.layoutInfo
                val top = info.viewportStartOffset
                val bottom = info.viewportEndOffset
                info.visibleItemsInfo.mapNotNullTo(HashSet()) { item ->
                    val key = item.key as? String ?: return@mapNotNullTo null
                    val height = item.size.height
                    if (height <= 0) return@mapNotNullTo null
                    val shown = minOf(bottom, item.offset.y + height) - maxOf(top, item.offset.y)
                    key.takeIf { shown * 2 >= minOf(height, bottom - top) }
                }
            }.collectLatest { visible ->
                val clusters = repo.state.value.items
                val ids = clusters.mapTo(HashSet()) { it.id }
                val passed = FeedLearning.impressions.update(visible.filterTo(HashSet()) { it in ids }, SystemClock.elapsedRealtime())
                val byId = clusters.associateBy { it.id }
                if (passed.isNotEmpty()) {
                    FeedLearning.scrolledPast(store, passed.mapNotNull { byId[it] })
                }
                // Discover-style refreshes: a card on screen for a second counts as seen
                // (FeedFreshness), checked again once the screen has sat still that long.
                // What was on screen also keeps a story from moving between the Top stories card and the feed (StoryDedupe).
                FeedLearning.impressions.takeShown(SystemClock.elapsedRealtime()).mapNotNull { byId[it] }.let {
                    FeedLearning.shown(store, it)
                    repo.noteShown(it)
                }
                delay(ImpressionTracker.MIN_VISIBLE_MS + 50L)
                val current = repo.state.value.items.associateBy { it.id }
                FeedLearning.impressions.takeShown(SystemClock.elapsedRealtime()).mapNotNull { current[it] }.let {
                    FeedLearning.shown(store, it)
                    repo.noteShown(it)
                }
            }
        }

        // A new composition (the activity was recreated) puts the list back where it was, by key.
        LaunchedEffect(Unit) {
            val key = FeedViewMemory.anchorKey ?: return@LaunchedEffect
            if (gridState.firstVisibleItemIndex != 0 || gridState.firstVisibleItemScrollOffset != 0) return@LaunchedEffect
            val items = snapshotFlow { repo.state.value.items }.first { it.isNotEmpty() }
            val storyIndex = items.indexOfFirst { it.id == key }
            if (storyIndex >= 0 && storyIndex + REVEAL_AHEAD > FeedViewMemory.revealed.value) {
                FeedViewMemory.revealed.value = storyIndex + REVEAL_AHEAD
            }
            val headerCount = if (repo.state.value.strip.isNotEmpty() || (store.strip.value.savedPill && store.saved.value.isNotEmpty())) 3 else 2
            val index = when {
                storyIndex >= 0 -> headerCount + storyIndex + SeenDivider.rowsBefore(items, repo.state.value.seenIds, storyIndex)
                key == "header" -> 0
                key == "strip" -> 1
                key == "foryou" -> headerCount - 1
                else -> return@LaunchedEffect
            }
            snapshotFlow { gridState.layoutInfo.totalItemsCount }.first { it > index }
            gridState.scrollToItem(index, FeedViewMemory.anchorOffset)
        }

        // A reaction on a card applies to the whole cluster; source and heart follow the lead story.
        val react: (FeedCluster, Reaction) -> Unit = react@{ cluster, reaction ->
            val item = cluster.lead
            if (reaction == Reaction.SAVE) {
                // Saved stories: a strong positive signal for the learning (Signal.SAVE), once.
                if (store.isSaved(item)) {
                    val before = store.saved.value.firstOrNull { it.id == item.id || it.link == item.link }
                    store.unsave(item.id, item.link)
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(
                            context.getString(R.string.feed_saved_removed),
                            actionLabel = context.getString(R.string.fold_feed_undo),
                            duration = SnackbarDuration.Long,
                        )
                        if (result == SnackbarResult.ActionPerformed && before != null) store.restoreSaved(before)
                    }
                } else {
                    FeedLearning.saved(store, item)
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(
                            context.getString(R.string.feed_saved_done),
                            actionLabel = context.getString(R.string.feed_saved_view),
                            withDismissAction = true,
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) host.openSaved()
                    }
                }
                return@react
            }
            if (reaction == Reaction.TRANSLATE) {
                // Hands the story to the phone's translation app, else Google Translate's web page.
                translateStory(context, host, item, appLocale.toLanguageTag())
                return@react
            }
            if (reaction == Reaction.MUTE_WORDS) {
                // Settings › Your feed › Muted words, with this story's names offered as chips.
                host.openMuteWords(item.title)
                return@react
            }
            if (reaction == Reaction.WHY) {
                // Feed learning v2: why this card is here, with a way to the interests behind it.
                val why = FeedLearning.why(store, cluster).joinToString(" \u00B7 ") { whyText(context, it) }
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        why,
                        actionLabel = context.getString(R.string.feed_your_interests_action),
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) host.openInterests()
                }
                return@react
            }
            val snapshot = store.snapshot()
            val message = when (reaction) {
                Reaction.MORE -> {
                    FeedLearning.moreLikeThis(store, item)
                    context.getString(R.string.fold_feed_done_more)
                }
                Reaction.LESS -> {
                    FeedLearning.lessLikeThis(store, cluster)
                    context.getString(R.string.fold_feed_done_less)
                }
                Reaction.MUTE -> {
                    val label = FeedLearning.sourceLabel(store, item)
                    FeedLearning.notInterested(store, item)
                    context.getString(R.string.fold_feed_done_muted, label)
                }
                Reaction.HIDE -> {
                    FeedLearning.hide(store, cluster)
                    context.getString(R.string.fold_feed_done_hidden)
                }
                // Follow / Not interested in the story's strongest entity or its topic (StorySubjects).
                Reaction.FOLLOW_ENTITY, Reaction.FOLLOW_TOPIC, Reaction.MUTE_ENTITY, Reaction.MUTE_TOPIC -> {
                    val kind = if (reaction == Reaction.FOLLOW_ENTITY || reaction == Reaction.MUTE_ENTITY) StorySubjects.Kind.ENTITY else StorySubjects.Kind.TOPIC
                    val subject = FeedLearning.subjects(store, item).firstOrNull { it.kind == kind } ?: return@react
                    if (reaction == Reaction.MUTE_ENTITY || reaction == Reaction.MUTE_TOPIC) {
                        FeedLearning.notInterested(store, subject)
                        context.getString(R.string.feed_done_not_interested, subject.label)
                    } else {
                        FeedLearning.follow(store, subject, !subject.following)
                        context.getString(if (subject.following) R.string.feed_done_unfollow else R.string.feed_done_follow, subject.label)
                    }
                }
                Reaction.WHY, Reaction.SAVE, Reaction.MUTE_WORDS, Reaction.TRANSLATE -> return@react
            }
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                // Material's default for a snackbar with an action is Indefinite, so without a
                // duration the Undo bar stayed until something replaced it. Long (10 s, the
                // Material timeout for an action), lengthened by the system for accessibility.
                val result = snackbar.showSnackbar(
                    message,
                    actionLabel = context.getString(R.string.fold_feed_undo),
                    withDismissAction = false,
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) store.restore(snapshot)
            }
        }

        val toggleLike: (FeedCluster) -> Unit = { cluster ->
            val item = cluster.lead
            val likedIds = store.liked.value
            if (cluster.items.any { it.id in likedIds }) {
                store.unlikeAll(cluster.items.map { it.id })
                FeedLearning.undoMoreLikeThis(store, item)
            } else {
                store.setLiked(item.id, true)
                FeedLearning.moreLikeThis(store, item)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(context.getString(R.string.fold_feed_done_more), duration = SnackbarDuration.Short)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.scrim ?: palette.page)
                // The launcher's grain over the whole glass page (Origami's grain over its blurred
                // wallpaper and sheets); none without glass.
                .then(if (palette.scrim != null) Modifier.origamiGlassLayers(RectangleShape, liquid = false, grain = look.grain) else Modifier),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth >= 600.dp
                val side = if (wide) 24.dp else 16.dp
                // Picture sizes, exactly as the cards lay them out, so prefetched bitmaps are
                // decoded at display size and hit Coil's memory cache when the card shows.
                val contentWidth = maxWidth - start - end - side * 2
                val laneWidth = if (wide) (contentWidth - 12.dp) / 2 else contentWidth
                val laneW = with(density) { laneWidth.roundToPx() }
                val leadW = with(density) { contentWidth.roundToPx() }
                val leadH = if (wide) leadW / 2 else leadW * 9 / 16
                val laneH = laneW * 9 / 16
                val lanes = if (wide) 2 else 1
                SideEffect {
                    dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.lanes = lanes
                    if (host.lanes != lanes) host.onLanes(lanes)
                    // The background refresh gets the top pictures ready at these sizes (FeedPrefetch).
                    FeedImages.noteCardSizes(context, leadW, leadH, laneW, laneH)
                }
                val baseFling = androidx.compose.foundation.gestures.ScrollableDefaults.flingBehavior()
                val maxFling = remember(context) { android.view.ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat() }
                val flingBehavior = remember(baseFling, host, maxFling) { FeedFlingBehavior(baseFling, host, maxFling) }

                // Ahead of the viewport: find and decode the next REVEAL_AHEAD cards' pictures,
                // and reveal cards as their pictures settle.
                LaunchedEffect(allStories, laneW, leadW, light) {
                    if (allStories.isEmpty() || laneW <= 0 || light) return@LaunchedEffect
                    val indexOf = HashMap<Any, Int>(allStories.size).apply { allStories.forEachIndexed { i, c -> put(c.id, i) } }
                    // First and last story on screen, so Google lookups go to the cards nearest it first.
                    val visibleRange = snapshotFlow {
                        val shownIdx = gridState.layoutInfo.visibleItemsInfo.mapNotNull { indexOf[it.key] }
                        (shownIdx.minOrNull() ?: 0) to (shownIdx.maxOrNull() ?: -1)
                    }.distinctUntilChanged()
                    combine(visibleRange, FeedImages.settledCount) { range, _ -> range }.collectLatest { (first, last) ->
                        FeedImages.noteViewport(first, last)
                        while (true) {
                            val shown = FeedViewMemory.revealed.value.coerceAtLeast(FIRST_SCREEN).coerceAtMost(allStories.size)
                            val window = (maxOf(last, shown - 1) + REVEAL_AHEAD).coerceAtMost(allStories.lastIndex)
                            for (i in 0..window) {
                                // The Top stories card has no picture to get ready.
                                if (allStories[i].topStories) continue
                                val item = allStories[i].lead
                                if (i == 0) FeedImages.prefetch(context, item, leadW, leadH, i) else FeedImages.prefetch(context, item, laneW, laneH, i)
                            }
                            var r = shown
                            while (r < allStories.size && r <= window) {
                                val item = allStories[r].lead
                                if (!allStories[r].topStories && !FeedImages.isSettled(context, item) && FeedImages.waitedMs(item) < REVEAL_TIMEOUT_MS) break
                                r++
                            }
                            if (r > FeedViewMemory.revealed.value) FeedViewMemory.revealed.value = r
                            if (r >= allStories.size || r > window) break
                            delay((REVEAL_TIMEOUT_MS - FeedImages.waitedMs(allStories[r].lead)).coerceIn(50L, REVEAL_TIMEOUT_MS))
                        }
                    }
                }
                PullToRefreshBox(
                    isRefreshing = state.refreshing && state.items.isNotEmpty(),
                    onRefresh = { repo.refresh() },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(if (wide) 2 else 1),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        flingBehavior = flingBehavior,
                        contentPadding = PaddingValues(start = start + side, end = end + side, top = top + 16.dp, bottom = bottom + 24.dp),
                        verticalItemSpacing = 12.dp,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "header", span = StaggeredGridItemSpan.FullLine) {
                            FeedHeader(
                                look = look,
                                weather = state.strip.filterIsInstance<StripItem.Weather>().firstOrNull(),
                                onRefresh = { repo.refresh() },
                                onSettings = host::openSettingsHome,
                            )
                        }
                        if (showStrip) {
                            item(key = "strip", span = StaggeredGridItemSpan.FullLine) {
                                PillRow(
                                    pills = state.strip,
                                    look = look,
                                    // Edge to edge: the row spans the whole window, the first pill
                                    // starts at the page margin and the rest slide off the screen edge.
                                    bleedStart = start + side,
                                    bleedEnd = end + side,
                                    savedCount = if (savedPill) saved.size else 0,
                                    onSaved = host::openSaved,
                                    onOpen = {
                                        haptics.tap()
                                        host.openUrl(it)
                                    },
                                    modifier = Modifier.onGloballyPositioned { c ->
                                        val b = c.boundsInRoot()
                                        host.onStripBounds(android.graphics.Rect(0, b.top.roundToInt(), Int.MAX_VALUE, b.bottom.roundToInt()))
                                    },
                                )
                            }
                        } else {
                            host.onStripBounds(null)
                        }
                        item(key = "foryou", span = StaggeredGridItemSpan.FullLine) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.fold_feed_for_you),
                                    style = MaterialTheme.typography.titleMedium.withShadow(backdropShadow()),
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.text,
                                    modifier = Modifier.weight(1f).semantics { heading() },
                                )
                                TextButton(onClick = host::openSettings) {
                                    Text(stringResource(R.string.fold_feed_customise), color = palette.accent, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge.withShadow(backdropShadow()))
                                }
                            }
                        }

                        readingAdds.suggestion?.let { suggestion ->
                            item(key = "readingsuggestion", span = StaggeredGridItemSpan.FullLine) {
                                ReadingSuggestionCard(
                                    candidate = suggestion,
                                    look = look,
                                    onAdd = { store.addFromReading(suggestion, auto = false) },
                                    onNotNow = { store.readingNotNow(suggestion.key) },
                                    onNever = { store.readingNever(suggestion.key) },
                                )
                            }
                        }

                        if (stories.isEmpty()) {
                            item(key = "status", span = StaggeredGridItemSpan.FullLine) {
                                StatusCard(state = state, look = look, onRetry = { repo.refresh() }, onCustomise = host::openSettings)
                            }
                        } else {
                            // Discover-style refreshes (FeedFreshness): what you haven't seen first; what
                            // you saw before sits below a "Seen earlier" line, or, when nothing is new,
                            // under a "You're all caught up" line at the top.
                            val split = SeenDivider.at(stories, state.seenIds)
                            if (split == 0) {
                                item(key = "caughtup", span = StaggeredGridItemSpan.FullLine) {
                                    SeenLine(caughtUp = true)
                                }
                            }
                            val groups = if (split != null && split > 0) listOf(stories.subList(0, split), stories.subList(split, stories.size)) else listOf(stories)
                            groups.forEachIndexed { g, group ->
                                if (g == 1) {
                                    item(key = "seendivider", span = StaggeredGridItemSpan.FullLine) {
                                        SeenLine(caughtUp = false)
                                    }
                                }
                                items(
                                    items = group,
                                    key = { it.id },
                                    span = { if (it.id == stories.first().id) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane },
                                ) { cluster ->
                                    // New stories that arrive at the top slide in, and the cards below make room.
                                    Box(Modifier.animateItem()) {
                                    if (cluster.topStories) {
                                        TopStoriesCard(
                                            cluster = cluster,
                                            look = look,
                                            onOpen = { host.openStory(it) },
                                            onHide = {
                                                val snapshot = store.snapshot()
                                                store.hideAll(cluster.items.map { it.id })
                                                scope.launch {
                                                    snackbar.currentSnackbarData?.dismiss()
                                                    val result = snackbar.showSnackbar(
                                                        context.getString(R.string.feed_top_stories_hidden),
                                                        actionLabel = context.getString(R.string.fold_feed_undo),
                                                        duration = SnackbarDuration.Long,
                                                    )
                                                    if (result == SnackbarResult.ActionPerformed) store.restore(snapshot)
                                                }
                                            },
                                            onTurnOff = {
                                                // Your own choice, which wins over the automatic one; Undo puts back what it was.
                                                val before = store.topStoriesCard.value
                                                store.setTopStoriesCard(false)
                                                scope.launch {
                                                    snackbar.currentSnackbarData?.dismiss()
                                                    val result = snackbar.showSnackbar(
                                                        context.getString(R.string.feed_top_stories_off),
                                                        actionLabel = context.getString(R.string.fold_feed_undo),
                                                        duration = SnackbarDuration.Long,
                                                    )
                                                    if (result == SnackbarResult.ActionPerformed) store.setTopStoriesCardChoice(before)
                                                }
                                            },
                                        )
                                    } else StoryCard(
                                        cluster = cluster,
                                        look = look,
                                        allowPendingSlot = remember(cluster.id) { stories.indexOfFirst { it.id == cluster.id } in 0 until FIRST_SCREEN },
                                        lead = cluster.id == stories.first().id,
                                        fresh = cluster.id in freshIds,
                                        wide = wide,
                                        liked = cluster.items.any { it.id in liked },
                                        saved = cluster.lead.id in savedKeys || cluster.lead.link in savedKeys,
                                        reading = reading,
                                        light = light,
                                        onOpen = { host.openStory(it) },
                                        onLike = {
                                            haptics.toggle(cluster.items.none { it.id in store.liked.value })
                                            toggleLike(cluster)
                                        },
                                        onShare = {
                                            FeedLearning.shared(store, cluster.lead)
                                            shareStory(host, cluster.lead)
                                        },
                                        onReact = { react(cluster, it) },
                                        appLanguage = appLocale.toLanguageTag(),
                                        // Wholly below the top of the list: a late picture may grow in without moving what's above.
                                        mayGrow = {
                                            gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == cluster.id }?.let { it.offset.y >= 0 } == true
                                        },
                                    )
                                    }
                                }
                            }
                            if (gated) {
                                item(key = "more", span = StaggeredGridItemSpan.FullLine) {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = palette.textSecondary)
                                    }
                                }
                            } else {
                                item(key = "footer", span = StaggeredGridItemSpan.FullLine) {
                                    Footer(state = state, onCustomise = host::openSettings)
                                }
                            }
                        }
                    }
                }
            }
            // Fold: once the list scrolls, a band matching the feed background backs the status
            // bar and fades out below it, so the status icons stay readable and cards slide
            // softly under them instead of being cut at the top edge (like Discover).
            val scrolled by remember(gridState) {
                derivedStateOf { gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0 }
            }
            val scrimAlpha by animateFloatAsState(if (scrolled) 1f else 0f, label = "statusScrim")
            if (scrimAlpha > 0f && top > 0.dp) {
                val band = palette.scrim?.let { it.copy(alpha = maxOf(it.alpha, 0.9f)) } ?: palette.page
                val fade = 20.dp
                val solidStop = top / (top + fade)
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(top + fade)
                        .graphicsLayer { alpha = scrimAlpha }
                        .background(
                            Brush.verticalGradient(
                                0f to band,
                                solidStop * 0.7f to band,
                                solidStop to band.copy(alpha = band.alpha * 0.75f),
                                1f to band.copy(alpha = 0f),
                            ),
                        ),
                )
            }
            // Stories that arrived while you were scrolled down wait here instead of reshuffling the
            // list. Like Discover, only below the top (at the top they appear in place), so the pill
            // never sits over the greeting: it floats just under the status bar, on its band.
            val pillAllowed by remember(gridState, nearTopPx) {
                derivedStateOf { !PendingStories.nearTop(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset, nearTopPx) }
            }
            AnimatedVisibility(
                visible = state.newStories && pillAllowed,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = top + 12.dp),
            ) {
                NewStoriesPill(onClick = {
                    scope.launch {
                        FeedImages.forgetLayouts()
                        FeedViewMemory.revealed.value = 0
                        // The jump isn't the user scrolling past what was on screen.
                        FeedLearning.impressions.forgetVisible()
                        // The new stories go to the top (PendingStories.apply), then a brief highlight.
                        repo.applyPending(promoteFresh = true)
                        gridState.scrollToItem(0)
                        FeedLearning.impressions.forgetVisible()
                    }
                })
            }
            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottom + 8.dp, start = 16.dp, end = 16.dp),
            )
        }
    }
}

enum class Reaction { MORE, LESS, MUTE, HIDE, WHY, SAVE, MUTE_WORDS, TRANSLATE, FOLLOW_ENTITY, FOLLOW_TOPIC, MUTE_ENTITY, MUTE_TOPIC }

/** Story cards shown at once when the feed opens; later ones wait for their picture. */
private const val FIRST_SCREEN = 6

/** How many cards beyond the last visible one get their pictures ready (and may be revealed). */
private const val REVEAL_AHEAD = 6

/** How long the cards a tap on "New stories" brought to the top keep their highlight. */
private const val FRESH_HIGHLIGHT_MS = 2200L

/** How far the list may be scrolled and still count as at the top (new stories then appear in place, no pill). */
private val NEAR_TOP = 48.dp

/** The longest a card waits for its picture before it is shown without one. */
private const val REVEAL_TIMEOUT_MS = 1500L

@Composable
private fun NewStoriesPill(onClick: () -> Unit) {
    val palette = LocalFeedPalette.current
    Row(
        modifier = Modifier
            .clip(PillShape)
            .background(palette.accent, PillShape)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 18.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val on = if (palette.accent.luminance() > 0.4f) InkLight else Color.White
        Icon(Icons.Rounded.ArrowUpward, contentDescription = null, tint = on, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.fold_feed_new_stories), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = on)
    }
}

/** A soft shadow under text drawn straight on the see-through backdrop (not on a card). */
@Composable
private fun backdropShadow(): Shadow? {
    val palette = LocalFeedPalette.current
    if (palette.scrim == null) return null
    return if (palette.dark) {
        Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 1.5f), blurRadius = 8f)
    } else {
        Shadow(color = Color.White.copy(alpha = 0.7f), offset = Offset(0f, 1f), blurRadius = 8f)
    }
}

private fun TextStyle.withShadow(shadow: Shadow?): TextStyle = if (shadow == null) this else copy(shadow = shadow)

// ---- Header ----

@Composable
private fun FeedHeader(look: FeedLook, weather: StripItem.Weather?, onRefresh: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val name by produceState<String?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { ownerFirstName(context) }
    }
    // Ticks at each hour, at midnight, on clock changes and on each open (see rememberWallClock).
    val clock = rememberWallClock(LocalFeedShown.current)
    val hour = clock.hour
    val greeting = stringResource(
        when (hour) {
            in 5..11 -> R.string.fold_feed_good_morning
            in 12..17 -> R.string.fold_feed_good_afternoon
            else -> R.string.fold_feed_good_evening
        },
    )
    val today = clock.toLocalDate()
    val date = remember(today) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM")).format(today) }
    var menu by remember { mutableStateOf(false) }
    val shown = LocalFeedShown.current
    LaunchedEffect(shown) { if (!shown) menu = false }

    Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = name?.let { stringResource(R.string.fold_feed_greeting_named, greeting, it) } ?: greeting,
                style = MaterialTheme.typography.headlineMedium.withShadow(backdropShadow()),
                fontWeight = FontWeight.SemiBold,
                color = LocalFeedPalette.current.text,
                maxLines = 2,
                modifier = Modifier.semantics { heading() },
            )
            val unit = temperatureUnit(LocalFeedUnits.current)
            val weatherText = weather?.let { "  ·  ${Units.temperature(it.temperatureC, unit)}  ${FeedStrip.describe(it.code)}" }.orEmpty()
            Text(
                text = date + weatherText,
                style = MaterialTheme.typography.bodyLarge.withShadow(backdropShadow()),
                color = LocalFeedPalette.current.textSecondary,
            )
        }
        Box {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .feedSurface(look, CircleShape, tonal = true)
                    .clickable(role = Role.Button) { menu = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MoreHoriz, contentDescription = stringResource(R.string.fold_feed_more_options), tint = LocalFeedPalette.current.text)
            }
            DropdownMenu(expanded = menu && shown, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.fold_feed_refresh)) },
                    leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                    onClick = {
                        menu = false
                        onRefresh()
                    },
                )
                DropdownMenuItem(
                    // The settings home (categories); "Customise" elsewhere opens Your feed.
                    text = { Text(stringResource(R.string.fold_feed_settings)) },
                    leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                    onClick = {
                        menu = false
                        onSettings()
                    },
                )
            }
        }
    }
}

/** The phone owner's first name from their own contact card ("Me"), if Contacts access is granted. */
private fun ownerFirstName(context: Context): String? {
    if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
    return runCatching {
        context.contentResolver.query(
            ContactsContract.Profile.CONTENT_URI,
            arrayOf(ContactsContract.Profile.DISPLAY_NAME_PRIMARY),
            null,
            null,
            null,
        )?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.trim()?.split(' ')?.firstOrNull()?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()
}

// ---- Pills ----

/**
 * The strip's pills in one horizontal row. It scrolls edge to edge: the grid gives the strip the
 * width inside the page's side margins, so the row widens itself by [bleedStart] / [bleedEnd] (the
 * margin plus any system inset on each side) to the full window and pads its content by the same
 * amounts. The first pill lines up with the cards, and pills scroll off the real screen edge instead
 * of being cut flat at the margin. Nothing clips the overhang (the grid clips at the window), and
 * touches there still reach the row, so it can be swiped from the margin too. Pills size to their
 * text (measured unbounded, no wrapping), so no text is cut inside a pill.
 *
 * Swiping it sideways never moves the page: the feed panel keeps a horizontal drag here to the pills
 * (PanelGesture.STRIP_SWIPE), so the row's fling hands the story list no velocity. At either end the
 * row stops with the platform's one soft overscroll stretch, straight away; it used to wait for the
 * list's borrowed fling to finish first, so the pills stopped dead, then stretched and sprang back.
 */
@Composable
private fun PillRow(
    pills: List<StripItem>,
    look: FeedLook,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    bleedStart: Dp = 0.dp,
    bleedEnd: Dp = 0.dp,
    savedCount: Int = 0,
    onSaved: () -> Unit = {},
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .bleed(bleedStart, bleedEnd)
            .padding(vertical = 4.dp),
        contentPadding = PaddingValues(start = bleedStart, end = bleedEnd),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(pills, key = { it.key }) { item ->
            Pill(item, look, onOpen)
        }
        // Saved stories, after the live pills; hidden while nothing is saved.
        if (savedCount > 0) {
            item(key = "saved") { SavedPill(savedCount, look, onSaved) }
        }
    }
}

/**
 * Measures the content [start] + [end] wider than the slot it is given and places it [start] to the
 * start of it (mirrored in right-to-left), so it reaches past the parent's padding to the window
 * edges while taking only the slot's width in the layout.
 */
private fun Modifier.bleed(start: Dp, end: Dp): Modifier = layout { measurable, constraints ->
    val s = start.roundToPx()
    val e = end.roundToPx()
    if ((s == 0 && e == 0) || !constraints.hasBoundedWidth) {
        val p = measurable.measure(constraints)
        return@layout layout(p.width, p.height) { p.placeRelative(0, 0) }
    }
    val w = constraints.maxWidth + s + e
    val p = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(constraints.maxWidth, p.height) { p.placeRelative(-s, 0) }
}

/** The strip's "Saved" pill: opens Saved stories. */
@Composable
private fun SavedPill(count: Int, look: FeedLook, onOpen: () -> Unit) {
    val haptics = rememberFeedHaptics()
    val palette = LocalFeedPalette.current
    val label = pluralStringResource(R.plurals.feed_saved_pill_description, count, count)
    Row(
        modifier = Modifier
            .height(48.dp)
            .feedSurface(look, PillShape, strip = true)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.feed_saved_open)) {
                haptics.tap()
                onOpen()
            }
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Bookmarks, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.feed_saved_pill), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = palette.text, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(10.dp))
        Text(count.toString(), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Pill(item: StripItem, look: FeedLook, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val now = rememberMatchMinuteNow(item)
    val (title, detail, url) = pillText(context, item, now, LocalFeedUnits.current)
    Row(
        modifier = Modifier
            .height(48.dp)
            .feedSurface(look, PillShape, strip = true)
            .clickable(role = Role.Button) { onOpen(url) }
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillLeading(item)
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = LocalFeedPalette.current.text, maxLines = 1, softWrap = false)
        if (detail.isNotBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isLive(item)) MaterialTheme.colorScheme.error else LocalFeedPalette.current.textSecondary,
                fontWeight = if (isLive(item)) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Enhanced Feed: the time a live football pill reads its minute at, moved on each time the minute
 * ticks over (Enhanced Glance's GlanceFootballClock), so "18'" becomes "19'" without a fetch. Only
 * while the pill is composed, i.e. while the feed is on screen.
 */
@Composable
private fun rememberMatchMinuteNow(item: StripItem): Long {
    val anchor = (item as? StripItem.Football)?.takeIf { it.live }?.clock
    val now by produceState(System.currentTimeMillis(), item) {
        value = System.currentTimeMillis()
        while (anchor != null) {
            val next = GlanceFootballClock.nextTick(anchor, System.currentTimeMillis()) ?: break
            delay((next - System.currentTimeMillis()).coerceAtLeast(250L))
            value = System.currentTimeMillis()
        }
    }
    return now
}

private fun isLive(item: StripItem) = (item as? StripItem.Football)?.live == true || (item as? StripItem.F1)?.live == true

@Composable
private fun PillLeading(item: StripItem) {
    when (item) {
        is StripItem.Football -> {
            val logo = item.homeLogo ?: item.awayLogo
            if (logo != null) {
                LogoBadge(logo, 28.dp)
            } else {
                Dot(Color.White)
            }
        }
        is StripItem.F1 -> Dot(Papaya)
        is StripItem.Weather -> Icon(weatherIcon(item), contentDescription = null, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Dot(color: Color, size: Dp = 12.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

private fun weatherIcon(w: StripItem.Weather): ImageVector = when {
    w.rainAt != null -> Icons.Rounded.Umbrella
    w.code == 0 || w.code == 1 -> if (w.isDay) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay
    w.code == 45 || w.code == 48 -> Icons.Rounded.Cloud
    w.code in 71..77 || w.code == 85 || w.code == 86 -> Icons.Rounded.AcUnit
    w.code >= 95 -> Icons.Rounded.Thunderstorm
    w.code in 51..67 || w.code in 80..82 -> Icons.Rounded.Umbrella
    else -> Icons.Rounded.Cloud
}

/** A time of day in the user's format (Settings › Look › Units & formats: the phone's, 12- or 24-hour). */
private fun timeText(context: Context, at: Long, units: UnitsSettings): String {
    val use24 = Units.use24Hour(units.time, DateFormat.is24HourFormat(context))
    val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), Units.timeSkeleton(use24))
    return java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(java.util.Date(at))
}

/** The temperature unit to show (the setting, or the phone's regional preference). */
private fun temperatureUnit(units: UnitsSettings): TemperatureUnit = Units.resolve(units.temperature, LocalePreferences.getTemperatureUnit())

/** "Tue 19:30", "Today 19:30", "Tomorrow 19:30". */
private fun dayAndTime(context: Context, at: Long, units: UnitsSettings): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    val time = timeText(context, at, units)
    return when (day) {
        today -> context.getString(R.string.fold_feed_today_at, time)
        today.plusDays(1) -> context.getString(R.string.fold_feed_tomorrow_at, time)
        else -> DateTimeFormatter.ofPattern("EEE", Locale.getDefault()).format(day) + " " + time
    }
}

/** Title, detail and link for a pill. */
private fun pillText(context: Context, item: StripItem, now: Long, units: UnitsSettings): Triple<String, String, String> {
    return when (item) {
        is StripItem.Football -> {
            val scored = item.homeScore != null && item.awayScore != null
            val title = if (scored) "${item.homeName} ${item.homeScore}\u2013${item.awayScore} ${item.awayName}" else "${item.homeName} v ${item.awayName}"
            val anchor = item.clock
            val detail = when {
                // Glance's live clock: the minute ticking between fetches ("18'", "45'+2'"), else the feed's own ("HT").
                item.live && anchor != null -> GlanceFootballClock.label(GlanceFootballClock.minuteAt(anchor, now), anchor.period)
                item.live -> item.status?.removePrefix("Live ")?.takeIf { it.isNotBlank() && it != "Live" }
                    ?: context.getString(R.string.fold_feed_live)
                item.status != null -> item.status
                else -> dayAndTime(context, item.kickOff, units)
            }
            Triple(title, detail, item.url)
        }
        is StripItem.F1 -> {
            val title = "F1 \u00B7 ${item.headline}"
            val start = item.startsAt
            val detail = when {
                start == null -> item.detail
                item.live -> "${item.detail} \u00B7 " + context.getString(R.string.fold_feed_live)
                start - now < 60 * 60_000L -> "${item.detail} " + context.getString(R.string.fold_feed_in_minutes, ((start - now) / 60_000L).toInt().coerceAtLeast(1))
                start - now < 7 * 24 * 60 * 60_000L -> "${item.detail} \u00B7 ${dayAndTime(context, start, units)}"
                else -> context.getString(R.string.fold_feed_in_days, ((start - now) / (24 * 60 * 60_000L)).toInt())
            }
            Triple(title, detail, if (item.live) GlanceF1.LIVE_TIMING_URL else item.url)
        }
        is StripItem.Weather -> {
            val rain = item.rainAt
            val title = if (rain != null) context.getString(R.string.fold_feed_rain_at, timeText(context, rain, units)) else FeedStrip.describe(item.code)
            val unit = temperatureUnit(units)
            val detail = buildString {
                append(Units.temperature(item.temperatureC, unit))
                if (item.highC != null && item.lowC != null) append("  ${Units.temperature(item.highC, unit)} / ${Units.temperature(item.lowC, unit)}")
            }
            Triple(title, detail, item.url)
        }
    }
}

// ---- Stories ----

/** A story's picture: [url] once known; [pending] while a lookup may still find one. */
private data class StoryImage(val url: String?, val pending: Boolean)

@Composable
private fun rememberStoryImage(item: FeedItem): StoryImage {
    val context = LocalContext.current
    val initial = remember(item.id) {
        val known = FeedImages.bestUrl(context, item)?.ifEmpty { null }
        StoryImage(known, known == null && FeedImages.mayFind(context, item))
    }
    val image by produceState(initialValue = initial, item.id) {
        // A picture that turns up later (its feed's Google News page, a lookup for another card)
        // reaches this card too, instead of it staying text until it is laid out again.
        launch {
            FeedImages.arrivals.collect {
                if (value.url == null) FeedImages.bestUrl(context, item)?.ifEmpty { null }?.let { value = StoryImage(it, pending = false) }
            }
        }
        if (value.url == null && value.pending) {
            val found = FeedImages.resolve(context, item)
            if (value.url == null) value = StoryImage(found, pending = false)
        } else if (FeedImages.mayUpgrade(context, item)) {
            // A small feed picture: the article's bigger one replaces it once found (PictureSize).
            FeedImages.resolve(context, item)?.let { if (it != value.url) value = StoryImage(it, pending = false) }
        }
    }
    return image
}

/** A soft light sweep across a placeholder while its picture loads. */
@Composable
private fun Modifier.shimmer(active: Boolean, base: Color, highlight: Color): Modifier {
    if (!active) return this.background(base)
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1300, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerX",
    )
    return this.drawBehind {
        drawRect(base)
        val w = size.width
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.Transparent, highlight, Color.Transparent),
                start = Offset(w * x - w * 0.35f, 0f),
                end = Offset(w * x + w * 0.35f, size.height),
            ),
        )
    }
}

/**
 * One story, Discover style: a full-width picture on top (when there is one), the headline, a
 * line or two of the feed's description, then the source and age with heart (More like this),
 * share and the overflow menu. Without a picture it is the same card without the picture.
 */
@Composable
private fun StoryCard(
    cluster: FeedCluster,
    look: FeedLook,
    allowPendingSlot: Boolean,
    lead: Boolean,
    wide: Boolean,
    fresh: Boolean = false,
    liked: Boolean,
    saved: Boolean = false,
    reading: ReadingStyle = ReadingStyle(),
    light: Boolean = false,
    onOpen: (FeedItem) -> Unit,
    onLike: () -> Unit,
    onShare: () -> Unit,
    onReact: (Reaction) -> Unit,
    appLanguage: String? = null,
    mayGrow: () -> Boolean = { false },
) {
    val item = cluster.lead
    val palette = LocalFeedPalette.current
    val context = LocalContext.current
    var expanded by remember(cluster.id) { mutableStateOf(false) }
    // On screen: a picture that turns up for this card while it shows as text waits until it's off screen.
    DisposableEffect(item.id) {
        FeedImages.cardShown(item.id)
        onDispose { FeedImages.cardHidden(item.id) }
    }
    // The lighter feed never looks a picture up (no data, no waiting).
    val image = if (light) StoryImage(null, pending = false) else rememberStoryImage(item)
    var loading by remember(image.url) { mutableStateOf(image.url != null) }
    var failed by remember(image.url) { mutableStateOf(false) }
    // The card's shape is decided the first time it shows and kept for the session: with a
    // picture slot when the picture is known (or, on the first screen, still being looked up),
    // else as a text card, even if a picture turns up later. Only a first-screen lookup that
    // finds nothing can still drop its slot. A picture known to be small (PictureSize) gets the
    // square thumbnail beside the headline instead of a stretched 16:9 crop.
    // Decided again when the feed is opened or pulled to refresh (FeedImages.layoutEpoch), so a card
    // whose picture arrived while it sat at the top doesn't stay text for the rest of the session.
    val layoutEpoch by FeedImages.layoutEpoch.collectAsState()
    val firstLayout = if (light) {
        PictureSize.Layout.NONE
    } else {
        remember(item.id, layoutEpoch) {
            // The picture as known right now, in case this card's image state hasn't caught up yet.
            val known = image.url ?: FeedImages.bestUrl(context, item)?.ifEmpty { null }
            FeedImages.layoutFor(item.id) ?: FeedImages.rememberLayout(
                item.id,
                when {
                    !(known != null || (image.pending && allowPendingSlot)) -> PictureSize.Layout.NONE
                    FeedImages.isLarge(context, item) == false -> PictureSize.Layout.THUMB
                    else -> PictureSize.Layout.LARGE
                },
            )
        }
    }
    // A text card whose picture turns up while it is wholly below the top of the screen takes it
    // now, growing open (only what is below it moves); at or above the top it stays text until it
    // is laid out again off screen, so the lines being read never jump (FeedImages.promote).
    var grownLayout by remember(item.id) { mutableStateOf<PictureSize.Layout?>(null) }
    val canGrow = !light && firstLayout == PictureSize.Layout.NONE
    LaunchedEffect(item.id, image.url) {
        if (!canGrow || grownLayout != null || image.url == null || !mayGrow()) return@LaunchedEffect
        val grown = if (FeedImages.isLarge(context, item) == false) PictureSize.Layout.THUMB else PictureSize.Layout.LARGE
        FeedImages.growLayout(item.id, grown)
        grownLayout = grown
    }
    val layout = grownLayout ?: firstLayout
    val withSlot = layout == PictureSize.Layout.LARGE
    val thumb = layout == PictureSize.Layout.THUMB && image.url != null
    val showImage = !light && withSlot && (image.pending || image.url != null)
    val pad = if (light) 12.dp else 16.dp
    val request = remember(image.url) {
        image.url?.let { ImageRequest.Builder(context).data(it).crossfade(150).build() }
    }

    // A card the "New stories" pill just brought to the top: an accent rim that fades out.
    val flash by animateFloatAsState(
        targetValue = if (fresh) 1f else 0f,
        animationSpec = tween(durationMillis = if (fresh) 250 else 1200),
        label = "freshFlash",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (canGrow) Modifier.animateContentSize(tween(durationMillis = 260)) else Modifier)
            .feedSurface(look, CardShape)
            .then(if (flash > 0f) Modifier.border(2.dp, palette.accent.copy(alpha = flash), CardShape) else Modifier),
    ) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.feed_open_story)) { onOpen(item) }) {
            if (showImage) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (lead && wide) 2f else 16f / 9f)
                        .shimmer(active = image.pending || loading, base = palette.placeholder, highlight = palette.shimmer),
                ) {
                    if (request != null && failed) {
                        // Keep the reserved space rather than collapsing the card under the finger.
                        val favicon = remember(item.id, item.publisherSite) { FeedParser.faviconUrl(FeedImages.faviconSite(item)) }
                        if (favicon != null) {
                            Box(Modifier.align(Alignment.Center)) { LogoBadge(favicon, 40.dp, padding = 4.dp) }
                        }
                    } else if (request != null) {
                        AsyncImage(
                            model = request,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            onLoading = { loading = true },
                            onSuccess = { loading = false },
                            onError = {
                                loading = false
                                failed = true
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        val host = remember(item.id, item.publisherSite) { FeedParser.host(FeedImages.faviconSite(item)) }
                        if (host != null && !loading && !host.contains("news.google")) {
                            DomainChip(host, Modifier.align(Alignment.BottomEnd).padding(10.dp))
                        }
                    }
                }
            }
            cluster.exploring?.let { topic ->
                // Feed learning v2: an exploration slot says so (docs/LEARNING.md).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = if (showImage) 12.dp else 16.dp),
                ) {
                    Icon(Icons.Rounded.Explore, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    // Adjacent: what of yours it relates to ("Because you read about X"). From the Top
                    // stories pool: says so ("Top stories · Science").
                    val related = cluster.related
                    val label = when {
                        related != null -> stringResource(R.string.feed_related_because, related)
                        !TopStories.isPool(item.sourceId) -> stringResource(R.string.feed_exploring, topic)
                        topic.equals(TopStories.TOPIC, ignoreCase = true) -> stringResource(R.string.feed_top_stories_title)
                        else -> stringResource(R.string.feed_top_stories_exploring, topic)
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            // Reading & touch: Text size, Font and Line spacing set the headline and summary; the
            // lighter feed is compact.
            val readingFamily = if (reading.font == ReadingFont.ATKINSON) AtkinsonHyperlegible else null
            val titleSize = when {
                light -> 17f
                lead && wide -> 22f
                else -> 20f
            }
            val titleLine = when {
                light -> 23f
                lead && wide -> 28f
                else -> 26f
            }
            // Thumbnail layout (a small picture, PictureSize): headline and summary beside a square picture.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = reading.fontSize(titleSize).sp,
                    lineHeight = reading.lineHeight(titleSize, titleLine).sp,
                ).let { if (readingFamily != null) it.copy(fontFamily = readingFamily) else it },
                fontWeight = FontWeight.Medium,
                color = palette.text,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = pad, end = pad, top = if (cluster.exploring != null) 4.dp else if (showImage) 14.dp else if (light) 12.dp else 18.dp)
                    .semantics { heading() },
            )
            if (!light) {
                item.summary?.let { summary ->
                    val body = MaterialTheme.typography.bodyMedium
                    val bodySize = if (body.fontSize.isSpecified) body.fontSize.value else 14f
                    val bodyLine = if (body.lineHeight.isSpecified) body.lineHeight.value else 20f
                    Text(
                        text = summary,
                        style = body.copy(fontSize = reading.fontSize(bodySize).sp, lineHeight = reading.lineHeight(bodySize, bodyLine).sp)
                            .let { if (readingFamily != null) it.copy(fontFamily = readingFamily) else it },
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = pad, end = pad, top = 6.dp),
                    )
                }
            }
            }
            if (thumb && request != null) {
                Box(
                    Modifier
                        .padding(top = if (cluster.exploring != null) 4.dp else 18.dp, end = pad)
                        .size(if (lead && wide) 112.dp else 88.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .shimmer(active = loading, base = palette.placeholder, highlight = palette.shimmer),
                ) {
                    if (!failed) {
                        AsyncImage(
                            model = request,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            onLoading = { loading = true },
                            onSuccess = { loading = false },
                            onError = {
                                loading = false
                                failed = true
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            }
            StoryFooter(item, cluster.otherSources.ifEmpty { cluster.others.distinctBy { it.publisher.lowercase() } }, expanded, { expanded = !expanded }, liked, saved, onLike, onShare, onReact, compact = light, appLanguage = appLanguage)
        }
        if (expanded && cluster.others.isNotEmpty()) {
            OtherCoverage(cluster.others, onOpen)
        }
    }
}

/**
 * The Top stories card ([TopStories]): the biggest headlines right now, one per event, each a row
 * with its outlet and age that opens the story. Its menu hides these headlines or turns the card
 * off (Settings › Your feed › Topics), each with Undo.
 */
@Composable
private fun TopStoriesCard(
    cluster: FeedCluster,
    look: FeedLook,
    onOpen: (FeedItem) -> Unit,
    onHide: () -> Unit,
    onTurnOff: () -> Unit,
) {
    val palette = LocalFeedPalette.current
    val shown = LocalFeedShown.current
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(shown) { if (!shown) menu = false }
    Column(Modifier.fillMaxWidth().feedSurface(look, CardShape).padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, top = 4.dp)) {
            Icon(Icons.Rounded.Newspaper, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
            Text(
                text = stringResource(R.string.feed_top_stories_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.text,
                modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
            )
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.feed_top_stories_options), tint = palette.icon, modifier = Modifier.size(24.dp))
                }
                DropdownMenu(expanded = menu && shown, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.feed_top_stories_hide)) },
                        leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                        onClick = {
                            menu = false
                            onHide()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.feed_top_stories_turn_off)) },
                        leadingIcon = { Icon(Icons.Rounded.Block, null) },
                        onClick = {
                            menu = false
                            onTurnOff()
                        },
                    )
                }
            }
        }
        cluster.items.forEachIndexed { i, story ->
            if (i > 0) HorizontalDivider(color = palette.textSecondary.copy(alpha = 0.15f), modifier = Modifier.padding(horizontal = 16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = stringResource(R.string.feed_open_story)) { onOpen(story) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = story.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = palette.text,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    val favicon = remember(story.id, story.publisherSite) { FeedParser.faviconUrl(FeedImages.faviconSite(story)) }
                    if (favicon != null) {
                        LogoBadge(favicon, 16.dp, padding = 1.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = story.publisher + " \u00B7 " + timeAgo(LocalContext.current, story.publishedAt),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Up to three other outlets' icons, overlapping, then "+4 sources", Discover style. Tapping it
 * opens the list of the other articles under the card.
 */
@Composable
private fun SourceStack(sources: List<FeedItem>, expanded: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalFeedPalette.current
    val label = context.resources.getQuantityString(R.plurals.fold_feed_more_sources, sources.size, sources.size)
    val action = stringResource(if (expanded) R.string.fold_feed_hide_coverage else R.string.fold_feed_show_coverage)
    BoxWithConstraints {
    // Narrow: fewer icons, then no label, then nothing; never squeezes the source name.
    val room = maxWidth
    if (room < 32.dp) return@BoxWithConstraints
    val iconCount = when {
        room >= 120.dp -> 3
        room >= 100.dp -> 2
        else -> 1
    }
    // Fold: the label is "+9 sources" when it fits, else just "+9", else nothing; never an
    // ellipsised word ("+9 so…").
    val icon = 20.dp
    val step = 13.dp
    val shownCount = minOf(iconCount, sources.size)
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge
    val shortLabel = stringResource(R.string.fold_feed_more_sources_short, sources.size)
    val labelRoom = room - 12.dp - (icon + step * (shownCount - 1)) - 6.dp - 1.dp
    val shownLabel = remember(label, shortLabel, labelStyle, labelRoom, density) {
        fun widthOf(text: String) = with(density) {
            textMeasurer.measure(text, style = labelStyle, maxLines = 1, softWrap = false).size.width.toDp()
        }
        when {
            widthOf(label) <= labelRoom -> label
            widthOf(shortLabel) <= labelRoom -> shortLabel
            else -> null
        }
    }
    Row(
        modifier = Modifier
            .clip(PillShape)
            .clickable(onClickLabel = action, onClick = onToggle)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shown = sources.take(shownCount)
        Box(Modifier.width(icon + step * (shown.size - 1)).height(icon)) {
            shown.forEachIndexed { i, source ->
                val favicon = remember(source.id, source.publisherSite) { FeedParser.faviconUrl(FeedImages.faviconSite(source)) }
                Box(
                    modifier = Modifier
                        .padding(start = step * i)
                        .size(icon)
                        .clip(CircleShape)
                        .background(palette.card, CircleShape)
                        .padding(1.5.dp),
                ) {
                    if (favicon != null) {
                        LogoBadge(favicon, icon - 3.dp, padding = 1.5.dp)
                    } else {
                        Box(
                            Modifier.fillMaxSize().clip(CircleShape).background(palette.badge),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = source.publisher.take(1).uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                fontWeight = FontWeight.Bold,
                                color = InkLight,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        if (shownLabel != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = shownLabel,
                style = labelStyle,
                color = palette.textSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
    }
    }
}

/** The other articles about the same event: icon, outlet and age, then the headline; each opens on its own. */
@Composable
private fun OtherCoverage(others: List<FeedItem>, onOpen: (FeedItem) -> Unit) {
    val palette = LocalFeedPalette.current
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Box(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.cardRim.copy(alpha = maxOf(palette.cardRim.alpha, 0.12f))),
        )
        others.forEach { other ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(other) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val favicon = remember(other.id, other.publisherSite) { FeedParser.faviconUrl(FeedImages.faviconSite(other)) }
                    if (favicon != null) {
                        LogoBadge(favicon, 18.dp)
                    } else {
                        Dot(palette.accent, 14.dp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = other.publisher,
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = " \u00B7 " + timeAgo(LocalContext.current, other.publishedAt),
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textSecondary,
                        maxLines = 1,
                    )
                }
                Text(
                    text = other.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = palette.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** "hollywoodreporter.com" over the bottom-right of the picture. */
@Composable
private fun DomainChip(host: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(PillShape)
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Link, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(host, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun StoryFooter(
    item: FeedItem,
    otherSources: List<FeedItem>,
    expanded: Boolean,
    onToggleSources: () -> Unit,
    liked: Boolean,
    saved: Boolean,
    onLike: () -> Unit,
    onShare: () -> Unit,
    onReact: (Reaction) -> Unit,
    compact: Boolean = false,
    appLanguage: String? = null,
) {
    val palette = LocalFeedPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = if (compact) 12.dp else 16.dp, end = 0.dp, top = if (compact) 2.dp else 6.dp, bottom = if (compact) 0.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Source, age and the other outlets share what the action buttons leave. The source name
        // comes first (up to 62% of that space, at least ~80 dp on any card), then the age; the
        // "+N sources" stack takes the rest and shrinks (fewer icons, then no label) before the
        // name is ever ellipsised to nothing.
        BoxWithConstraints(Modifier.weight(1f)) {
            val nameMax = (maxWidth * 0.62f).coerceAtLeast(minOf(80.dp, maxWidth - 44.dp).coerceAtLeast(0.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val favicon = remember(item.id, item.publisherSite) { FeedParser.faviconUrl(FeedImages.faviconSite(item)) }
                if (favicon != null) {
                    LogoBadge(favicon, 22.dp)
                } else {
                    Dot(palette.accent, 16.dp)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = item.publisher,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = nameMax),
                )
                Text(
                    text = " \u00B7 " + timeAgo(LocalContext.current, item.publishedAt),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
                if (otherSources.isNotEmpty()) {
                    Box(Modifier.weight(1f).padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
                        SourceStack(otherSources, expanded, onToggleSources)
                    }
                }
            }
        }
        val likeLabel = stringResource(R.string.fold_feed_more_like_this)
        IconToggleButton(checked = liked, onCheckedChange = { onLike() }, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = likeLabel,
                tint = if (liked) palette.accent else palette.icon,
                modifier = Modifier.size(24.dp),
            )
        }
        IconButton(onClick = onShare, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.fold_feed_share), tint = palette.icon, modifier = Modifier.size(24.dp))
        }
        StoryMenu(item, saved, onReact, appLanguage)
    }
}

/** The Android share sheet with the headline and the article link (the publisher's, when known). */
private fun shareStory(host: FeedHost, item: FeedItem) {
    val link = FeedImages.shareLink(item)
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, item.title)
        .putExtra(Intent.EXTRA_TEXT, "${item.title}\n$link")
    runCatching { host.startActivityFromFeed(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun StoryMenu(item: FeedItem, saved: Boolean, onReact: (Reaction) -> Unit, appLanguage: String? = null) {
    val context = LocalContext.current
    val palette = LocalFeedPalette.current
    var open by remember { mutableStateOf(false) }
    val shown = LocalFeedShown.current
    LaunchedEffect(shown) { if (!shown) open = false }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.fold_feed_more_options), tint = palette.icon, modifier = Modifier.size(24.dp))
        }
        DropdownMenu(expanded = open && shown, onDismissRequest = { open = false }) {
            val label = remember(item.id) { FeedLearning.sourceLabel(FeedStore.get(context), item) }
            // Discover's Follow / Not interested in the story's strongest entity and its topic.
            val subjects = remember(item.id, open) { if (open) FeedLearning.subjects(FeedStore.get(context), item) else emptyList() }
            val entity = subjects.firstOrNull { it.kind == StorySubjects.Kind.ENTITY }
            val topic = subjects.firstOrNull { it.kind == StorySubjects.Kind.TOPIC }
            fun followRow(s: StorySubjects.Subject?, reaction: Reaction) = s?.let {
                if (it.following) {
                    Triple(reaction, Icons.Rounded.CheckCircle, context.getString(R.string.feed_following, it.label))
                } else {
                    Triple(reaction, Icons.Rounded.AddCircleOutline, context.getString(R.string.feed_follow, it.label))
                }
            }
            fun muteRow(s: StorySubjects.Subject?, reaction: Reaction) =
                s?.let { Triple(reaction, Icons.Rounded.DoNotDisturbOn, context.getString(R.string.feed_not_interested_in, it.label)) }
            listOf(
                if (saved) {
                    Triple(Reaction.SAVE, Icons.Rounded.BookmarkRemove, stringResource(R.string.feed_unsave_story))
                } else {
                    Triple(Reaction.SAVE, Icons.Rounded.BookmarkAdd, stringResource(R.string.feed_save_story))
                },
                // Translate: only when the story's feed says it's in another language than the app.
                if (StoryLanguage.offer(item.language, appLanguage)) {
                    Triple(Reaction.TRANSLATE, Icons.Rounded.Translate, stringResource(R.string.translate_story_menu))
                } else {
                    null
                },
                Triple(Reaction.WHY, Icons.Rounded.Info, stringResource(R.string.feed_why_this_story)),
                followRow(entity, Reaction.FOLLOW_ENTITY),
                followRow(topic, Reaction.FOLLOW_TOPIC),
                Triple(Reaction.LESS, Icons.Rounded.ThumbDown, stringResource(R.string.fold_feed_less_like_this)),
                muteRow(entity, Reaction.MUTE_ENTITY),
                muteRow(topic, Reaction.MUTE_TOPIC),
                Triple(Reaction.MUTE, Icons.Rounded.Block, stringResource(R.string.fold_feed_not_interested, label)),
                Triple(Reaction.MUTE_WORDS, Icons.Rounded.SpeakerNotesOff, stringResource(R.string.mute_story_menu)),
                Triple(Reaction.HIDE, Icons.Rounded.VisibilityOff, stringResource(R.string.fold_feed_hide_story)),
            ).filterNotNull().forEach { (reaction, icon, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    leadingIcon = { Icon(icon, null) },
                    onClick = {
                        open = false
                        onReact(reaction)
                    },
                )
            }
        }
    }
}

/**
 * From your reading ([ReadingAdds]): "You read a lot about X. Add it as a topic?" with Add, Not now
 * (30 days) and Never. At most one a day; it stays until answered.
 */
@Composable
private fun ReadingSuggestionCard(
    candidate: ReadingAdds.Candidate,
    look: FeedLook,
    onAdd: () -> Unit,
    onNotNow: () -> Unit,
    onNever: () -> Unit,
) {
    val palette = LocalFeedPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .feedSurface(look, CardShape)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.reading_from_your_reading),
                style = MaterialTheme.typography.labelLarge,
                color = palette.textSecondary,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(
                if (candidate.kind == ReadingAdds.Kind.TOPIC) R.string.reading_suggest_topic else R.string.reading_suggest_publication,
                candidate.label,
            ),
            style = MaterialTheme.typography.titleMedium,
            color = palette.text,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onNever) { Text(stringResource(R.string.reading_never), color = palette.textSecondary) }
            TextButton(onClick = onNotNow) { Text(stringResource(R.string.reading_not_now), color = palette.accent) }
            FilledTonalButton(onClick = onAdd) { Text(stringResource(R.string.reading_add)) }
        }
    }
}

@Composable
private fun StatusCard(state: FeedRepository.State, look: FeedLook, onRetry: () -> Unit, onCustomise: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .feedSurface(look, CardShape)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            !state.loaded || state.refreshing -> {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.fold_feed_loading), style = MaterialTheme.typography.bodyLarge)
            }
            state.error -> {
                Text(stringResource(R.string.fold_feed_error), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.fold_feed_retry)) }
            }
            else -> {
                Text(stringResource(R.string.fold_feed_empty), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onCustomise) { Text(stringResource(R.string.fold_feed_customise)) }
            }
        }
    }
}

/**
 * The line between new cards and cards you saw before ([FeedFreshness]): "Seen earlier", or at the
 * top "You're all caught up" when nothing is new since you last looked.
 */
@Composable
private fun SeenLine(caughtUp: Boolean) {
    val palette = LocalFeedPalette.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp).semantics(mergeDescendants = true) { heading() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(palette.textSecondary.copy(alpha = 0.35f)))
            Text(
                text = stringResource(if (caughtUp) R.string.fold_feed_caught_up else R.string.feed_seen_earlier),
                style = MaterialTheme.typography.labelLarge.withShadow(backdropShadow()),
                color = palette.textSecondary,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Box(Modifier.weight(1f).height(1.dp).background(palette.textSecondary.copy(alpha = 0.35f)))
        }
        if (caughtUp) {
            Text(
                text = stringResource(R.string.feed_caught_up_detail),
                style = MaterialTheme.typography.bodySmall.withShadow(backdropShadow()),
                color = palette.textSecondary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Footer(state: FeedRepository.State, onCustomise: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.fold_feed_caught_up), style = MaterialTheme.typography.titleSmall)
        val sub = if (state.error) {
            stringResource(R.string.fold_feed_offline)
        } else if (state.updatedAt > 0) {
            stringResource(R.string.fold_feed_updated, timeAgo(LocalContext.current, state.updatedAt))
        } else {
            null
        }
        if (sub != null) {
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onCustomise) { Text(stringResource(R.string.fold_feed_settings_title)) }
    }
}

/** "now", "5m", "3h", "2d" in English, worded in the app's language ([TimeAgo]). */
private fun timeAgo(context: Context, at: Long): String {
    val ago = TimeAgo.of(at, System.currentTimeMillis())
    return when (ago.unit) {
        TimeAgo.Unit.NOW -> context.getString(R.string.feed_time_now)
        TimeAgo.Unit.MINUTES -> context.getString(R.string.feed_time_minutes, ago.count.toInt())
        TimeAgo.Unit.HOURS -> context.getString(R.string.feed_time_hours, ago.count.toInt())
        TimeAgo.Unit.DAYS -> context.getString(R.string.feed_time_days, ago.count.toInt())
    }
}

/** One "Why this story?" reason in the app's language. */
private fun whyText(context: Context, reason: WhyThis.Reason): String = when (reason.kind) {
    WhyThis.Kind.FOLLOW -> context.getString(R.string.why_follow, reason.name)
    WhyThis.Kind.READ_ABOUT -> context.getString(R.string.why_read_about, reason.name)
    WhyThis.Kind.OFTEN_READ -> context.getString(R.string.why_often_read, reason.name)
    WhyThis.Kind.EXPLORING -> context.getString(R.string.feed_exploring, reason.name)
    WhyThis.Kind.LATEST_FROM -> context.getString(R.string.why_latest_from, reason.name)
    WhyThis.Kind.TOP_STORIES -> context.getString(R.string.why_top_stories)
    WhyThis.Kind.RELATED -> context.getString(R.string.why_related, reason.name)
    WhyThis.Kind.NEW_FOR_YOU -> context.getString(R.string.why_new_for_you)
}

/**
 * The grid's standard fling (Compose's spline decay, exactly as on the cover), started with the
 * release velocity the feed panel measured itself from every event of the gesture when that is
 * clearly faster in the same direction than what Compose measured. Compose tracks the pointer from
 * the window's raw screen coordinates; after a fold/unfold those (or the events Compose got) can
 * disagree with the view, and a fast swipe came out as a crawl that stopped dead on release. On a
 * normal screen the two velocities match and nothing changes. Ported from Origami; logged under
 * the feed's log tag.
 */
private class FeedFlingBehavior(
    private val base: androidx.compose.foundation.gestures.FlingBehavior,
    private val host: FeedHost,
    private val maxVelocity: Float,
) : androidx.compose.foundation.gestures.FlingBehavior {
    // A fling handed on by the pill row arrives here with no vertical velocity, and the panel has
    // none for it either (a pill swipe keeps no release velocity), so the list doesn't move.
    override suspend fun androidx.compose.foundation.gestures.ScrollScope.performFling(initialVelocity: Float): Float {
        val own = host.takeReleaseVelocity()
        var velocity = initialVelocity
        if (own != null && kotlin.math.abs(own) > kotlin.math.abs(initialVelocity) * 1.25f &&
            (kotlin.math.abs(initialVelocity) < 1f || kotlin.math.sign(own) == kotlin.math.sign(initialVelocity))
        ) {
            velocity = own.coerceIn(-maxVelocity, maxVelocity)
        }
        val line = "compose=${initialVelocity.toInt()} panel=${own?.toInt()} used=${velocity.toInt()} lanes=${host.lanes}"
        dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.lastFling = line
        android.util.Log.d(dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG, "fling: $line")
        return with(base) { performFling(velocity) }
    }
}
