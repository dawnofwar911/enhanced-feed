# What Enhanced Feed shares with other apps

Enhanced Feed is the single source of truth for feed behaviour: sources, parsing, ranking,
clustering, learning, the strip and the UI live here and nowhere else, tested by this repo's own
unit tests. Origami removed its built-in feed in December 2026 and is only a host now. The
launcher ↔ apps contract is written up on the launcher side in Origami's
[docs/ENHANCED_APPS.md](https://github.com/dawnofwar911/origami/blob/main/docs/ENHANCED_APPS.md).

What Enhanced Feed shares on the wire:

| Surface | Where it is defined | Enhanced Feed side |
| --- | --- | --- |
| Shared constants, AIDL, glass keys, signing pins | [origami-core](https://github.com/dawnofwar911/origami-core) (`core/` submodule, `:core-protocol`, pinned to tag `v0.2.1`, `61fa2c1`): `GlassKeys`, `Packages`, `SigningPins`, ... | `overlay/HostGlass.kt` aliases `GlassKeys`. Bump the pin in a normal PR, together with Origami's and Enhanced Glance's (PLAN.md) |
| -1 page overlay provider (`ILauncherOverlay`, `com.android.launcher3.WINDOW_OVERLAY`, api 7) | Launcher3 / Google Now overlay protocol | `overlay/FeedOverlayService.kt`; what a host binds and calls: [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md) §1–4 |
| Host glass keys (`dev.dawnofwar911.glass.*` in the `windowAttached2` bundle) | `GlassKeys` in origami-core | `overlay/HostGlass.kt`; keys and meaning: [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md) §3 |
| Settings entry point | Android's `Intent.ACTION_APPLICATION_PREFERENCES` | Exported `activity-alias` `.SettingsEntry` → `FeedSettingsActivity` (settings home, not the translucent -1 page variant). Origami's Enhanced apps screen (Origami #42 `cfcb107`) opens it with `Intent(ACTION_APPLICATION_PREFERENCES).setPackage("dev.dawnofwar911.enhancedfeed")`; the system's App info shows a settings gear for it. No extras. [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md) §7 |
| Trust | Hosts check Enhanced Feed's release certificate (`SigningPins.ENHANCED_FEED_CERT_SHA256`, APK v3 lineage) | [signing/README.md](../signing/README.md), [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md) §5. Enhanced Feed itself trusts no caller: it exports no signature-checked entry point any more and pins no Origami certificate, so Origami's rotation to `origami-release-2` (`56:D4:D1:B3:…:B4:97`, core v0.1.2) needs no change here |

Gone: the one-time Origami settings import (`import_settings`, removed after the handover ran on
the test phone in December 2026) and the cross-app golden fixtures. `app/src/test/resources/ranker_regression.json`
is Enhanced Feed's own ranker regression set, not a shared contract.
