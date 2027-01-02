# Enhanced Feed

A news feed for your left-most home page, as its own app: read it on its own, or show it as the -1 page
in Origami and Neo Launcher, in Lawnchair once its feed whitelist is turned off (see below), or
through bridges such as AIDL Bridge.

**Samsung One UI can't host it**: One UI's left page only takes Samsung Free or Google Discover. On a
Samsung phone, open Enhanced Feed as an app instead.

## Using it as your -1 page
1. Install the APK: `EnhancedFeed-1.0.0.apk` from the
   [v1.0.0 release](https://github.com/dawnofwar911/enhanced-feed/releases/tag/v1.0.0) (or the
   [latest release](https://github.com/dawnofwar911/enhanced-feed/releases/latest)). Download it on the
   phone, allow your browser or file manager to "Install unknown apps" when Android asks, and install
   (Android 12 or later). It installs over any earlier Enhanced Feed build, nightlies included.
2. In the launcher, turn the feed on and pick **Enhanced Feed** as the feed provider:
   - **Neo Launcher**: Settings → feed provider → Enhanced Feed.
   - **Lawnchair**: its Feed provider picker only lists whitelisted providers, and Enhanced Feed isn't on
     the whitelist, so out of the box it shows just Google. Type `/lawnchairdebug` in the app drawer search
     to show the debug menu, open Settings → Debug menu and switch on `pref_ignoreFeedWhitelist`
     ("Ignore feed whitelist" in newer builds), then Settings → Home screen → Feed provider → Enhanced Feed.
   - **Origami**: Settings → Home screen → Feed provider → Enhanced Feed (Origami trusts Enhanced
     Feed's release certificate; it has no built-in feed of its own any more).
3. Swipe right from the first home page. Swipe left, Back or Home closes it.

### For launcher developers
[docs/LAUNCHER_INTEGRATION.md](docs/LAUNCHER_INTEGRATION.md) has what a host should add:
- bind the overlay with `Context.BIND_ALLOW_ACTIVITY_STARTS` (Android 14+), or tapping a story,
  Share or Settings on the -1 page is blocked by Android;
- optionally send its glass settings in the `windowAttached2` bundle, so the feed matches the home
  screen: `dev.dawnofwar911.glass.version` (Int, 1), `.enabled` (Boolean), `.style` (`"standard"` /
  `"liquid"`), `.radius` (Int dp), `.opacity` (Float 0..1), `.tint` (Int ARGB, optional) and
  `.wallpaper_capture` (Boolean, optional) and `.dark` (Boolean, optional: the launcher's
  light/dark theme, else the system's). Sent keys override the feed's own settings for that
  session; re-send to apply changes live.

### Glass on phones without compositor blur
Where the system can't blur behind windows (some ROMs, or the developer option off), the feed
blurs its own copy of the wallpaper: allow wallpaper access in Settings → Look for a
static wallpaper, or turn on live wallpaper capture (needs [Shizuku](https://shizuku.rikka.app/))
for a live one. In a launcher the copy is preferred anyway, since it blurs only the wallpaper and
not the home screen sliding behind the feed. With neither (for example a live wallpaper on a
foldable's inner screen without the capture), the feed keeps its glass with a plain, unblurred
tint at your Background opacity, so it looks the same folded and unfolded.

**Updates**: Settings › About › Updates. **Update channel** picks where updates come from:
**Stable** (the default; the latest `v*` release, like v1.0.0) or **Nightly** (the rolling
[`feed-nightly`](https://github.com/dawnofwar911/enhanced-feed/releases/tag/feed-nightly) pre-release,
a build of every change merged to main). Builds are compared by build number and a downgrade is never
offered: on a nightly newer than the latest stable release, Stable says you're ahead of it and offers
nothing until a later stable release is out. **Download and install** fetches the APK from GitHub (no
account or token needed), checks its SHA-256 and that it is signed with this app's key, then Android
asks you to confirm the update. The first time, allow Enhanced Feed to "Install unknown apps" when
Android asks. A daily check (on by default, switch in the same place) posts a notification when a new
build is out on your channel.

## Settings
Customise in the feed (or ⋮ → Customise feed) opens settings at **Your feed**. The home page has
Your feed (topics and publications), Interests & learning, Top strip (pills and their order), Look
(glass, background opacity, wallpaper, theme), Launcher (whether a launcher shows the feed as its -1 page,
and how to set it up) and About & troubleshooting (debug report), plus search. The design follows
Origami's settings, with two panes on an unfolded Fold. Every setting and why it is where it is:
[docs/SETTINGS.md](docs/SETTINGS.md).

**Before any UI work, read the shared design language**,
[origami-core DESIGN.md](https://github.com/dawnofwar911/origami-core/blob/main/DESIGN.md) (pointer:
[docs/DESIGN.md](docs/DESIGN.md)): Origami, Enhanced Glance and Enhanced Feed share one look.

### Languages
The app is in English, German, French, Spanish, Italian, Brazilian Portuguese, Dutch and Polish
(nightly builds for now). It follows the phone's language; on Android 13 and newer, Look › Language
opens Android's per-app language screen. The translations are AI-written, so some wording may be
off: corrections are welcome as an issue or a pull request against
`app/src/main/res/values-<language>/`.

Status: **1.0.0**, the first stable release (30 Dec 2026): reader (M1), launcher overlay (M2), glass
and diagnostics (M3) and feed learning v2. What changed: [CHANGELOG.md](CHANGELOG.md). Enhanced Feed is the single source of truth for feed behaviour; what
it shares with launchers is in [docs/CONTRACT.md](docs/CONTRACT.md). See [docs/PLAN.md](docs/PLAN.md)
for the launcher compatibility table.

Tests (shared rules with Origami and Enhanced Glance, **Tests: edit before you add**; read before
adding a test): origami-core
[TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md). This repo's audit
against them: [docs/TESTS_AUDIT.md](docs/TESTS_AUDIT.md).

Licensed under the Apache License 2.0. Contains code derived from Origami and AOSP Launcher3; see
[NOTICE](NOTICE).

## Releasing

1. Merge what goes in to main and test its nightly (`feed-nightly`); update CHANGELOG.md.
2. Tag the tested commit on main, `vX.Y.Z` (never move a published tag), and push the tag.
3. `.github/workflows/release.yml` builds and signs that commit (the same keys as main's builds),
   with versionName exactly `X.Y.Z` (no commit hash) and versionCode one above every build so far,
   checks the v3 release signer, versionCode and versionName, and attaches
   `EnhancedFeed-X.Y.Z.apk` to the tag's release (a draft is created when there is none; write its notes
   and publish it). It also adds the hidden `<!-- build: N sha: abc1234 -->` line the in-app
   updater's Stable channel compares by; keep it when editing the notes.
4. To redo the APK of a tag pushed earlier: Actions › "Enhanced Feed release APK" › Run workflow
   with the tag; it replaces the release's APK and updates the build line. (v1.0.0 predates this and
   can't be rebuilt with a plain versionName; see docs/PLAN.md.)

## Signing

Release builds are signed with APK Signature Scheme v3 only, by the private `feed-release-2` key,
certificate SHA-256 **`E0:F1:B0:4F:5B:C5:EA:D9:39:4D:67:96:3C:63:42:D5:AB:1D:B2:8D:00:21:74:A6:A2:92:E1:BA:77:51:34:C7`**,
carrying a rotation lineage from the retired keys (`ci`, then `feed-release`), so builds already
installed update in place. Apps that need to trust Enhanced Feed should check that digest with
`PackageManager.hasSigningCertificate(..., CERT_INPUT_SHA256)`, which follows the lineage. No key
is in git: CI decodes it from Actions secrets. Details: [signing/README.md](signing/README.md).
