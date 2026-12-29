# Enhanced Feed

The Origami launcher's left-page feed as its own app: read it on its own, or show it as the -1 page
in launchers that accept third-party feeds (Lawnchair-style launchers, Neo Launcher, bridges such as
AIDL Bridge).

**Samsung One UI can't host it**: One UI's left page only takes Samsung Free or Google Discover. On a
Samsung phone, open Enhanced Feed as an app instead.

## Using it as your -1 page
1. Install the APK (Releases → feed-nightly, or a PR build's artifact).
2. In the launcher, turn the feed on and pick **Enhanced Feed** as the feed provider:
   - **Neo Launcher**: Settings → feed provider → Enhanced Feed.
   - **Lawnchair**: it only lists whitelisted providers. Type `/lawnchairdebug` in the app drawer search
     to show the debug menu, open Settings → Debug menu and switch on `pref_ignoreFeedWhitelist`
     ("Ignore feed whitelist" in newer builds), then Settings → Home screen → Feed provider → Enhanced Feed.
   - **Origami**: the same toggle until Origami whitelists Enhanced Feed's signature (`0xa5fc8e14`, see
     [docs/PLAN.md](docs/PLAN.md#signature-hash-for-launcher-whitelists)); then just pick it.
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
blurs its own copy of the wallpaper, as Origami does: allow wallpaper access in Feed settings for a
static wallpaper, or turn on live wallpaper capture (needs [Shizuku](https://shizuku.rikka.app/))
for a live one. In a launcher the copy is preferred anyway, since it blurs only the wallpaper and
not the home screen sliding behind the feed.

Status: reader (M1), launcher overlay (M2) and Origami parity (M3) done. See [docs/PLAN.md](docs/PLAN.md)
for the launcher compatibility table.

Licensed under the Apache License 2.0. Contains code derived from Origami and AOSP Launcher3; see
[NOTICE](NOTICE).
