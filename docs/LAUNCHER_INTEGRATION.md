# Launcher integration

How a launcher (the *host*) shows Enhanced Feed as its -1 page, and the two things a host can do
beyond the standard protocol so the feed works and looks right: let the feed open activities, and
send its own glass settings.

## 1. The overlay protocol

Enhanced Feed implements the Launcher3 / Google Now overlay protocol (`ILauncherOverlay`,
`service.api.version` 7). The host binds the service with action
`com.android.launcher3.WINDOW_OVERLAY` and data `app://<host package>:<uid>?v=7&cv=<client version>`,
then calls `windowAttached2(Bundle, callback)` (or the legacy `windowAttached(lp, callback, flags)`).
The bundle carries `layout_params`, `configuration` and `client_options`, plus anything the host's
`LauncherClient.redraw(Bundle)` added. See [PLAN.md](PLAN.md#how-the-launcher-feed-protocol-works).

## 2. Let the feed open activities: `BIND_ALLOW_ACTIVITY_STARTS` (Android 14+)

Tapping a story (Custom Tab), Share, or the feed's Settings starts an activity from Enhanced Feed's
process. Since Android 14 a process bound by a visible app may start activities **only if the
binding app opted in** with `Context.BIND_ALLOW_ACTIVITY_STARTS` (API 34, `0x200`;
[reference](https://developer.android.com/reference/android/content/Context#BIND_ALLOW_ACTIVITY_STARTS),
[behaviour change](https://developer.android.com/about/versions/14/behavior-changes-14)). The feed's
window sits on the launcher's activity token, so it counts neither as a visible activity nor as a
non-app window of ours, and without the flag every start is dropped:

```
E ActivityTaskManager: Background activity launch blocked! ... callingPackage: dev.dawnofwar911.enhancedfeed
  ... callingUidHasVisibleActivity: false; callingUidHasNonAppVisibleWindow: false; callingUidProcState: BOUND_TOP
  ... resultIfPiCreatorAllowsBal: BAL_BLOCK ... resultIfPiSenderAllowsBal: BAL_BLOCK ... BAL_BLOCK
```

**Host change (Origami / Lawnchair-style `LauncherClient`)**: add the flag to both bindings of the
overlay service, on API 34+:

| File (Origami 16-dev) | Today | Change to |
| --- | --- | --- |
| `lawnchair/src/com/google/android/libraries/launcherclient/LauncherClientService.java:25` (the binding whose binder is the overlay) | `Context.BIND_AUTO_CREATE \| Context.BIND_WAIVE_PRIORITY` | `... \| Context.BIND_ALLOW_ACTIVITY_STARTS` (when `Build.VERSION.SDK_INT >= 34`) |
| `lawnchair/src/com/google/android/libraries/launcherclient/LauncherClient.java:125` (`BaseClientService`, the activity-scoped binding) | `Context.BIND_AUTO_CREATE \| Context.BIND_IMPORTANT` | `... \| Context.BIND_ALLOW_ACTIVITY_STARTS` (API 34+) |

`LauncherClientBridge` passes the same flags on when the AIDL Bridge is used. With the flag, the
feed may start activities while the launcher is visible (the system's "bound by a visible app"
exemption) and nothing else is needed.

**Without the host change**, Enhanced Feed offers a fallback in Settings → Launcher → Permissions: allow
*Display over other apps*. The feed then shows a 1 x 1 px transparent, untouchable overlay window
for two seconds around each start, which makes the system see a visible window of ours. Every start
is also sent as our own PendingIntent with the Android 14/15+ sender and creator opt-ins. When a start
is still dropped (the launcher wasn't paused 1.2 s later) the feed shows a toast saying what to do,
and Feed diagnostics counts it ("overlay activity starts blocked").

## 3. Send your glass settings (host glass)

A host with its own glass / blur settings can send them in the `windowAttached2` bundle so the feed
matches the home screen. Put the keys at the top level of the bundle (for Origami: in the bundle
given to `LauncherClient.redraw(Bundle)`, which `windowAttached2` merges in):

| Key | Type | Meaning |
| --- | --- | --- |
| `dev.dawnofwar911.glass.version` | Int | Format version: `1`, or `2` with the texture keys. Informational; every key stays optional |
| `dev.dawnofwar911.glass.enabled` | Boolean | Glass on or off |
| `dev.dawnofwar911.glass.style` | String | `"standard"` or `"liquid"` |
| `dev.dawnofwar911.glass.radius` | Int | Blur radius in dp. The feed's blurred wallpaper copy uses exactly this radius; the compositor blur-behind, used only until the copy is ready or when there is no copy, uses at least 64 dp |
| `dev.dawnofwar911.glass.opacity` | Float | 0..1, the panel tint / scrim opacity over the blur |
| `dev.dawnofwar911.glass.tint` | Int (ARGB) | Optional. The scrim colour (its RGB; the alpha comes from `opacity` or our setting). `0` or absent: our default tint. Light or dark text follows the tint's lightness. |
| `dev.dawnofwar911.glass.wallpaper_capture` | Boolean | Optional. `true`: the host can't blur through the compositor either, so the feed uses its own blurred wallpaper copy only (never the compositor's blur-behind), and capture of a live wallpaper is on for the session (it still needs Shizuku to have granted Enhanced Feed). `false`: capture off for the session. |
| `dev.dawnofwar911.glass.dark` | Boolean | Optional (Origami 170+). The host's effective light/dark theme (its theme setting, or the system night mode when it follows the system). The feed's Material theme (menus, popups, snackbars), its palette and the status/navigation bar icons follow it; absent, they follow the system night mode. With glass and a `tint`, the tint's lightness still decides text colour, and the theme follows that too so they never disagree. |
| `dev.dawnofwar911.glass.texture` | String | Optional (v2, origami-core `GlassKeys.KEY_TEXTURE`). The grain the host draws over its glass: `"none"`, `"film"` (black and white film grain) or `"paper"` (Origami's paper grain). The feed draws the identical 128 px tile (same algorithm and seed as Origami's `GlassNoise` / `OrigamiPaperGrain`) over its glass page and on every card and pill, only while something blurs. Absent, `"none"` or unknown: no grain. Send it even when off. |
| `dev.dawnofwar911.glass.texture_intensity` | Float | Optional (v2, `GlassKeys.KEY_TEXTURE_INTENSITY`). The grain's alpha, 0..1 (Origami's Texture intensity / 100). `0` or absent: no grain. |

Rules:
- Each key the host sends overrides Enhanced Feed's own setting **for that overlay session**;
  absent keys fall back to ours. A value of the wrong type is ignored (that key falls back too).
- The legacy `windowAttached(lp, cb, flags)` has no bundle: our own settings apply.
- Send `windowAttached2` again on the same window with an updated bundle whenever the settings
  change; the feed applies them live, without rebuilding its panel (list position and state stay).
- While a host bundle is active, Settings → Look shows "Glass follows your launcher", and Feed
  diagnostics lists the keys received ("launcher glass: ...", with when they were applied: first
  attach, re-attach on the same window, a new window, or before opening) and the raw bundle as it
  arrived ("launcher bundle (windowAttached2): ..." with each glass key's type and value). The same
  line is logged on every attach: `adb logcat -s EnhancedFeed` → `overlay: launcher bundle from ...`.
- `style` `"liquid"` draws Origami's liquid layers (GlassDrawable) on every card and pill: frosted
  fill, top gloss, inner glow, rim and corner speculars, same colours and sizes.
- The feed's typography and shapes are Google Sans Flex and Material 3 Expressive, so with the
  host's keys it sits naturally on a Material 3 Expressive home screen.

Example (Kotlin, in the host):

```kotlin
launcherClient.redraw(Bundle().apply {
    putInt("dev.dawnofwar911.glass.version", 1)
    putBoolean("dev.dawnofwar911.glass.enabled", prefs.glassBlurEnabled.get())
    putString("dev.dawnofwar911.glass.style", if (prefs.glassBlurStyle.get() == "liquid_glass") "liquid" else "standard")
    putInt("dev.dawnofwar911.glass.radius", prefs.glassBlurRadius.get())
    putFloat("dev.dawnofwar911.glass.opacity", feedBackgroundOpacityPercent / 100f) // the scrim over the blur
    putBoolean("dev.dawnofwar911.glass.wallpaper_capture", !hasCompositorBlur())
    putBoolean("dev.dawnofwar911.glass.dark", Utilities.isDarkTheme(context))
    // v2: the grain over the glass ("none", "film" or "paper") and its strength
    putString("dev.dawnofwar911.glass.texture", if (prefs.glassTextureEnabled.get()) prefs.glassTextureStyle.get() else "none")
    putFloat("dev.dawnofwar911.glass.texture_intensity", prefs.glassTextureIntensity.get() / 100f)
})
```

## 4. Keep the overlay on the launcher window that is on screen

The overlay draws one window per `windowAttached2`, on the token it is given, and the -1 page only
opens when the launcher activity that owns that token sends `startScroll`/`onScroll`. Two things in
a Lawnchair-style `LauncherClient` can leave the feed attached somewhere it can never open:

1. **Two launcher activities at once.** `LauncherClientService` is a process singleton whose
   `mClient` is the *last constructed* `LauncherClient`, and only that client is handed the overlay
   binder. When the launcher has two activities alive (both recreated after a settings change, a
   second home task), the hidden one can end up attached while the visible one has no binder and
   its swipes go nowhere. Enhanced Feed logs and shows this ("launcher window visible: false",
   `overlay: launcher window hidden`), but only the host can fix it: the started/resumed client must
   claim the shared binder and attach (see the Origami change below).
2. **Binding died.** After the feed app is force-stopped, updated or killed hard, Android calls
   `ServiceConnection.onBindingDied` and that binding never reconnects by itself; the host must
   unbind and bind again.

Enhanced Feed's side: every attach to a new window starts clean, a re-attach on the same window
drops any unfinished drag and rebuilds a dropped panel, `windowDetached` followed by an attach works,
and a binder handed out again after an unbind (Android caches it per bind intent) is reset rather
than left dead.

**Origami change** (`lawnchair/src/com/google/android/libraries/launcherclient/`, merged to
Origami `main` in PR #31): `LauncherClient.onStart()`/`onResume()` call a new
`claimOverlay()` (make this client `LauncherClientService.mClient` and attach through the shared
binder if it isn't attached), and `BaseClientService` + `LauncherClientBridge` handle
`onBindingDied` by reporting the disconnect, unbinding and binding again.

## 5. Whitelists

Hosts that whitelist providers by signature need an entry for `dev.dawnofwar911.enhancedfeed`.
**Stock Lawnchair does**: `app.lawnchair.FeedBridge.getAvailableProviders()` keeps only providers for
which `CustomBridgeInfo.isSigned()` is true, i.e. the package is in `initializeWhitelist()` with a
matching `Signature.hashCode()`, or the debug flag `pref_ignoreFeedWhitelist` is on (Lawnchair
`16-dev` and `v16.0.0-beta1.0`/`v15.0.0-beta3.0`, `lawnchair/src/app/lawnchair/FeedBridge.kt`). Enhanced
Feed isn't on that list, so Lawnchair's Feed provider picker shows only Google until the user turns
the flag on (`/lawnchairdebug` in the drawer search, then Settings › Debug menu). Lawnchair would
need `whitelist["dev.dawnofwar911.enhancedfeed"] = 0xbdd3a223` (current signer; its
`signingCertificateHistory` check also accepts the retired `0xa5fc8e14`/`0x25353b74` through the
rotation lineage). Neo Launcher lists every `WINDOW_OVERLAY` provider with no whitelist; see also
[PLAN.md](PLAN.md#signature-hash-for-launcher-whitelists). Origami trusts Enhanced Feed by its
release-certificate pin instead (`SigningPins.ENHANCED_FEED_CERT_SHA256` in origami-core).

Builds are signed (APK Signature Scheme v3 only) by the private `feed-release-2` key, certificate
SHA-256
`E0:F1:B0:4F:5B:C5:EA:D9:39:4D:67:96:3C:63:42:D5:AB:1D:B2:8D:00:21:74:A6:A2:92:E1:BA:77:51:34:C7`
(`Signature.hashCode()` `0xbdd3a223`), with a rotation lineage from the retired keys `ci.p12`
(`0xa5fc8e14`) and `feed-release` (`51:D5:68:8B…A1:8C`, `0x25353b74`). The retired hashes still match
through the signing-certificate history, but both retired keys were public; hosts should trust the
current certificate, preferably with `PackageManager.hasSigningCertificate(pkg, sha256Bytes,
CERT_INPUT_SHA256)`, which follows the lineage. See [signing/README.md](../signing/README.md).

## 6. Removed: one-time Origami handover done

Origami's built-in feed handed its sources, learning, hidden and liked stories and settings to
Enhanced Feed once, through an exported `import_settings` content provider
(`content://dev.dawnofwar911.enhancedfeed.import`). The handover ran on the test phone in December
2026, Origami removed its built-in feed and its exporter (Origami #38, #39), and the provider, its
signature check (Origami's `origami-release` and the retired `fold-ci` pins) and the importer are
gone from Enhanced Feed too. The local v1 → v2 migration of Enhanced Feed's own learning stays
([LEARNING.md](LEARNING.md) §3). What is still shared with launchers: [CONTRACT.md](CONTRACT.md).

## 7. Open Enhanced Feed's settings

A host (or any app) opens Enhanced Feed's settings home with the standard
`Intent.ACTION_APPLICATION_PREFERENCES`, scoped to the package:

```kotlin
context.startActivity(
    Intent(Intent.ACTION_APPLICATION_PREFERENCES)
        .setPackage("dev.dawnofwar911.enhancedfeed")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)
```

It resolves to the exported `activity-alias` `.SettingsEntry` (category `DEFAULT`), which targets
`FeedSettingsActivity`, the normal opaque settings (not the translucent variant the -1 page's own
Customise opens). It takes no extras. Origami's Enhanced apps screen uses it (Origami #42
`cfcb107`); the system's App info page shows a settings gear for the app because of it. A build
older than this entry point doesn't resolve the intent, so a host should catch
`ActivityNotFoundException` and fall back to launching the app.
