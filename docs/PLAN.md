# Enhanced Feed: plan

Enhanced Feed is Origami's -1 feed as its own app: a reader you can open on its own, and a feed
provider that launchers which accept third-party feeds can show on their left-most page.
Package `dev.dawnofwar911.enhancedfeed`, minSdk 31, target 37.

## Architecture

```
app/
  aidl/com/google/android/libraries/launcherclient/   ILauncherOverlay(+Callback), from Origami
  feed/        data + ranking       (ported from Origami feed/)
    FeedModels, FeedParser, FeedRepository, FeedStore, FeedRanker, FeedLearning,
    StoryClusterer, FeedImages, FeedViewMemory
  ui/          Compose UI           (FeedScreen, FeedStrip pills, liquid glass)
  overlay/     FeedOverlayService   the -1 screen provider launchers bind to
  FeedActivity launcher-less reader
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
- **Glass**: with the glass background on, the window blurs what is behind it (`FLAG_BLUR_BEHIND`),
  stepped with the open progress; off, the feed draws its own Material surface.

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
- [ ] **M3 Glass + polish**: liquid glass in the overlay (wallpaper-only blur instead of blur-behind),
  settings, per-launcher quirks found in testing.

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
existing Google entry `0xe3ca78d8`. If builds move to a private key in repository secrets, the hash
changes and has to be computed again from that certificate.

Builds are signed with the committed CI key (`signing/`), so updates install over each other.
