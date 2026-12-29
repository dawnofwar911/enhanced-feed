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

**Without the host change**, Enhanced Feed offers a fallback in Feed settings → Launcher: allow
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
| `dev.dawnofwar911.glass.version` | Int | Format version, currently `1` |
| `dev.dawnofwar911.glass.enabled` | Boolean | Glass on or off |
| `dev.dawnofwar911.glass.style` | String | `"standard"` or `"liquid"` |
| `dev.dawnofwar911.glass.radius` | Int | Blur radius in dp. The feed's blurred wallpaper copy uses exactly this radius (as Origami's feed draws its HomeBackdrop); the compositor blur-behind, used only until the copy is ready or when there is no copy, uses at least 64 dp (as Origami's GlassDrawable does) |
| `dev.dawnofwar911.glass.opacity` | Float | 0..1, the panel tint / scrim opacity over the blur |
| `dev.dawnofwar911.glass.tint` | Int (ARGB) | Optional. The scrim colour (its RGB; the alpha comes from `opacity` or our setting). `0` or absent: our default tint. Light or dark text follows the tint's lightness. |
| `dev.dawnofwar911.glass.wallpaper_capture` | Boolean | Optional. `true`: the host can't blur through the compositor either, so the feed uses its own blurred wallpaper copy only (never the compositor's blur-behind), and capture of a live wallpaper is on for the session (it still needs Shizuku to have granted Enhanced Feed). `false`: capture off for the session. |
| `dev.dawnofwar911.glass.dark` | Boolean | Optional (Origami 170+). The host's effective light/dark theme (its theme setting, or the system night mode when it follows the system). The feed's Material theme (menus, popups, snackbars), its palette and the status/navigation bar icons follow it; absent, they follow the system night mode. With glass and a `tint`, the tint's lightness still decides text colour, and the theme follows that too so they never disagree. |

Rules:
- Each key the host sends overrides Enhanced Feed's own setting **for that overlay session**;
  absent keys fall back to ours. A value of the wrong type is ignored (that key falls back too).
- The legacy `windowAttached(lp, cb, flags)` has no bundle: our own settings apply.
- Send `windowAttached2` again on the same window with an updated bundle whenever the settings
  change; the feed applies them live, without rebuilding its panel (list position and state stay).
- While a host bundle is active, Feed settings shows "Glass follows your launcher", and Feed
  diagnostics lists the keys received ("launcher glass: ...", with when they were applied: first
  attach, re-attach on the same window, a new window, or before opening) and the raw bundle as it
  arrived ("launcher bundle (windowAttached2): ..." with each glass key's type and value). The same
  line is logged on every attach: `adb logcat -s EnhancedFeed` → `overlay: launcher bundle from ...`.
- The feed's typography and shapes are Origami's (Google Sans Flex, Material 3 Expressive), so with
  the same keys it looks like Origami's built-in feed.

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

Hosts that whitelist providers by signature (Lawnchair's and Origami's `FeedBridge`) need
`dev.dawnofwar911.enhancedfeed` → `0xa5fc8e14`; see
[PLAN.md](PLAN.md#signature-hash-for-launcher-whitelists).

Since 2026-12-29 builds are rotated (APK Signature Scheme v3) to the private `feed-release` key,
certificate SHA-256
`51:D5:68:8B:77:5C:21:3A:6A:B4:F8:75:9C:80:15:FF:06:1B:33:5D:0A:40:2D:0E:F3:9A:F7:4C:33:70:A1:8C`
(`Signature.hashCode()` `0x25353b74`). `0xa5fc8e14` (the retired, public CI key) still matches
through the signing-certificate history, but hosts should trust the new certificate, preferably
with `PackageManager.hasSigningCertificate(pkg, sha256Bytes, CERT_INPUT_SHA256)`, which follows the
lineage. See [signing/README.md](../signing/README.md).

## 6. Settings import from Origami (`import_settings`)

Origami is removing its built-in feed. So that the move keeps everything (the sources, the
on-device learning, the hidden and liked stories, the strip switches, the glass settings and the
followed teams), Origami hands its state to Enhanced Feed in one call. Enhanced Feed has no binder
besides the overlay, so this is an exported `ContentProvider` with a single `call()` method, which
also returns the report synchronously.

```kotlin
val extras = Bundle().apply {
    putInt("dev.dawnofwar911.feed.import.version", 1)
    // Origami's FeedStore SharedPreferences "fold_feed", key for key (Set<String> as ArrayList)
    putBundle("dev.dawnofwar911.feed.import.fold_feed", Bundle().apply {
        putString("sources", foldFeed.getString("sources", null))        // JSON array
        putStringArrayList("known_defaults", ArrayList(foldFeed.getStringSet("known_defaults", emptySet())!!))
        putString("weights", foldFeed.getString("weights", null))        // JSON object, the learning
        putString("hidden", foldFeed.getString("hidden", null))          // JSON array of story ids
        putString("liked", foldFeed.getString("liked", null))            // JSON array of story ids
        putBoolean("strip_football", foldFeed.getBoolean("strip_football", true))
        putBoolean("strip_f1", foldFeed.getBoolean("strip_f1", true))
        putBoolean("strip_weather", foldFeed.getBoolean("strip_weather", true))
        putInt("background_opacity", foldFeed.getInt("background_opacity", -1))
    })
    // Origami's PreferenceManager / PreferenceManager2 keys the feed reads
    putBundle("dev.dawnofwar911.feed.import.feed_prefs", Bundle().apply {
        putBoolean("pref_glassBlurEnabled", glassEnabled)
        putString("pref_glassBlurStyle", glassStyle)
        putInt("pref_glassBlurRadius", glassRadius)
        putBoolean("pref_glassLiveWallpaperCapture", liveCapture)
        putInt("pref_glassLiveWallpaperFps", liveFps)
        putString("smartspace_football_teams", teamsJson)
        putString("smartspace_football_team_id", legacyTeamId)
        putString("smartspace_football_league", legacyLeague)
    })
}
val report: Bundle? = context.contentResolver.call(
    Uri.parse("content://dev.dawnofwar911.enhancedfeed.import"), "import_settings", null, extras,
)
```

Leave out a key Origami never wrote (`contains()` is false) rather than sending its default.

### Extras

All optional, all starting `dev.dawnofwar911.feed.import.`:

| Key (after the prefix) | Type | Meaning |
| --- | --- | --- |
| `version` | int | Schema version, `1`. Informational |
| `overwrite` | boolean | Default `false`. `true` lets Origami's values replace values the user already changed in Enhanced Feed |
| `fold_feed` | Bundle | Origami's `fold_feed` SharedPreferences values under the **same key names** (below) |
| `fold_feed_json` | String | The same as one JSON object; on a clash `fold_feed` wins |
| `feed_prefs` | Bundle | Glass and teams, by Origami's key names (below) |
| `feed_prefs_json` | String | The same as one JSON object; on a clash `feed_prefs` wins |

`fold_feed` keys (Enhanced Feed's `fold_feed` file has the same keys and formats):

| Key | Type | How it is merged |
| --- | --- | --- |
| `sources` | String, JSON array of sources | Written only when Enhanced Feed has never saved its sources (or with `overwrite`); travels with `known_defaults` |
| `known_defaults` | `ArrayList<String>` (or `String[]`) | Which built-in sources Origami had offered, so ones it removed stay removed |
| `weights` | String, JSON object key → weight (`t:topic`, `s:source`, `p:publisher`; 0 = muted) | **Per key.** Origami's weight for every key Enhanced Feed has not learned (absent, or still 1.0); Enhanced Feed's own weight (a mute included) kept unless `overwrite`. Keys only Enhanced Feed has are always kept |
| `hidden`, `liked` | String, JSON array of story ids | **Union**: Origami's ids added after Enhanced Feed's, newest 500 kept. Nothing is ever removed |
| `strip_football`, `strip_f1`, `strip_weather` | boolean | Written only when Enhanced Feed never set the switch (or it is at its default, on), or with `overwrite` |
| `background_opacity` | int, 30–90 or -1 (default) | Written only when Enhanced Feed's is unset (-1), or with `overwrite` |

`feed_prefs` keys, each written only when Enhanced Feed has it unset or at its default (or with
`overwrite`): `pref_glassBlurEnabled` (boolean), `pref_glassBlurStyle` (String), `pref_glassBlurRadius`
(int), `pref_glassLiveWallpaperCapture` (boolean), `pref_glassLiveWallpaperFps` (int),
`smartspace_football_teams` (String, JSON), `smartspace_football_team_id`, `smartspace_football_league`
(String). The list is `FeedPrefs.importable`. Any other key is reported as `unknown` and ignored.

Sending the same import again changes nothing (every name comes back `unchanged`), so Origami may
send it again from its switch-over flow, or after a restore of an old Origami backup (gap #20).

### The report

`call()` returns a Bundle: `version` (int, `1`), `result` (int: `1` imported, `0` refused), and when
imported `applied`, `unchanged`, `kept`, `unknown`, `invalid` (each `ArrayList<String>` of names:
`fold_feed.<key>` and `feed_prefs.<key>`), plus `counts` (Bundle of int: `fold_feed.weights.applied`,
`fold_feed.weights.kept`, `fold_feed.hidden.applied`, `fold_feed.liked.applied`). Names and counts
only, never values. `null` means a provider older than this change (or an unknown method). The last
import is also in Enhanced Feed's debug report.

### Who may call it

The provider (`dev.dawnofwar911.enhancedfeed.importer.FeedImportProvider`, authority
`${applicationId}.import`) is exported **without a permission**; the check is in `call()`: one of the
calling UID's packages must be in `ImportTrust.TRUSTED` and pass
`PackageManager.hasSigningCertificate(package, sha256, CERT_INPUT_SHA256)`, which follows an APK
Signature Scheme v3 lineage. That is Origami (`dev.dawnofwar911.foldlauncher`) signed with
`origami-release`, SHA-256
`71:16:A6:5A:30:DD:2C:CF:3C:D3:69:6C:65:73:F3:73:C7:A5:B5:FF:46:4D:81:6F:58:47:68:92:A6:DE:0F:FF`,
and, temporarily (`ImportTrust.ACCEPT_LEGACY_ORIGAMI_CI_CERT`), the retired public `fold-ci`
certificate
`C7:77:03:D6:AC:E6:DE:1F:3A:4D:9F:18:7D:47:64:98:70:20:54:F7:AC:03:49:F4:EB:3D:E2:6B:D9:EA:DB:2E`,
to be dropped together with Enhanced Glance's once one more Origami release after `4c6afaf` has
shipped. These are the same pins as Enhanced Glance's `set_host_key` / `import_settings`. Anyone
else gets `result = 0` and nothing is read. Origami needs
`<queries><package android:name="dev.dawnofwar911.enhancedfeed" /></queries>` (it already has it
for the overlay) to resolve the provider.

