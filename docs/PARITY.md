# Parity with Origami

One row per behaviour that Enhanced Feed shares with Origami's -1 feed (and, where the two meet,
with Enhanced Glance). This is the short index; the reasoning and details stay in
[PLAN.md](PLAN.md#parity-with-origami) and [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md).

**Canonical list:** Origami's
[docs/PARITY.md](https://github.com/dawnofwar911/origami/blob/main/docs/PARITY.md). When it is on
Origami `main`, it wins and this file follows its rows. It is on Origami `main` since PR #36
merged as `6a14f16` (2026-12-29), so it is canonical. Once Origami removes its built-in feed
(gap list #14), this file and Enhanced Feed's fixtures become the canonical ones.

Compared against: Origami `main` @ `f28c0d7` (PR #33, review fixes) and `1514705` (PR #31, test
bundle 3); Enhanced Feed `feed-parity` @ `92901cd`. Parity stage 1 (golden fixtures): Origami PR #36
`f509d02`, Enhanced Feed `0527438`.

Paths are shortened: **O:** = Origami `lawnchair/src/app/lawnchair/`, **O-lc:** = Origami
`lawnchair/src/com/google/android/libraries/launcherclient/`, **EF:** = Enhanced Feed
`app/src/main/java/dev/dawnofwar911/enhancedfeed/`.

| Behaviour | Origami commit / file | Enhanced commit / file | Known gap |
| --- | --- | --- | --- |
| Feed data layer: Google News + RSS, ranking, clustering, view memory | `1514705` O: `feed/FeedRepository.kt`, `FeedParser.kt`, `FeedRanker.kt`, `StoryClusterer.kt`, `FeedViewMemory.kt`, `FeedStore.kt` | `3d9e954` (M1) EF: `feed/` (same names) | None known; golden fixture `feed_ranker.json` (ranker + clusterer) passes (a v1 weights map still ranks exactly as v1, `learning/WeightsScorer`). Refresh as Origami: on open, stories stale after an hour, strip every 2 min while shown (25 s while a followed match is live, see the football row); no background worker in either. |
| On-device learning | O: `feed/FeedLearning.kt`, `FeedStore.kt` (v1: one multiplicative weight per topic / source / publisher, 0.25–4.0, 0 = mute, no decay) | Feed learning v2 (PR "Feed learning v2") EF: `learning/` (pure), `feed/FeedLearning.kt`, `feed/FeedRanker.kt`, `feed/FeedStore.kt` (`learning_v2`), `ui/settings/InterestsSettings.kt`; design in [LEARNING.md](LEARNING.md) | **EF-only, diverged from Origami v1 by design.** Entity-level interests (people, teams, companies, places from StoryClusterer) plus topic/outlet/source; short-term (3 d) and long-term (60 d) layers with lazy decay; dwell normalised by length; impressions (repeated scroll-past, capped per session); share; ~1 in 8 exploration slots; "Your interests" screen (follow / mute / reset, Fresh start, Reset all); "Why this story?". v1 weights migrate into the long-term layer (mutes kept); the Origami handover's weights go the same way (`FeedImportPlan.planInterests`, v1's merge rules). **Sync rule:** Origami keeps v1; don't port v2 back unless asked, and don't port Origami's v1 learning changes into EF. Ranking, clustering and the diversity rules stay shared. |
| Feed look: FeedScreen, strip pills (weather, F1, football), Google Sans Flex, Material 3 Expressive shapes | `1514705` O: `feed/FeedScreen.kt`, `FeedStrip.kt` | `3d9e954`, `0350aa2` (typography), `646e32f` EF: `ui/FeedScreen.kt`, `feed/FeedStrip.kt`, `glance/GlanceF1.kt`, `glance/GlanceFootball*.kt`, `ui/theme/` | None known. |
| Football strip pill: live match, score, minute, result | O: `feed/FeedStrip.kt` (team page `nextEvent`, 2 min cache); Enhanced Glance `20e2c9f` (PR #5, `eg-football-live` @ `c48538d`, logic in `7740068`): `smartspace/glance/GlanceFootball.kt`, `GlanceFootballClock.kt`, `FootballLive.kt`, `smartspace/provider/FootballProvider.kt` | `2e8dc8c` (PR #5) EF: `glance/GlanceFootball.kt`, `glance/GlanceFootballClock.kt` (copied), `glance/FootballStripLive.kt` (FootballProvider's merge / live-window / phase rules, pure), `feed/FeedStrip.kt`, `feed/FeedRepository.kt` (`stripRefreshDelayMs`), `ui/FeedScreen.kt` (ticking minute); tests + ESPN fixtures from EG (`app/src/test/resources/football/`) | **EF now matches EG's live logic.** Cause (29 Dec 2026, Spurs v Brighton): ESPN's team page jumps to the next fixture once a match starts and is edge-cached 137–210 s, so the pill showed "Man City v Spurs · Sun 4:30pm" mid-match. Now: matches from fixtures, team page, results (when the previous fixture kicked off in the last 3 h) and what was seen before; a match in its live window (5 min before kick-off to 5 min after full time) is read from the league scoreboard, then the summary; the last score is kept if a fetch drops it; the minute ticks on the device (`45'+2'`, `HT`); `FT` for 2 h. Differences, by design: EF fetches only while the feed is on screen (25 s in a live window, at once on open), no service or alarm (EG's `FootballLive` loop / `FootballLiveService` not ported); upcoming fixtures show from 7 days ahead (EG: 24 h). **Origami** still reads the team page only, so it has the same bug; Origami to follow. |
| Header date ticks over at midnight / date, time or zone change | `f28c0d7` (PR #33) O: `feed/FeedScreen.kt` (`rememberToday`: waits to midnight + slack; `DATE_CHANGED` / `TIME_SET` / `TIMEZONE_CHANGED`) | `646e32f` EF: `ui/WallClock.kt` (`rememberWallClock`: every full hour, same broadcasts, each open), `ui/FeedClock.kt` | Date: fixed in both (Origami's fix landed on `main` in PR #33, so it is no longer pending). **Greeting**: Origami reads `LocalTime.now()` without a tick, so "Good morning/afternoon/evening" can stay stale across 05:00 / 12:00 / 18:00 while the feed stays composed (it only recomposes at midnight or on open); Feed ticks it hourly. Origami to follow. |
| Fold fling-speed fix (`FeedFlingBehavior`), `logPanelState` | `1514705` O: `feed/FeedScreen.kt`, `feed/FoldFeedOverlay.kt` | `839224a` EF: `overlay/FeedPanelView.kt` (`takeReleaseVelocity`), `ui/FeedScreen.kt` | Feed's panel measures release velocity with its own VelocityTracker (no launcher view); same thresholds. |
| Glass: wallpaper copy (HomeBackdrop), compositor blur fallback, live capture via Shizuku, power save | `1514705` O: `blur/GlassBlur.kt`, `blur/LiveWallpaperCapture.kt`, HomeBackdrop in `LawnchairLauncher.kt` | `839224a`, `0350aa2`, `646e32f` (battery saver) EF: `blur/WallpaperBackdrop.kt`, `blur/GlassBlur.kt`, `blur/LiveWallpaperCapture.kt`, `LiveWallpaperStream.kt` | Adapted: one copy per feed window; no depth blur; wallpaper offset fixed at the first page (another launcher doesn't report offsets); no stretch while resizing. Not possible from a separate app. |
| Host glass keys (`dev.dawnofwar911.glass.*`: version, enabled, style, radius, opacity, tint, wallpaper_capture) | `1514705` O: `feed/FeedGlassExtras.kt` (sent in `windowAttached2` via `LauncherClient.redraw`, re-sent on change / screen change) | `839224a`, `0350aa2` EF: `overlay/HostGlass.kt`; LAUNCHER_INTEGRATION.md §3 | None known. Feed's own settings apply under the legacy `windowAttached` (no bundle). |
| Host glass `dark` (launcher's effective theme for menus, snackbars, palette, bar icons) | `1514705` O: `feed/FeedGlassExtras.kt` (`KEY_DARK`, `Utilities.isDarkTheme`, re-sent on theme / night-mode change) | `646e32f` EF: `overlay/HostGlass.kt`, `ui/FeedDarkness.kt` | With glass and a `tint`, Feed lets the tint's lightness win over `dark` (so text and theme agree); absent, it follows system night mode. |
| Overlay protocol (`ILauncherOverlay`, `WINDOW_OVERLAY`, api 7, scroll / open / close, status) | `1514705` O-lc: `LauncherClient.java`, `BaseClientService.java`, `LauncherClientService.java`; O: `feed/FoldFeedOverlay.kt`, `FeedBridge.kt` | `e17bd3a` (M2), `0350aa2`, `646e32f`, `92901cd` EF: `overlay/FeedOverlayService.kt`, `FeedOverlayWindow.kt`, `OverlayOwners.kt`, `FeedPanelView.kt` | `f28c0d7`: Origami now reads the overlay API version from the selected provider (not always the Google app) and watches its package; Feed reports `service.api.version` 7. None known. |
| One overlay window per launcher; visible activity claims the binder; rebind on binding death | `1514705` O-lc: `LauncherClient.java` (`claimOverlay()` from `onStart`/`onResume`, detach on destroy), `BaseClientService.java` + `LauncherClientBridge.java` (`onBindingDied` → rebind) | `0350aa2`, `646e32f` EF: `overlay/FeedOverlayService.kt` (reusable binder, clean re-attach, sync teardown), diagnostics "launcher window visible"; LAUNCHER_INTEGRATION.md §4 | None known (Feed's patch `origami-pr31-overlay-claim.patch` merged in Origami and removed here in `646e32f`). |
| BAL / activity starts from the overlay (Android 14+) | `1514705` O-lc: `BaseClientService.java` (adds `BIND_ALLOW_ACTIVITY_STARTS` on API 34+), `LauncherClientBridge.java` | `839224a`, `646e32f`, `92901cd` EF: `overlay/OverlayActivityStarter.kt`, `overlay/LaunchCheck.kt`; LAUNCHER_INTEGRATION.md §2 | Hosts without the flag need Feed's "Display over other apps" fallback; Origami has the flag, so none there. |
| Provider whitelist (`FeedBridge`, signature hash `0xa5fc8e14`) | `1514705` O: `FeedBridge.kt` | `d8bae03` docs/PLAN.md (signature hash) | Builds are now v3-rotated to `feed-release` (SHA-256 `51:D5:68:8B:…:A1:8C`, `Signature.hashCode()` `0x25353b74`; signing/README.md). `0xa5fc8e14` (retired public CI key) still matches via `signingCertificateHistory`, but Origami should trust the new cert, preferably with `hasSigningCertificate(pkg, sha256, CERT_INPUT_SHA256)`. |
| Undo / "more like this" snackbar timeout | `1514705` O: `feed/FeedScreen.kt` (`SnackbarDuration.Long`) | `839224a` EF: `ui/FeedScreen.kt` (Long for Undo, Short for "more like this", dismissed on close) | Origami doesn't dismiss the snackbar when the feed closes (its `FeedScreen.kt` only dismisses the previous one before showing the next; no `LocalFeedShown` hook), so an Undo can still be showing when the feed reopens within 10 s. Origami to follow. |
| Diagnostics and debug report | `1514705` O: `feed/FeedDiagnostics.kt`, `debug/FoldDebugReport.kt` | `839224a`, `0350aa2`, `646e32f` EF: `feed/FeedDiagnostics.kt`, `feed/FeedDebugReport.kt` | Feed adds overlay-only fields (client, host glass, raw bundle, blocked starts); shared as a file. |
| Settings rows (PreferenceScaffold, groups, switch / slider / warning) and Glass & blur wallpaper group | `1514705` O: `ui/preferences/` components | `839224a` EF: `ui/settings/PreferenceComponents.kt`, `FeedSettings.kt` | Haptics (MSDL), per-screen selector and search left out (launcher-only). |
| Golden fixtures (byte-identical JSON in every app; `expect` = Origami's answer) | `6a14f16` (PR #36, merged; was `f509d02`) O: `fold/parity/fixtures/feed_ranker.json`, runner `fold/parity/test/app/lawnchair/parity/` | `0527438` EF: `app/src/test/resources/feed_ranker.json`, `app/src/test/java/dev/dawnofwar911/enhancedfeed/parity/` (kotlinx-serialization-json, CI `testDebugUnitTest`) | `glance_notices.json` and `now_playing_match.json` run in Enhanced Glance. Change a fixture only together with the code in all apps. |
| Glance cards, buttons, Now Playing, GLANCE_POST, launcher API | — | — | Glance-side behaviours; see Enhanced Glance's [docs/PARITY.md](https://github.com/dawnofwar911/enhanced-glance/blob/glance-parity/docs/PARITY.md). |

## Gaps found while writing this (2026-12-29)

- ~~Origami's `docs/PARITY.md` is in draft PR #36.~~ Resolved: it is on Origami `main` (`6a14f16`).
- The midnight header date is fixed on both sides now (Origami PR #33, `f28c0d7`); only the greeting
  still differs (above).
- Origami doesn't dismiss the Undo snackbar when the feed closes (above).

## Built-in feed removal hand-over (2026-12-29, branch `ef-handover`)

Origami is removing its built-in feed, so Enhanced Feed becomes the only -1 page implementation.

| # | Behaviour | Enhanced Feed |
| --- | --- | --- |
| 5 | Sources, learning and stories move | `import_settings` through the exported, signature-checked `FeedImportProvider` (`ContentResolver.call`), LAUNCHER_INTEGRATION.md §6. Origami's `fold_feed` file and key names (sources, known_defaults, weights, hidden, liked, strip_*, background_opacity) plus glass and teams by Origami's PreferenceManager keys. Enhanced Feed's own values win unless `overwrite`: weights merge per key, hidden/liked are unions, the rest fills only unset/default keys. Idempotent. EF: `importer/`. |
| 10 | Followed football teams | **Two lists, by decision.** Enhanced Feed (`feed_prefs`) and Enhanced Glance (`glance_prefs`) each keep their own `smartspace_football_teams`; with no shared store between the two apps this is the only option. Origami's exporter sends its one list to both imports. |


## Shared constants (origami-core v0.1.0)

The wire constants Enhanced Feed shares with Origami and Enhanced Glance now come from
[origami-core](https://github.com/dawnofwar911/origami-core) `v0.1.0` (`dc3b866`), a git submodule at
`core/` built as `:core-protocol`. All three apps pin the same tag, so a key can't drift on one side.

| Constant | Source now | Notes |
| --- | --- | --- |
| Host glass keys `dev.dawnofwar911.glass.*`, `STYLE_STANDARD` / `STYLE_LIQUID`, `VERSION` | `GlassKeys` | EF: `overlay/HostGlass.kt` aliases them; values byte-identical. `KEY_PREFIX` stays EF's own. |
| Origami package `dev.dawnofwar911.foldlauncher` | `Packages.ORIGAMI` | EF: `importer/ImportTrust.kt` `ORIGAMI_PACKAGE`. |
| Origami signing pins | local | `ImportTrust` keeps colon-less uppercase hex; core's `SigningPins` are colon-separated, so not aliased. |
