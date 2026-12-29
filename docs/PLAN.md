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
- **Yes**: Lawnchair-based launchers (feed provider setting), Neo Launcher, other Launcher3 forks with
  a feed-provider option, and launchers reached through bridges such as AIDL Bridge.
- **No**: Samsung One UI Home (its -1 page is fixed to Samsung Free / Google Discover), Nova, and
  Kvaesitso (not overlay-based). On those, use the app on its own.
- Some launchers only accept a Google-signed overlay in release builds; those can't be supported.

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
- [ ] **M2 Overlay**: implement FeedOverlayService (window on the launcher token, scroll protocol,
  status callbacks), enable it, test in Lawnchair 16 and Neo Launcher.
- [ ] **M3 Glass + polish**: liquid glass, settings, per-launcher quirks, README compatibility table.

## Install / sideload
1. On the phone, open **Releases → feed-nightly** and download the APK (or use Obtainium with a GitHub
   token, since the repo is private).
2. Install it. Open "Enhanced Feed" to read on its own.
3. From M2: in a supporting launcher, pick Enhanced Feed as the feed provider (in Lawnchair-style
   launchers: Settings → Home screen → Feed provider).

Builds are signed with the committed CI key (`signing/`), so updates install over each other.
