# Enhanced Feed: plan

Enhanced Feed is Origami's -1 feed as its own app: a reader you can open on its own, and a feed
provider that launchers which accept third-party feeds can show on their left-most page.
Package `dev.dawnofwar911.enhancedfeed`, minSdk 31, target 37.

## Architecture

```
app/
  aidl/com/google/android/libraries/launcherclient/   ILauncherOverlay(+Callback), from Origami
  feed/        data + ranking       (ported from Origami feed/)
    FeedModels, FeedParser, FeedRepository, FeedStore, FeedRanker, FeedLearning (v2: learning/),
    StoryClusterer, FeedImages, FeedViewMemory
  learning/    feed learning v2     (EF-only, pure Kotlin: interest model, signals, impressions,
               exploration, "why", codec/migration; docs/LEARNING.md)
  ui/          Compose UI           (FeedScreen, FeedStrip pills, liquid glass)
  overlay/     FeedOverlayService   the -1 screen provider launchers bind to
  FeedActivity launcher-less reader
core/          origami-core (git submodule, pinned to v0.1.0): :core-protocol, the wire constants
               shared with Origami and Enhanced Glance (GlassKeys, Packages, SigningPins, ...)
```

### How the launcher feed protocol works
A Launcher3-family launcher binds a service with action `com.android.launcher3.WINDOW_OVERLAY` and
data `app://<launcher package>:<uid>?v=<version>&cv=<client version>`. It then talks
`ILauncherOverlay`:

- `windowAttached` / `windowAttached2` hand us the launcher window's `LayoutParams` (its token) and a
  callback. We add our own window on that token and draw the feed in it with a `ComposeView`
  (with our own Lifecycle/SavedState owners, since there's no Activity).
- `startScroll` / `onScroll(progress)` / `endScroll` follow the user's swipe; we translate the panel and
  report back with `overlayScrollChanged`. `openOverlay` / `closeOverlay` snap it.
- `overlayStatusChanged` tells the launcher we're connected and have content.
- `onPause` / `onResume` / `setActivityState` pause refreshes and images while hidden.

Origami's FoldFeedOverlay already has the gesture and animation logic; it gets adapted to drive our
window instead of a view inside the launcher.

### Which launchers can show it

| Launcher | Shows Enhanced Feed? | How |
| --- | --- | --- |
| **Origami** (fold-launcher) | Yes, once Origami whitelists it | Origami's `FeedBridge` (Lawnchair's) lists only signature-whitelisted providers. After Origami adds `whitelist["dev.dawnofwar911.enhancedfeed"] = 0xa5fc8e14` to `FeedBridge.initializeWhitelist`, pick **Enhanced Feed** under Home screen → Feed provider. Until then, the same whitelist toggle as Lawnchair. |
| **Lawnchair** (14/15/16) | Yes, with the whitelist toggle | Turn on the debug menu (type `/lawnchairdebug` in the app drawer search), then in Settings → Debug menu switch on `pref_ignoreFeedWhitelist` ("Ignore feed whitelist" in newer builds). Enhanced Feed then appears under Home screen → Feed provider. Home screen → Feed must be on. |
| **Neo Launcher** | Yes | Its feed provider list is every app with a `WINDOW_OVERLAY` service; no whitelist. |
| **AIDL Bridge** (`amirz.aidlbridge`) | Yes | For launchers that only bind the Google app or the bridge: the bridge forwards the same protocol to the chosen provider. |
| **Samsung One UI Home** | No | Its left page is fixed to Samsung Free / Google Discover. Use the app on its own. |
| **Nova** | No | Its -1 page is Google Discover only, with no provider choice. |
| **Kvaesitso** | No | Not Launcher3-based; it has no overlay client. |

Some launchers only accept a Google-signed overlay in release builds; those can't be supported.

### How the overlay behaves (M2)
- **Opening**: the launcher's swipe right from the first home page drives the panel 1:1
  (`startScroll`/`onScroll`); on release it settles open if the swipe was flung (> 500 dp/s) or passed
  40%, with Origami's emphasized-decelerate curve (at most 380 ms, faster for a faster fling).
- **Closing**: swipe left on the feed (closes past 60% or on a fling; the pill row keeps its own
  horizontal scrolling), system back (predictive back peeks the panel by up to 48 dp on Android 14+),
  or Home (the launcher's `closeOverlay`).
- **While closed** the window is invisible, untouchable and unfocusable, so the launcher keeps every
  touch and key; fully open, it takes touches and focus.
- **Refresh**: when the feed starts opening and when it is fully open (stories when an hour old, strip
  when stale), then the strip every 2 minutes while it stays open and the launcher is resumed. Nothing
  runs while the launcher is paused or the feed is closed.
- **Fold/unfold**: the window follows the launcher's; the panel is rebuilt for the new size (one lane
  on the cover screen, two inside), keeping the story you were on.
- **Glass** (M3): with glass on, the panel draws the feed's own blurred copy of the wallpaper
  (`WallpaperBackdrop`, Origami's HomeBackdrop), so only the wallpaper is blurred, not the home
  screen sliding behind it. Until the copy is ready, or when there can't be one (no wallpaper
  access; a live wallpaper without the Shizuku capture), the window blurs what is behind it
  (`FLAG_BLUR_BEHIND`, stepped with the open progress). With neither the copy nor compositor blur,
  Material surfaces, as Origami. A launcher can send its own glass settings (host glass,
  [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md)).

## What is shared with Origami
Code is **copied** from fold-launcher `16-dev` (f70b574), keeping licence headers (Apache 2.0) and the
attribution in NOTICE. Launcher-only parts get replaced:

| Origami dependency | Replacement here |
| --- | --- |
| `PreferenceManager` / `PreferenceManager2` | DataStore-backed `FeedPrefs` with the same keys |
| `LawnchairLauncher`, `Insettable`, `BackPressHandler` | overlay window / activity insets and back |
| launcher blur (`GlassDrawable`, `LiveWallpaperCapture`) | window blur-behind (`FLAG_BLUR_BEHIND`) or `RenderEffect`; liquid glass where the device allows |
| `PreferenceActivity` feed settings | the app's own Compose settings |

## Milestones
- [x] **M0 Scaffold**: reader placeholder, overlay AIDL compiles, overlay service present but disabled,
  signed CI build, rolling `feed-nightly` release.
- [x] **M1 Reader**: port the feed data layer and FeedScreen; Google News + RSS sources, strip pills,
  on-device learning, refresh as Origami does it (when the feed opens, stale after an hour, strip every
  2 min while it shows; Origami has no background worker, so none was added). Usable as a normal app.
- [x] **M2 Overlay**: FeedOverlayService implements ILauncherOverlay as LauncherClient drives it (own
  window on the launcher token with its own Lifecycle/ViewModelStore/SavedState owners, scroll protocol,
  open/close with Origami's curves, overlayScrollChanged/overlayStatusChanged, activity state, back and
  swipe to close, fold/unfold), enabled with the `WINDOW_OVERLAY` filter. On-device testing in
  Lawnchair 16 / Origami / Neo Launcher still to do on the Samsung foldable.
- [x] **M3 Parity with Origami** (PR #3): glass fallbacks and wallpaper-only overlay glass, fold fling
  fix, full diagnostics, Origami-style settings rows, host glass, activity starts from the overlay,
  snackbar timeout. See the checklist below. On-device testing on the Samsung foldable still to do.
- [x] **Shared constants from origami-core**: `core/` is the origami-core submodule pinned to
  `v0.1.0` (`dc3b866`), built as `:core-protocol`. HostGlass's `KEY_*`, `STYLE_*` and `VERSION` and
  ImportTrust's `ORIGAMI_PACKAGE` now alias `GlassKeys` / `Packages` (values byte-identical, checked).
  ImportTrust's Origami pins stay local (colon-less hex; core's `SigningPins` are colon-separated).
  Bump the pin in a normal PR: `git -C core fetch --tags && git -C core checkout vX.Y.Z && git add core`,
  together with Origami's and Enhanced Glance's bumps. CI checks out with `submodules: true`.

- [ ] **Feed learning v2** (draft PR "Feed learning v2", awaiting an on-device test): entity-level
  interest model with short-term (3 d) and long-term (60 d) layers and lazy decay, impressions,
  dwell normalised by length, share, exploration (~1 in 8), "Your interests" (follow / mute / reset,
  Fresh start, Reset all), "Why this story?"; v1 weights and the Origami handover migrate into the
  long-term layer. EF-only by design (PARITY.md). Design and research: [LEARNING.md](LEARNING.md).
  Next: feed the article's word count into dwell when the reader can get it; tune amounts after use.

## Parity with Origami
Compared against Origami `16-dev` at a8d8a44 (the feed was copied at f70b574).

| Origami feature | Status | Notes |
| --- | --- | --- |
| Feed data layer, FeedScreen, strip (M1/M2) | Ported | unchanged from #1/#2 |
| On-device learning | Diverged (v2) | EF-only feed learning v2, see [LEARNING.md](LEARNING.md); Origami keeps v1 |
| Changes in the feed since f70b574 | Ported / adapted | Only three: the settings page title "Enhanced Feed" (ported); the diagnostics' "feed provider" wording (adapted into the new diagnostics); the provider name "Enhanced Feed (built in)" (launcher-only, n/a) |
| `FeedFlingBehavior` (fold fling-speed fix) | Ported | Panel measures the release velocity with its own VelocityTracker in view coordinates (`takeReleaseVelocity`, 200 ms freshness), the grid's fling uses it when > 1.25x Compose's and in the same direction; logged as `fling:`. In the activity Compose's velocity is used unchanged (Origami's panel-only path). |
| `logPanelState` (panel/display/fling config line) | Ported | on build, open, lane change |
| `FeedDiagnostics` | Ported (all fields) + extended | Launcher-side fields map onto the protocol (client, client options, feed enabled, status reported); adds device/display/lanes, glass mode and backdrop source, compositor/live/access, Shizuku state, per-screen live wallpaper, host glass, blocked activity starts, last fling. Plus "Share debug logs" (Origami's FoldDebugReport, as text: diagnostics + own logcat). |
| Glass: compositor blur | Adapted | activity: window background blur; overlay: blur-behind only as the fallback (it also blurs the launcher) |
| Glass: blurred wallpaper copy (`HomeBackdrop`) | Adapted (`WallpaperBackdrop`) | Same blur (blur-engine CPU backend, 1/(r/3) downscale), cover-fit, colours listener, live capture paths. One per feed window instead of one per launcher; no depth blur; wallpaper offset fixed at the first page (0, RTL 1; activity 0.5) because another app's launcher doesn't report its offsets; no stretch-while-resizing (re-rendered on fold/unfold). |
| `LiveWallpaperCapture` + `WallpaperCaptureService` (Shizuku) + `LiveWallpaperStream` | Ported | Portable: Shizuku runs the user service for any app with its permission; `screenshotWallpaper` / `mirrorWallpaperSurface` need the shell uid, not launcher privileges. Own opt-in switch and fps choice in Feed settings. |
| `FoldScreenWallpapers` (live wallpaper per screen) | Ported | noted on every open and fold/unfold; settings warn about the other screen |
| `GlassPowerSave`, `isLiveWallpaper`, `hasCompositorBlur`, `deviceHasWindowBlur`, `useGlassFallback` | Ported | `CROSS_WINDOW_BLUR_SUPPORTED` read by reflection (hidden in the SDK) |
| Wallpaper access (`FileAccessManager`) | Adapted | "All files access" (`MANAGE_EXTERNAL_STORAGE`) only; Origami also checks media permissions on 13+, which WallpaperManager doesn't need |
| `GlassDrawable` liquid rims / refraction on the panel | Not needed | Origami's feed panel used GlassDrawable with liquid glass, texture and tint off; the feed draws its own cards' liquid rims (already ported) |
| Glass texture, max opacity, per-surface switches | Not applicable | launcher surfaces; not used by Origami's feed |
| Settings components (PreferenceScaffold/TopBar, groups, PreferenceTemplate on SegmentedListItem, Switch/Slider/Warning preferences, ExpandAndShrink) | Ported | same spacing, shapes, colours, type; haptics (MSDL), per-screen selector and search left out (launcher-only) |
| Glass & blur wallpaper group (access, live capture, fps, warnings) | Ported | in Feed settings → Wallpaper, shown only when something is missing |
| Strip-bounds tracking | Ported (was in #2) | pill row bounds from Compose; horizontal swipes there stay with the pills |
| Host glass (launcher sends its glass) | New | see LAUNCHER_INTEGRATION.md |
| Activity starts from the overlay | Adapted | Origami starts them from the launcher activity. Android 14+ BAL blocks a separate app; needs the host's `BIND_ALLOW_ACTIVITY_STARTS`, with a "Display over other apps" fallback (LAUNCHER_INTEGRATION.md). Feed stays open underneath, as in Origami. |
| Undo snackbar timeout | Fixed in both | `showSnackbar` with an action defaults to `Indefinite` in Material 3, in Origami's code too; now `Long` (10 s) for Undo and `Short` (4 s) for "more like this", and dismissed when the feed closes |
| Not possible | — | Reading another launcher's wallpaper offset/zoom (no API); the launcher's depth blur; `FeedBridge` whitelist (host-side) |

## Install / sideload
1. On the phone, open **Releases → feed-nightly** and download the APK (or use Obtainium with a GitHub
   token, since the repo is private).
2. Install it. Open "Enhanced Feed" to read on its own.
3. In a supporting launcher, pick Enhanced Feed as the feed provider (see the table above; in
   Lawnchair-style launchers: Settings → Home screen → Feed provider, with Home screen → Feed on).

### Signature hash (for launcher whitelists)
Lawnchair's and Origami's `FeedBridge` compare `android.content.pm.Signature.hashCode()` of the
provider's signing certificate, which is `java.util.Arrays.hashCode(byte[])` of the certificate's DER
encoding (start at 1, then `h = 31 * h + b` for each **signed** byte, in 32-bit arithmetic).

For the committed CI key (`signing/ci.p12`, alias `feed`, password `enhancedfeed`;
SHA-256 `53:43:1B:B1:CE:AC:F6:F2:89:47:B0:36:D0:DE:CF:AD:95:F7:4D:CD:8F:8D:8E:DD:9E:90:83:E9:EA:3B:99:25`):
**`0xa5fc8e14`** (signed int -1510175212). Computed with:

```sh
openssl pkcs12 -in signing/ci.p12 -passin pass:enhancedfeed -nokeys -clcerts | openssl x509 -outform DER -out ci.der
python3 -c "import sys;h=1
for b in open('ci.der','rb').read(): h=(31*h+(b-256 if b>127 else b))&0xffffffff
print(hex(h))"
```

Cross-checked against a CI-built APK (PR #2, run 52519698769): the certificate in its v2 signing block
is byte-identical to this one and hashes to the same value.

The Kotlin whitelist stores it as a Long literal (`0xa5fc8e14`) and compares `toInt()`, like the
existing Google entry `0xe3ca78d8`.

**Key rotation (2026-12-29).** Builds now carry an APK Signature Scheme v3 rotation from `ci.p12` to
the private `feed-release` key (SHA-256
`51:D5:68:8B:77:5C:21:3A:6A:B4:F8:75:9C:80:15:FF:06:1B:33:5D:0A:40:2D:0E:F3:9A:F7:4C:33:70:A1:8C`,
`Signature.hashCode()` **`0x25353b74`**); see [signing/README.md](../signing/README.md). `FeedBridge`
checks `signingCertificateHistory` on Android 9+, which still contains the old certificate, so
`0xa5fc8e14` keeps matching, but the old key is public. Launchers should trust the new certificate,
preferably with `PackageManager.hasSigningCertificate(pkg, sha256, CERT_INPUT_SHA256)`.

Builds are signed by CI (`signing/`: v2 with the retired CI key, v3 with `feed-release`), so updates
install over each other.
