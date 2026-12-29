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
| `dev.dawnofwar911.glass.radius` | Int | Blur radius in dp (the feed blurs at least 64 dp, as Origami's feed did) |
| `dev.dawnofwar911.glass.opacity` | Float | 0..1, the panel tint / scrim opacity over the blur |
| `dev.dawnofwar911.glass.tint` | Int (ARGB) | Optional. The scrim colour (its RGB; the alpha comes from `opacity` or our setting). `0` or absent: our default tint. Light or dark text follows the tint's lightness. |
| `dev.dawnofwar911.glass.wallpaper_capture` | Boolean | Optional. `true`: the host can't blur through the compositor either, so the feed uses its own blurred wallpaper copy only (never the compositor's blur-behind), and capture of a live wallpaper is on for the session (it still needs Shizuku to have granted Enhanced Feed). `false`: capture off for the session. |

Rules:
- Each key the host sends overrides Enhanced Feed's own setting **for that overlay session**;
  absent keys fall back to ours. A value of the wrong type is ignored (that key falls back too).
- The legacy `windowAttached(lp, cb, flags)` has no bundle: our own settings apply.
- Send `windowAttached2` again on the same window with an updated bundle whenever the settings
  change; the feed applies them live, without rebuilding its panel (list position and state stay).
- While a host bundle is active, Feed settings shows "Glass follows your launcher", and Feed
  diagnostics lists the keys received ("launcher glass: ...").

Example (Kotlin, in the host):

```kotlin
launcherClient.redraw(Bundle().apply {
    putInt("dev.dawnofwar911.glass.version", 1)
    putBoolean("dev.dawnofwar911.glass.enabled", prefs.glassBlurEnabled.get())
    putString("dev.dawnofwar911.glass.style", if (prefs.glassBlurStyle.get() == "liquid_glass") "liquid" else "standard")
    putInt("dev.dawnofwar911.glass.radius", prefs.glassBlurRadius.get())
    putFloat("dev.dawnofwar911.glass.opacity", feedBackgroundOpacityPercent / 100f) // the scrim over the blur
    putBoolean("dev.dawnofwar911.glass.wallpaper_capture", !hasCompositorBlur())
})
```

## 4. Whitelists

Hosts that whitelist providers by signature (Lawnchair's and Origami's `FeedBridge`) need
`dev.dawnofwar911.enhancedfeed` → `0xa5fc8e14`; see
[PLAN.md](PLAN.md#signature-hash-for-launcher-whitelists).
