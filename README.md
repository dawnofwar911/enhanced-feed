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

Status: reader (M1) and launcher overlay (M2) done; glass polish next. See [docs/PLAN.md](docs/PLAN.md)
for the launcher compatibility table.

Licensed under the Apache License 2.0. Contains code derived from Origami and AOSP Launcher3; see
[NOTICE](NOTICE).
