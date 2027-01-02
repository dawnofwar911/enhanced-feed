# Enhanced Feed: plan

Enhanced Feed is a -1 feed as its own app (it began as a copy of Origami's built-in feed, which
Origami has since removed): a reader you can open on its own, and a feed
provider that launchers which accept third-party feeds can show on their left-most page.
Package `dev.dawnofwar911.enhancedfeed`, minSdk 31, target 37.

Tests: shared with Origami and Enhanced Glance in origami-core's
[TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md). **Tests: edit
before you add**: extend the test file named after the class, a bug fix is a new table row, one place
per rule, and each PR says tests added / changed / removed. Audit: [TESTS_AUDIT.md](TESTS_AUDIT.md).

## Architecture

```
app/
  aidl/com/google/android/libraries/launcherclient/   ILauncherOverlay(+Callback), from Origami
  feed/        data + ranking       (originally ported from Origami feed/; EF owns it now)
    FeedModels, FeedParser, FeedRepository, FeedStore, FeedRanker, FeedLearning (v2: learning/),
    StoryClusterer, FeedImages, FeedViewMemory
  learning/    feed learning v2     (EF-only, pure Kotlin: interest model, signals, impressions,
               exploration, "why", codec/migration; docs/LEARNING.md)
  ui/          Compose UI           (FeedScreen, FeedStrip pills, liquid glass)
  overlay/     FeedOverlayService   the -1 screen provider launchers bind to
  FeedActivity launcher-less reader
core/          origami-core (git submodule, pinned to v0.2.1): :core-protocol, the wire constants
               shared with Origami and Enhanced Glance (GlassKeys, Packages, SigningPins, ...);
               the only shared contract, see CONTRACT.md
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

The gesture and animation logic was adapted from Origami's former FoldFeedOverlay to drive our own
window instead of a view inside the launcher.

### Which launchers can show it

| Launcher | Shows Enhanced Feed? | How |
| --- | --- | --- |
| **Origami** (fold-launcher) | Yes | Origami's `FeedBridge` trusts Enhanced Feed by its release-certificate pin (`SigningPins.ENHANCED_FEED_CERT_SHA256`); pick **Enhanced Feed** under Home screen → Feed provider. Origami has no built-in feed any more. |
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
- **Refresh**: stories are fetched in the background (`FeedPrefetch`, `FeedPrefetchJob`, January
  2027) or by a pull to refresh, never because the feed opened; opening shows the stored view at once
  (only with nothing stored at all, the first run or the cache cleared, does opening fetch). The
  strip (scores, weather) still loads when stale on opening and every 2 minutes while the feed stays
  open and the launcher is resumed.
- **Fold/unfold**: the window follows the launcher's; the panel is rebuilt for the new size (one lane
  on the cover screen, two inside), keeping the story you were on.
- **Glass** (M3): with glass on, the panel draws the feed's own blurred copy of the wallpaper
  (`WallpaperBackdrop`, Origami's HomeBackdrop), so only the wallpaper is blurred, not the home
  screen sliding behind it. Until the copy is ready, or when there can't be one (no wallpaper
  access; a live wallpaper without the Shizuku capture), the window blurs what is behind it
  (`FLAG_BLUR_BEHIND`, stepped with the open progress). With neither the copy nor compositor blur
  on the current screen (e.g. a foldable's inner screen with a live wallpaper and no Shizuku
  capture), a plain tint at the same "Background opacity", as in battery saver: the glass look and
  opacity come from the settings only and are identical folded and unfolded (`EffectiveGlass`);
  the screen decides only what blurs. A launcher can send its own glass settings (host glass,
  [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md)). Liquid style draws Origami's GlassDrawable
  liquid layers on cards and pills; a launcher's grain (host glass v2 `texture`: film or Origami's
  paper grain, with `texture_intensity`) is drawn over the glass page and on every card and pill
  while something blurs. Origami must send the texture keys (origami-core PR #11, `GlassKeys` v2)
  before its paper grain reaches the feed.

## Where the code came from
The feed was **copied** from fold-launcher `16-dev` (f70b574), keeping licence headers (Apache 2.0) and
the attribution in NOTICE. Origami has since removed its feed, so Enhanced Feed is the only
implementation and the single source of truth for feed behaviour; nothing is kept in step with
Origami any more (the shared wire contract is origami-core, [CONTRACT.md](CONTRACT.md)). Launcher-only
parts were replaced:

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
- [x] **M3 Glass and diagnostics** (PR #3, ported from Origami): glass fallbacks and wallpaper-only overlay glass, fold fling
  fix, full diagnostics, Origami-style settings rows, host glass, activity starts from the overlay,
  snackbar timeout. See the port history below. On-device testing on the Samsung foldable still to do.
- [x] **Shared constants from origami-core**: `core/` is the origami-core submodule pinned to
  `v0.1.2` (`1d5930d`; `v0.1.0` `dc3b866` until 2026-12-30), built as `:core-protocol`. HostGlass's `KEY_*`, `STYLE_*` and `VERSION` alias
  `GlassKeys` (values byte-identical, checked). v0.1.2 (`core-v0.1.2`): `SigningPins.ORIGAMI_CERT_SHA256`
  is Origami's rotated `origami-release-2` (`56:D4:D1:B3:…:B4:97`, lineage fold-ci → origami-release
  `71:16:…` → origami-release-2), `HostKey` removed, `GlanceBundles` added; `GlassKeys` unchanged. Enhanced
  Feed pins no Origami certificate (the overlay accepts any host that binds it), so the rotation
  needs no change here.
  Bump the pin in a normal PR: `git -C core fetch --tags && git -C core checkout vX.Y.Z && git add core`,
  together with Origami's and Enhanced Glance's bumps. CI checks out with `submodules: true`.

- [x] **Feed learning v2** (PR #7, `cc607d4`): entity-level
  interest model with short-term (3 d) and long-term (60 d) layers and lazy decay, impressions,
  dwell normalised by length, share, exploration (~1 in 8), "Your interests" (follow / mute / reset,
  Fresh start, Reset all), "Why this story?"; v1 weights migrate into the long-term layer. Design
  and research: [LEARNING.md](LEARNING.md).
  Next: feed the article's word count into dwell when the reader can get it; tune amounts after use.
- [x] **Origami handover done** (December 2026): Origami handed its built-in feed's state over once
  (`import_settings`), verified on the test phone, then removed its feed (Origami #38 `5da017d`, #39
  `12c2fbe`). Enhanced Feed's import provider, its Origami signing pins (release and the retired
  `fold-ci`), the Origami parity fixtures and PARITY.md are removed; the ranker fixture stays as
  EF's own `ranker_regression.json`. See [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md) §6.

- [x] **Settings modernised** (December 2026): Origami's settings design (home of categories with
  summaries, grouped rounded cards, list sheets, search, shared-axis transitions, predictive back,
  two panes on the unfolded Fold); categories Your feed, Interests & learning, Top strip (with pill
  order), Look, Launcher (-1 page status and setup), About & troubleshooting. Duplicates removed
  (topics listed twice, muted publishers, a second Reset), v1 `weights` deleted after v2 is saved.
  Audit and structure: [SETTINGS.md](SETTINGS.md).

- [x] **Settings reorganised to the approved mockups** (December 2026, shared design with Enhanced
  Glance): Your feed split into Topics / Publications / Saved stories pages; Look split into
  Colours (radio group, only while Origami is home, no note), Light and dark, Reading & touch (Text
  size as segmented buttons, Lighter feed, Vibrate on taps) and Greeting, with Glass & wallpaper on
  its own page (main switch, Glass style as segmented buttons); Top strip › Football its own page
  (main switch "Football pill", Your teams) with Add a team below it; Launcher › Other launchers and
  About › Updates as pages. Every option and stored key kept. Search covers every option
  (`SettingsOption`) with its breadcrumb and highlights the row it opens; health check fixes and the
  update notification land on the new pages (`SettingsDeepLinks`); first-run setup unchanged.
  Tested in `SettingsCatalogTest`. See [SETTINGS.md](SETTINGS.md) "Structure".

- [x] **Settings entry point and story-tab audit** (December 2026): `ACTION_APPLICATION_PREFERENCES`
  opens the settings home (exported alias `.SettingsEntry`, used by Origami #42 and App info;
  [LAUNCHER_INTEGRATION.md](LAUNCHER_INTEGRATION.md) §7). Story tabs are pinned to the Custom Tabs
  browser even before the session binds (links YouTube/Reddit/BBC claim no longer leave for those
  apps), a tab result within 1 s isn't counted as the reader closing it, dwell under 1 s is ignored,
  and strip-pill links no longer report a close that a waiting story could be credited with.

- [x] **Menu Settings always opens the home** (December 2026, `SettingsLaunch`, `SettingsLaunchTest`):
  the -1 page's `OverlaySettingsActivity` lives in its own task and was started with a bare
  `FLAG_ACTIVITY_NEW_TASK`; when that task was still alive (settings left with Home), Android only
  brought it forward (intents compared without extras), so the route was ignored and the last page
  came back. Every settings intent now carries `SettingsLaunch.flags`: `NEW_TASK | CLEAR_TASK` over
  the -1 page (a fresh activity at the route), `CLEAR_TOP` in the standalone reader (keeps the feed
  below). `onNewIntent` restarts the settings at the new route as a fallback. Deep links unchanged.

- [x] **"New stories" pill, Discover style** (December 2026, `PendingStories`, `PendingStoriesTest`):
  the pill shows only when a refresh fetched stories the feed didn't have (new id, and not the same
  headline from the same outlet under another link) and the held-back ranking leads a card with one
  the list doesn't show. Before, any re-rank of the held list (learning nudges from scrolling past
  cards, hides, a background refresh of the same set) could raise it, because the ranker's 150-card
  cut churned and old stories counted as new; tapping it then showed the ranker's order with the
  same top. A tap now puts the new cards at the top (ranked among themselves, then the rest as
  ranked), scrolls to the top and flashes an accent rim on them (2.2 s). The jump forgets what was
  on screen without counting it as scrolled past (`ImpressionTracker.forgetVisible`). Same code for
  the overlay and FeedActivity (both host FeedScreen); the reset-to-top after a long time away still
  shows the plain ranking.
  **At the top, in place** (January 2027, nightly only, `new-stories-at-top`): as in Discover, the
  pill is only for a list scrolled down into the stories. The list counts as at the top while its
  header is the first visible row scrolled by at most 48 dp (`PendingStories.nearTop`); `scrolledDown`
  follows that. A held list at the top (held only by the 30-minute hold after opening a story) gets
  the cards led by new stories inserted above what it shows, in the ranker's order among themselves,
  its own order kept below and recorded in the held order (`PendingStories.arrival` / `toInsert`,
  `FeedRepository.insertInPlace`), with no pill; story cards carry `Modifier.animateItem()` so they
  slide in. Scrolling back to the top while the pill shows does the same (`FeedRepository.onReachedTop`).
  The pill is drawn only away from the top, under the status bar on its scrim band, so it never
  overlaps the greeting. Tested in `PendingStoriesTest`; no new strings.

- [x] **Discover-style refresh freshness** (December 2026, `SeenStories`, `FeedFreshness`,
  `FeedFreshnessTest`): a pull to refresh used to show much the same cards, because the ranker
  orders only by recency × interest (yesterday's top stories stay on top), impressions only fed the
  learning (and only counted cards that scrolled off), opened stories stayed, and a pull within
  10 minutes of the last fetch reused the cached feeds. Now a card on screen ≥ 1 s is *seen* and an
  opened story *opened* (`seen_stories`, 48 h expiry, 1,500 cap, phone only, cleared by Reset all
  learning, not backed up). At each new view (a refresh, the first load, the feed reopened after
  10 min away; never while you look, so cards don't jump) never-seen cards come first in the ranker's
  order, seen ones follow below a "Seen earlier" line (fewest impressions first; at most 10, or enough
  to make 30 cards), cards seen 3 times drop (they fill in only if the feed would be short), opened
  cards leave unless 2+ never-seen stories joined the event since (a major update). With nothing new
  the top says "You're all caught up · No new stories since you last looked". A pull now asks the
  sources again after 1 minute (background refreshes keep the 10-minute reuse). No setting.

- [x] **Saved stories, reading comfort, accessibility** (December 2026): Save story from the card's
  menu and the story tab's menu (a strong learning signal, LEARNING.md); a Saved pill (hidden when
  empty, switchable) opens Saved stories, kept offline; Text size and Lighter feed in Look; content
  descriptions, headings, 48 dp targets and haptics (switchable). See [SETTINGS.md](SETTINGS.md).

- [x] **First-run setup, health check, What's new** (December 2026): swipeable setup on a fresh
  install (topics and publications, top strip, -1 page for the current home app or just the app,
  permissions; Run setup again in About); a health check card on the settings home with one-tap
  fixes; release notes after an update, from the PR titles CI writes into the feed-nightly release.
  See [SETTINGS.md](SETTINGS.md).

- [x] **No personal defaults** (December 2026, as Enhanced Glance #9): the old single football team
  setting no longer defaults to a club, so with no team picked the football pill shows nothing; a
  team someone actually stored still carries over. Setup's Football teams row and the health check
  ("Football has no teams", Pick teams) prompt to pick one while the pill is on.

- [x] **Launcher icon and label** (December 2026): the icon is now a newspaper boat in Origami's
  folded-paper style (cream sail and hull, coral masthead and story lines on the hull) on Origami's
  deep indigo `#1D2B53`, with a matching monochrome layer for themed icons. The home-screen label
  is the short "Feed" (`launcher_label`, set on the launcher activity `FeedActivity` only); the app
  stays "Enhanced Feed" (`app_name`, the application label) in App info, settings, notifications,
  the launchers' feed (-1 page) picker and the README. Pairs with Enhanced Glance's origami owl and
  "Glance" label.

- [x] **Discover-style ranking** (January 2027, from the Discover review): `Clickbait` (a gentle
  headline penalty, ×0.85–0.7, tested in `ClickbaitTest`) and a small outlet penalty on a bounce;
  `TopStories` (Google News headlines + 7 sections per `Edition`, a setting rather than a stored
  source) as the exploration pool and an optional Top stories card at position 2; a card's lead
  prefers a specialist RSS publication on the card's topic, then the preferred source, then the
  earliest publisher (`ranker_regression.json` v2); neutral defaults (topics and niche publications
  ship off on a new install, offered in setup); Accept-Language from the `Edition`. Tested in
  `TopStoriesTest`, `FeedDefaultsTest`, `EditionsTest`.
- [x] **Discover-style cards** (January 2027, review items B1, C1, B4 localising): Follow /
  Following ✓ / Not interested in the story's strongest entity and topic in the card menu
  (`StorySubjects`, tested in `StorySubjectsTest`), the site item renamed "Don't show stories from";
  small or unsized feed pictures swapped for the article's bigger og:image, read with its width and
  `max-image-preview` (`PictureSize`, `PictureSizeTest`), and a square-thumbnail card layout for
  pictures that stay small (`PictureSize.Layout`, decided at first look like before); `WhyThis`
  reasons and `TimeAgo` localised in all 8 languages.
- [x] **Cold start and From your reading** (January 2027): a new install follows nothing
  (`DefaultsGen`; every built-in publication ships off, no built-in Google News topics, strip pills
  off, broad preset chips only) and its first feed is Top stories in the feed (`top_stories_feed`)
  plus what setup picked; exploration every 5th card for the first 7 days; installs from before keep
  their defaults (`FeedDefaults.legacySources`). `ReadingDays` + `ReadingAdds` add topics and
  publications you keep reading (strength and 3+ days in 14; one of each a day, 10 automatic, then
  suggestions; Undo, Not now 30 days, Never, removed 90 days), outlets' feeds found by
  `FeedDiscovery` after a refresh on Wi-Fi. docs/LEARNING.md. Tested in `FeedDefaultsTest`,
  `ReadingAddsTest`, `FeedDiscoveryTest`, `TopStoriesTest`, `ExplorationTest`, `WhyThisTest`.
- [x] **Less generic news as the feed learns, smattered exploring, related topics** (January 2027):
  `LearningMaturity` (strong long-term interests + days of history, 0–1; mature at 0.7) scales the
  generic share: the Top stories card has a choice (`top_stories_card_choice`: automatic / always /
  off; on becomes automatic, off stays off) and on automatic goes from 5 headlines at position 2
  to 3 at position 6 (it hid once mature until the next change; `TopStories.cardPlan`); top stories in the feed that
  match nothing you read are multiplied by 1 → 0.3 (`TopStories.genericWeight`). Exploring moves
  from fixed every-8th slots to `Exploration.slots` (average gap 5 cold → 6.5 mature, varied,
  never adjacent), two in three **adjacent** (a name linked to a strong interest in `RelatedGraph`,
  the co-occurrence of subjects in stories you engaged with and their related coverage, or a story
  from the related-topic hunt) and one in three **new for you**. `RelatedTopics` + `RelatedHunt`:
  at most 6 Google News searches for related subjects and 3 for interests the feed is short of per
  refresh, a new plan every 6 h, answers cached 6 h, none with Lighter feed, half on a metered
  network. Why this story says "Exploring: related to X" / "New for you"; the card chip "Because
  you read about X"; diagnostics show maturity, generic share, exploring counts and searches run.
  Tested in `LearningMaturityTest`, `RelatedTopicsTest`, `FeedRankerTest`,
  `ExplorationTest`, `WhyThisTest`, `TopStoriesTest`.
- [x] **Top stories kept, no duplicates, a feed that doesn't move** (January 2027, after user
  feedback): Automatic never hides the Top stories card (compact 3 at position 6 once mature, no
  migration needed); with Top stories in your feed, at least one top story in every 10 cards,
  never two in a row while another fits (`TopStories.FEED_EVERY`, `FeedRanker.arrange`); one card
  per event across feed, exploring, related and the card (sibling folding from every pool, card
  headlines one per event and never an event with your own story), `StoryDedupe` by article link,
  Google News article id, headline and near-identical headline, candidates after your sources,
  the card last with a spare; stories shown in the card never come back as feed cards in a session
  (and the reverse). `FeedViewLock`: repeated opens idempotent, a pull joining a running refresh
  shows its result (the one-background-refresh-per-view rule went with the background refresh, below), new rankings held behind the New stories pill, the next view built
  out of sight after 10 minutes closed. Diagnostics: duplicates by reason; open calls / refreshes
  coalesced, rebuilds deferred. Tested in `StoryDedupeTest`, `TopStoriesTest`, `FeedViewLockTest`,
  `FeedRankerTest`.
- [x] **Background refresh, like Discover** (January 2027, Alex: "while the feed is open it must only
  fetch on a pull-down refresh"). `FeedPrefetchJob` (JobScheduler, like the update check; no
  WorkManager dependency): periodic about every 2 h (30 min flex), any network, battery not low, not
  with Battery saver on or under Data Saver on a metered network, skipped when a fetch ran in the
  last 30 min; a one-off after the screen turns on / unlock when the last fetch is over 30 min old
  (at most one per 30 min; a receiver registered while the process runs, no service of its own, so
  it only works while the launcher keeps the overlay bound: the periodic job covers the rest); a
  one-off when topics or publications change (no longer fetched on the next open). **Never while
  the feed is on screen**: it skips (a sources change waits and tries again). It fetches with the
  usual rate limits (10-minute source reuse, Google News lanes, the related hunt's 6 h plan, source
  health), ranks, stores the next view as story ids (`feed_view_v1.json`, `FeedPrefetch.encodeView`)
  so even a fresh process shows it without ranking first, and gets the top 8 cards' pictures ready
  at the sizes the feed last used (`FeedImages.warm`, Coil's caches). Prefetched cards are not seen.
  Opening the feed fetches nothing (only with nothing stored at all); the on-screen timer only loads
  the strip; after 10 minutes away the next view is still built from stored data, with no network.
  One landing while the feed shows waits behind the New stories pill. No new setting. Developer
  options › Troubleshooting › Background refresh (last run and result, tap for one now) and a
  diagnostics line. Tested in `FeedPrefetchTest`, `FeedViewLockTest`.
- [x] **Your feed vs Interests & learning** (January 2027, approved design review): Your feed is
  what you chose, Interests & learning what the feed worked out. "Don't show stories from X" always
  mutes the outlet by name and website (`w:` keys, Google News included) and switches off a
  matching feed, marked "Muted from a story"; new Your feed › **Muted** page (publications, topics,
  people, words; Unmute) and Publications › Muted from the same store; Topics renamed **Topics,
  people & teams** with followed people as chips and one kind of topic follow (card ↔ chips);
  new Your feed › **Top stories** page; Add from your reading moved to Interests & learning; Your
  interests learned only (Follow per row; ⋮ Less, Mute, Reset) under a "Your follows and mutes"
  link; Reset all learning keeps follows and mutes; backups carry them (`choices`). No data
  migrated or lost: existing pins and mutes show in the new places. Strings in all 8 languages.
  `FollowsAndMutes`; tested in `FollowsAndMutesTest`, `SettingsCatalogTest`.
  Next (review order): learned freshness per topic, publisher page / Favourites, "Tell your feed",
  Full coverage, reader mode with word count, background top-up.
- [x] **Mute an outlet, not a website** (January 2027, Alex): on a website with several outlets or
  sections (bbc.co.uk/news vs /sport, The Guardian's sections) "Don't show stories from X" mutes
  only that outlet's section and name, and switches off only its feeds; single-outlet websites are
  still muted whole. No "whole website" option. 1.1.x whole-website mutes become their outlet where
  known, else stay as they were. `Outlets`; tested in `OutletsTest`. See docs/SETTINGS.md.
- [x] **Follow kinds** (January 2027, Alex): Topics, people & teams splits into **Topics** and
  **People & teams** (people and sports teams only; companies, products and places stay topics).
  Each followed topic's kind comes from your "Move to …" choice, then Wikidata (free, keyless,
  cached for good, Wi-Fi or one name a run on mobile data), then the learning's "it's a name";
  queries are topics. People, teams and companies are pinned as entities too. Long-press a chip to
  move it. Developer options › Follow kinds shows the source per chip. `FollowKinds`,
  `FollowKindsRunner`; tested in `FollowKindsTest` (recorded Wikidata answers: club, national team,
  F1 team vs the car, person, company, the Jaguar marque, place, league, query, override),
  `FollowsAndMutesTest`, `SettingsCatalogTest`. See docs/SETTINGS.md.
- [x] **Follow kinds ahead of time** (January 2027, Alex: chips hopped from Topics to People &
  teams on first open, nightly 243): sorting runs in the background, never on page open: a
  one-off `FollowKindsJob` after an update or first launch (Wi-Fi, then any network after 15 min,
  up to 40 names), after each refresh, and at once for a topic you follow (the Add field waits up
  to 1.5 s, no spinner). JobScheduler rather than WorkManager (the app's existing pattern,
  `UpdateCheckJob`; no new dependency). Nightly 245's **Sorting…** group was removed the same day
  (Alex: sorting should be quick and invisible): a name not answered yet is placed silently by the
  local guess and, if the answer differs, its chip slides to its section (`ChipMotion`: each chip's
  content kept across both sections with `movableContentOf` and `animateBounds` in a
  `LookaheadScope`; the page is a scrolling Column, not a lazy list, so `animateItem` doesn't
  apply). Tested in `FollowKindsTest` (run limits, job plan, placement: guess, then the answer) and
  `FollowsAndMutesTest` (placements wiring).
- [x] **Team stories in sport topics** (January 2027, Alex: following "Football" filled the feed
  with clubs he doesn't follow): a general sport topic (every word sport vocabulary, not a person
  or team) gives general news; a story from it whose headline names a club you don't follow is left
  out before ranking (national teams, round-ups of 3+ clubs and followed teams stay). Clubs come
  from Wikidata, looked up once per headline name after a refresh in `FollowKindsRunner` (same
  pacing and pause, 25 names on Wi-Fi / 4 on mobile data), team-looking results first
  (`FollowKinds.Lookup.team`), kept in `sport_teams`. No setting, no UI; newly known clubs apply at
  the next ranking (out of sight at once), never under a feed on screen. Diagnostics: one counts
  line in Copy feed diagnostics. `SportTeams`; tested in `SportTeamsTest` and `FollowKindsTest`
  (recorded answers: Arsenal, Liverpool over the city, Chelsea, Scuderia Ferrari, England national
  team, a person). See docs/SETTINGS.md, "Team stories in sport topics".
- [x] **Sport-topic filter that works on a background-only feed; general words stay topics**
  (January 2027, report on 1.2.0: other clubs' stories still under Football; diagnostics "0 names
  looked up, 0 clubs", Follow kinds "Gaming — place", "Space — product", "Football — name"). Root
  causes: (1) club names were only looked up in a fire-and-forget coroutine after a refresh, and
  since the background refresh (#68) is the only refresh, its job ended before they ran, so no club
  was ever known; (2) `FollowKinds.Lookup` preferred a same-case exact label, and a chip is always
  capitalised, so proper nouns ("Gaming" the Austrian town, "Space" the 2014 game, "Football" a 1986
  game) beat the general concepts Wikidata writes in lower case; a topic answer without an item then
  lost to the learning's name guess. Fixes: `SportTeamsSeed` (about 230 clubs built in, offline,
  only where the name ends its run of capitals); the background refresh waits for the lookups
  (`FeedPrefetch.LOOKUP_WAIT_MS`); team lookups no longer dropped while a follow-kinds batch runs;
  `FollowKinds.readings` (a concept wins unless the proper noun is a person, team or company;
  `LOOKUP_VERSION` 2 re-asks older answers, people and teams aside); diagnostics show clubs built in
  vs looked up. Tested in `SportTeamsTest` and `FollowKindsTest` (recorded answers for Gaming, Space,
  Football, Technology, Jaguar).
- [x] **One story, two headlines: same outlet, same picture** (January 2027, `fix/dedupe-same-picture`;
  phone report: two Android Police cards, same picture, "5 unconventional Android keyboards worth
  trying" with its subtitle and "I got tired of QWERTY, so I tried these 5 weird Android keyboards";
  diagnostics "duplicates removed: same article link 1"). Root cause: the publisher's RSS `<title>`
  and the page's og:title (which Google News shows) differ, so no headline rule matched; the Google
  copy's publisher URL (`FeedImages.knownArticle`) is only learned by its picture lookup, which runs
  after ranking as the card nears the screen, and the view lock never re-ranks, so the article-link
  rule couldn't see it either. Fix: `StoryDedupe` gains `Reason.SAME_PICTURE`: outlet (`outletKey`:
  publisher name reduced, else the article's host) plus `pictureKey` (host without www, lower-case
  path without query or WordPress `-WxH` suffix) within `PICTURE_WINDOW_MS` (6 h); a picture three
  or more different headlines of one outlet share, or whose file name says logo / placeholder /
  default, never counts. The picture comes from `FeedImages.knownPicture` (feed picture, else the
  lookup's). `FeedRepository.dropLateRepeats` runs `dedupe` again on the cards showing 1.5 s after
  `FeedImages.arrivals` bumps, dropping a repeat in place like a hidden card (held order mapped
  through `Result.byInput`). The copy that stays keeps its place and takes a dropped repeat's
  subtitle or picture when it has none (same article, same picture or same outlet's headline only).
  Strong headline similarity within one outlet was not added: an outlet's series share most words,
  and this case shares only three. Diagnostics: "same picture, same outlet N" and "after pictures
  arrived: ...". Tested in `StoryDedupeTest.theSamePictureFromOneOutletIsOneStory` (table, this case).
- [x] **Design language** (January 2027): the shared
  [DESIGN.md](https://github.com/dawnofwar911/origami-core/blob/main/DESIGN.md) in origami-core is
  the rulebook for all UI (pointer in docs/DESIGN.md; read it before any UI work). Drift fixed where
  it gives a canonical answer: D5 (Updates sheet Cancel is a `TextButton`; the Health card's row fix
  stays `FilledTonalButton`), D8 (the "New" mark on suggested topics and new publications is plain
  grey text, not a tinted tag). D2: the tick on the selected segment stays (Alex). D1 (Alex, 2 Jan
  2027): Origami's segmented style everywhere: `SegmentedPreference` is now connected toggle buttons
  (filled `primary` + check when chosen, `surfaceContainerHighest` otherwise, 40 dp, grey line under
  them; adapted from Origami's `OrigamiSegmentedRow`), each read as a radio button in one selectable
  group; the Top stories card choice moved from a list sheet to it. Still open in the doc: D10 (font). D9 needs nothing here (EF already uses
  `SettingsFrames`).
- [x] **Hide, don't grey out; buttons per 4.4** (January 2027, DESIGN.md 4.7 and D5): rows that
  depend on another setting on the same page slide away and keep their values, and search leaves
  them out (`SettingsShown`): Top stories card / Top stories in your feed, Glass style, Background
  opacity (and its Glass group), live wallpaper frame rate. Blockers outside the page keep a visible
  row with a tap that fixes it: live capture opens Shizuku, Language on Android 12 opens the phone's
  language settings. Allowed disabled states kept (permission done, busy, at the maximum, not valid
  yet; see docs/SETTINGS.md "Rows that don't apply"). The list sheet's Cancel and What's new's
  "Release page" are `TextButton`s. Segmented labels never truncate: shorter labels in all 8
  languages (Auto / Always / Off on Top stories, whose two switch lines are now one short sentence
  each), and `SegmentedPreference` falls back to the list-choice row when a label wouldn't fit
  (`SegmentedFit`).
- [x] **Tests: edit before you add** (`tests/edit-before-you-add`, 2 Jan 2027): Origami added
  shared testing rules for all three apps (origami-core `TESTING.md`). Enhanced Feed points to them
  (README, this plan, `app/src/test/README.md`) and was audited against them
  ([TESTS_AUDIT.md](TESTS_AUDIT.md)): 580 tests in 76 files became 553 in 75, nothing a test
  asserted left unchecked. No app code changed.

## Port history (from Origami)
What the port from Origami `16-dev` (a8d8a44; the feed was copied at f70b574) did with each part.
Historical: Origami no longer has a feed, so none of this is kept in step.

| Origami feature | Status | Notes |
| --- | --- | --- |
| Feed data layer, FeedScreen, strip (M1/M2) | Ported | unchanged from #1/#2 |
| On-device learning | Replaced (v2) | Feed learning v2, see [LEARNING.md](LEARNING.md) |
| Changes in the feed since f70b574 | Ported / adapted | Only three: the settings page title "Enhanced Feed" (ported); the diagnostics' "feed provider" wording (adapted into the new diagnostics); the provider name "Enhanced Feed (built in)" (launcher-only, n/a) |
| `FeedFlingBehavior` (fold fling-speed fix) | Ported | Panel measures the release velocity with its own VelocityTracker in view coordinates (`takeReleaseVelocity`, 200 ms freshness), the grid's fling uses it when > 1.25x Compose's and in the same direction; logged as `fling:`. In the activity Compose's velocity is used unchanged (Origami's panel-only path). |
| `logPanelState` (panel/display/fling config line) | Ported | on build, open, lane change |
| `FeedDiagnostics` | Ported (all fields) + extended | Launcher-side fields map onto the protocol (client, client options, feed enabled, status reported); adds device/display/lanes, glass mode and backdrop source, compositor/live/access, Shizuku state, per-screen live wallpaper, host glass, blocked activity starts, last fling. Plus "Share debug logs" (Origami's FoldDebugReport, as text: diagnostics + own logcat). |
| Glass: compositor blur | Adapted | activity: window background blur; overlay: blur-behind only as the fallback (it also blurs the launcher) |
| Glass: blurred wallpaper copy (`HomeBackdrop`) | Adapted (`WallpaperBackdrop`) | Same blur (blur-engine CPU backend, 1/(r/3) downscale), cover-fit, colours listener, live capture paths. One per feed window instead of one per launcher; no depth blur; wallpaper offset fixed at the first page (0, RTL 1; activity 0.5) because another app's launcher doesn't report its offsets; no stretch-while-resizing (re-rendered on fold/unfold). |
| `LiveWallpaperCapture` + `WallpaperCaptureService` (Shizuku) + `LiveWallpaperStream` | Ported | Portable: Shizuku runs the user service for any app with its permission; `screenshotWallpaper` / `mirrorWallpaperSurface` need the shell uid, not launcher privileges. Own opt-in switch and fps choice in Settings → Look. |
| `FoldScreenWallpapers` (live wallpaper per screen) | Ported | noted on every open and fold/unfold; settings warn about the other screen |
| `GlassPowerSave`, `isLiveWallpaper`, `hasCompositorBlur`, `deviceHasWindowBlur`, `useGlassFallback` | Ported | `CROSS_WINDOW_BLUR_SUPPORTED` read by reflection (hidden in the SDK) |
| Wallpaper access (`FileAccessManager`) | Adapted | "All files access" (`MANAGE_EXTERNAL_STORAGE`) only; Origami also checks media permissions on 13+, which WallpaperManager doesn't need |
| `GlassDrawable` liquid layers on cards and pills | Ported (`ui/OrigamiGlassLayers.kt`) | Liquid style draws GlassDrawable's layers with its numbers (frosted fill, gloss, inner glow, rim, speculars), so cards match Origami's tiles; no refraction (the compositor only blurs there too) |
| Glass texture (film / Origami paper grain) | Ported (`blur/GlassGrain.kt`), host-driven | Same tile, algorithm and seed as Origami's `GlassNoise` / `OrigamiPaperGrain`; drawn only when the launcher sends `glass.texture` (v2) and something blurs. No own setting |
| Max opacity, per-surface switches | Not applicable | launcher surfaces; not used by Origami's feed |
| Settings components (PreferenceScaffold/TopBar, groups, PreferenceTemplate on SegmentedListItem, Switch/Slider/Warning preferences, ExpandAndShrink) | Ported | same spacing, shapes, colours, type; haptics (MSDL), per-screen selector and search left out (launcher-only) |
| Glass & blur wallpaper group (access, live capture, fps, warnings) | Ported | in Settings → Look → Wallpaper, shown only when something is missing |
| Strip-bounds tracking | Ported (was in #2) | pill row bounds from Compose; horizontal swipes there stay with the pills |
| Host glass (launcher sends its glass) | New | see LAUNCHER_INTEGRATION.md |
| Activity starts from the overlay | Adapted | Origami starts them from the launcher activity. Android 14+ BAL blocks a separate app; needs the host's `BIND_ALLOW_ACTIVITY_STARTS`, with a "Display over other apps" fallback (LAUNCHER_INTEGRATION.md). Feed stays open underneath, as in Origami. |
| Undo snackbar timeout | Fixed | `showSnackbar` with an action defaults to `Indefinite` in Material 3; now `Long` (10 s) for Undo and `Short` (4 s) for "more like this", and dismissed when the feed closes |
| Not possible | — | Reading another launcher's wallpaper offset/zoom (no API); the launcher's depth blur; `FeedBridge` whitelist (host-side) |

- [x] **1.0.0** (30 Dec 2026, `release-1.0.0`): versionName `1.0.0-<sha>` (versionCode stays the CI
  run number plus `BUILD_NUMBER_OFFSET`), CHANGELOG.md, an **Update channel** in About › Updates
  (Stable, the default, reads the latest `v*` release; Nightly the rolling `feed-nightly`; compared
  by versionCode, never a downgrade, "ahead of the latest stable release" on a newer nightly;
  SETTINGS.md "Update channel"). The v1.0.0 tag and release carry the signed APK built by main's CI
  for the merge commit (`EnhancedFeed-1.0.0.apk`, the same build as that nightly); `.github/workflows/release.yml`
  (a v* tag push, or Run workflow with a tag) waits for main's build of the tagged commit, checks
  the APK's v3 release signer, versionCode and versionName, uploads it to the tag's release
  (creating a draft when there is none) and adds the hidden build line to the notes when missing;
  it needs no secrets and leaves build.yml and `feed-nightly` (still a pre-release) as they were.
- [x] **Stable versionName and identical About / Updates** (30 Dec 2026, `stable-version-about-updates`):
  a stable release's APK is built and signed on its tag by `.github/workflows/release.yml` (the same
  signing steps and secrets as build.yml's main builds, copied so build.yml and `feed-nightly` are
  untouched) with versionName exactly the tag without "v" (`RELEASE_VERSION`, e.g. "1.0.1") and
  versionCode one above every build so far (`BUILD_NUMBER`: build.yml's latest run + offset + 1,
  and above the nightly); nightly, pull request and local builds stay `1.0.0-<sha>`. It checks the
  v3 release signer, versionCode and versionName with apksigner / aapt2, uploads
  `EnhancedFeed-<version>.apk` (replacing an earlier one) and writes the hidden build line.
  `UpdateVersion.installed` reads a plain "1.0.1" versionName as a stable build (build number from
  versionCode), so the updater doesn't loop on it; the app shows "Version 1.0.1" / "Installed: 1.0.1"
  with no build number or commit on a stable build, and the build and commit on a nightly. About and
  About › Updates are laid out the same as Enhanced Glance's (Version, Source code, Updates ▸; the Updates
  page: Update channel, Check for updates, What's new, Latest release / Latest nightly build following
  the channel; Automatic: What's new after updates, daily check, Allow notifications). These app
  changes ship in nightlies and reach Stable with the next tested release: v1.0.0's code reads the
  build number from the sha in versionName, so its APK can't be rebuilt as plain "1.0.0" (it would
  offer itself as an update forever) and keeps `1.0.0-<sha>`.

- [x] **1.1.0** (1 Jan 2027): the `v1.1.0` release, built from main at `1d86ec8` by
  `.github/workflows/release.yml` as above; everything from "1.0.1 fixes" to "Updates sheet" below
  (marked 1.1.0) shipped in it. CHANGELOG.md's "Unreleased" section became "1.1.0 (1 January 2027)".
- [x] **1.0.1 fixes** (1.1.0, `fix-1.0.1`): **Baseline profile**: a hand-written
  `app/src/main/baseline-prof.txt` (process start, the reader, the -1 overlay, feed data, learning,
  strip; settings post-startup) that AGP compiles into the APK (`assets/dexopt/baseline.prof`,
  rewritten through R8's mapping), installed by `androidx.profileinstaller` on first launch, which
  sideloaded installs need since no store installs it. The `androidx.baselineprofile` plugin was
  not used: generating a profile needs a macrobenchmark module and an emulator or device in CI (a
  workflow change); a generated profile can replace this file later with no other change.
  **Share debug logs** (About › Troubleshooting): the file now has the diagnostics (version,
  device, Android version, feed state), a settings dump (every SharedPreferences file and the
  `feed_prefs` DataStore by key; `feed/DebugRedaction.kt` leaves out secret-named keys,
  place-named keys, coordinates, emails and values over 160 characters; JVM-tested in
  `DebugRedactionTest`) and this process's logcat with the same scrubbing, as one file through the
  share sheet (FileProvider `.debugreport`).

- [x] **Units & formats, Backup & restore** (1.1.0, `units-backup`): Look › Units & formats
  (`time_format`: phone / 12 / 24, `temperature_unit`: phone / c / f, both in `fold_feed`;
  `feed/Units.kt`, JVM-tested in `UnitsTest`): "Phone" follows `DateFormat.is24HourFormat` and
  androidx `LocalePreferences.getTemperatureUnit()` (Android 14+ regional preference, else the
  locale's). Times use `getBestDateTimePattern(locale, "Hm" / "hm")`; temperatures are converted
  from the Celsius the strip stores. About › **Backup & restore** (new page `BACKUP`): a versioned
  JSON file (`feed/Backup.kt`, schema version 1, JVM-tested in `BackupTest`) written and read
  through the Storage Access Framework (`CreateDocument` / `OpenDocument`, `feed/BackupIo.kt`).
  Only whitelisted settings are carried, each typed (`Backup.SETTINGS`; a test checks none is
  secret- or place-named); topics and publications (`sources`), football teams, and saved stories
  either in full or as links only (`backup_saved_content`). Import parses first and shows a
  preview (counts, when and by which version it was made); Restore replaces settings, sources and
  teams and adds the saved stories; a built-in source newer than the backup is kept (switched as on
  an existing install). A newer schema is refused; unknown or mistyped keys are skipped.

- [x] **Share to Feed** (1.1.0, `share-to-feed`): `share/ShareToFeedActivity` takes
  `ACTION_SEND` `text/plain` (label "Save to Feed", translucent `Theme.App.Share`, its own task,
  excluded from recents). The first http(s) link in `EXTRA_TEXT` (else the subject) and a title
  (the subject, else the text around the link, else the host) come from `feed/ShareLink.kt`
  (JVM-tested in `ShareLinkTest`). The bottom sheet offers **Save story** (`FeedStore.saveShared`:
  a `SavedStory` with the link as id; deduped by id or link) and **Add publication**:
  `share/ShareFeeds` tries the link as a feed, then the feeds its page announces
  (`<link rel="alternate" type="application/rss+xml|atom+xml">`), then the site's home page's,
  validating each like Publications › Add by link; a feed already followed is shown as such.
  `ACTION_VIEW` isn't handled (not needed).

- [x] **Muted words** (1.1.0, `mute-words`): Your feed › Muted words (new page
  `MUTED_WORDS`, key `muted_words` in `fold_feed`, carried by Backup). `feed/MuteWords.kt`
  (JVM-tested in `MuteWordsTest`): case-insensitive whole-word matching (no letter or digit either
  side; inner spaces match any whitespace; special characters literal), per-word expiry (1 day,
  1 week, forever; entries that ended over a day ago are pruned), title suggestions for the story
  menu. `FeedRepository.rerank` drops matching stories before ranking, and a card already on
  screen goes when its lead matches (`visible`); a change to the list re-ranks at once. A story's
  menu gains **Mute words…** (`Reaction.MUTE_WORDS` → `FeedHost.openMuteWords(title)` →
  `FeedSettingsActivity.muteWordsIntent`, deep-linked so back returns to the feed): the page
  offers the title's names (runs of capitalised words: "House of the Dragon", "Max Verstappen") as
  chips and pre-fills the first.

- [x] **Match reports** (`match-reports`): Your feed › Match reports: only teams you follow
  (`match_reports_followed_only` in `fold_feed`, on by default, carried by Backup, in settings
  search as `MATCH_REPORTS`). `feed/MatchReports.kt` (JVM-tested in `MatchReportsTest` with real
  headlines and negatives: elections, "24-7", cricket, rugby, tennis, NFL/NHL, darts, formations,
  injury ranges, previews) detects football match reports in a football setting and matches their
  teams loosely against the teams you follow (football pill teams, followed topics, followed or
  strongly liked interests). `FeedRepository.rerank` drops a ranked card only when all of its stories
  are hidden reports (Top stories card: those headlines only), `visible` does the same for a held
  list; hidden stories never reach the screen, so no learning signal. Diagnostics: "match reports
  hidden (last ranking)". See docs/SETTINGS.md, "Match reports".

- [x] **OPML** (1.1.0, `opml`): Publications gains an OPML group: Import OPML (SAF
  `OpenDocument`) and Export OPML (`CreateDocument`, `enhanced-feed-publications-<date>.opml`).
  `feed/Opml.kt` (no XML parser, JVM-tested in `OpmlTest`): OPML 2.0 export of the switched-on
  RSS/Atom publications (`text`, `title`, `xmlUrl`, `htmlUrl`, `category` = topic; Google News
  topics aren't feeds a reader can use, so they're left out); import reads every outline with an
  http(s) `xmlUrl` at any depth (a parent folder's name becomes the topic) and dedupes by a
  normalised URL key (scheme, `www.` and a trailing slash ignored) against the publications,
  switched on or off, and within the file. The preview lists the new feeds (first 8, then "and N
  more"), how many are already there and how many have no feed link; Add adds them switched on
  (`FeedStore.addSources`). Feeds aren't fetched at import; one that never loads shows in the
  health check's "Sources keep failing".

- [x] **Reading accessibility** (1.1.0, `reading-a11y`): Look › Reading & touch gains Font
  (`reading_font`: Default / Atkinson Hyperlegible, regular and bold TTFs from the Braille Institute's
  release at github.com/googlefonts/atkinson-hyperlegible, unmodified, SIL OFL 1.1, licence in
  `licenses/OFL-AtkinsonHyperlegible.txt` and NOTICE), Line spacing (`line_spacing`: ×1 / ×1.2 /
  ×1.4) and High contrast (`high_contrast`). `feed/ReadingComfort.kt` `ReadingStyle` (size, font,
  spacing, contrast; pure, `ReadingStyleTest`) is one flow in `FeedStore.reading`; `StoryCard` takes
  it for the title and summary (line height never below the font size), and `rememberFeedPalette`
  takes high contrast (pure white/black text, secondary text and icons at full strength, opaque
  black/white cards and pills, 50% rim). All three keys are in `Backup.SETTINGS` and the settings
  search catalogue.

- [x] **Translate story** (1.1.0, `translate-story`; **replaced in January 2027** by the hand-off in
  "Translate without ML Kit" below, which removed everything ML Kit in this entry): Google ML Kit, free and on-device
  (`com.google.mlkit:translate` 17.0.3, dynamically downloaded models not tied to Play services;
  `com.google.mlkit:language-id` 17.0.6, bundled model). A story's menu identifies the title +
  summary (first 400 chars) on first open (`StoryTranslator.identify`, cached per story) and offers
  **Translate** when `StoryLanguage.offer` (base language differs from the app's locale, and ML Kit
  supports it). Translating replaces the card's title and summary in place (session state per
  cluster in `FeedContent`), with "Translating from French…" then "Translated from French · Show
  original" under the summary and "Show original" / "Show translation" in the menu. Models: Wi-Fi
  (or unmetered) only unless `translate_mobile_data`; a missing model on mobile data fails fast
  with a snackbar (Settings action); downloads time out after 3 min. Look › Reading & touch ›
  Remove downloaded languages (`RemoteModelManager`). ML Kit sends Google anonymous diagnostics
  (NOTICE); story text stays on the phone. The APK is now arm64-v8a only (`ndk.abiFilters`):
  `libtranslate_jni.so` is ~16 MB per ABI and stored uncompressed (minSdk 31), so four ABIs would
  have added ~60 MB. Pure logic in `feed/StoryLanguage.kt`
  (`StoryLanguageTest`).

- [x] **Regional editions** (1.1.0, `regional-editions`): `feed/Editions.kt` `Edition`
  (13: GB, IE, US, CA, AU, IN, DE, FR, ES, IT, BR, NL, PL; key, country, language, Google News
  `hl`/`gl`/`ceid`, each checked with curl). `FeedStore.edition` (`edition`): stored, else
  `Edition.LEGACY` (UK) on an install that already has `sources` (so an update changes nothing),
  else `Edition.fromLocale` (country + language, then language, then country, then UK). Built-in
  publications carry region tags (`FeedDefaults.PUBLICATIONS`: null = every edition, e.g. The Verge;
  BBC and Autocar UK; one national news feed per other edition, two for DE, every URL checked with
  curl); `FeedDefaults.sources(edition)` is the topics in that edition plus its publications, and
  `sources(UK)` is exactly the previous list (`EditionsTest`; since `film-tv-gaming` plus the switched-off Film & TV and Gaming built-ins). `known_defaults` now stores
  `FeedDefaults.ALL_IDS`, so another edition's built-in is never added as "new". Switching
  (`Edition.switch`, after a confirmation dialog) moves every Google News topic's URL, drops
  built-ins not available in the new edition, adds its built-ins as shipped, keeps user-added
  publications and choices on international built-ins. `edition` is in `Backup.SETTINGS`;
  restore merges with the restored edition's built-ins. New topics use the current edition.

- [x] **Translations** (1.1.0, `translations`): the UI in German, French, Spanish, Italian,
  Brazilian Portuguese, Dutch and Polish (`values-de`, `-fr`, `-es`, `-it`, `-pt-rBR`, `-nl`, `-pl`,
  one file per English source file). AI-written (no machine-translation service: written by the
  agent, then checked by a script that every string and plural exists, placeholders match the
  English per string, quotes are escaped and plurals have each locale's quantities: one/other for
  de and nl, one/many/other for fr, es, it and pt-BR, one/few/many/other for pl). Brand and product
  names stay English. `res/xml/locales_config.xml` + `android:localeConfig` list them for Android's
  per-app language screen, opened from Look › Language (Android 13+). Lint reports a missing
  translation as a warning (`MissingTranslation`), so a new English string doesn't fail anything;
  the English value shows until it is translated. Still English in code: the feed's "Updated …"
  ages (`timeAgo`: now / 5m / 2h / 3d) and the debug report's share-sheet subject and text.

- [x] **Film & TV and Gaming** (1.1.0, `film-tv-gaming`): `FeedDefaults.TOPICS_OFF`
  ("Film & TV", "Gaming": built-in Google News searches, every edition, shipped `enabled = false`
  so they are suggestions) and both in `PRESET_TOPICS` (Topics and the first-run setup's topic card).
  Built-in publications with topic `FILM_TV` / `GAMING`, all shipped off: international Collider,
  IGN · Movies (`feeds.feedburner.com/ign/movies-articles`; `feeds.ign.com` answers 403), Deadline,
  Variety, The Hollywood Reporter, Screen Rant, /Film, IGN · Games, VGC; UK-only Empire (Bauer's
  feed aggregator, the site has no own feed), BBC News · Entertainment & Arts, BBC Culture, The
  Guardian · Film (`/uk/film/rss`), Eurogamer. Each URL checked with curl and the app's user agent
  on 30 Dec 2026. Left out: Little White Lies (its feed redirects to itself), the Guardian's
  `/film/rss` (geo-redirect), Polygon / Kotaku / GamesRadar (feed URLs redirect, not checked
  further), PC Gamer (6 MB feed). An update adds them as before (`known_defaults`) and records their
  ids in `new_builtins` (`FeedStore.newBuiltIns`): Your feed › Topics and Publications mark them
  New, list new publications first and the Your feed summaries count them (`NewBuiltIns`, pure,
  `NewBuiltInsTest`); leaving that page clears the marks (`markBuiltInsSeen`). A new install or an
  edition switch marks nothing. Ranking unchanged: no per-source or per-topic cap applies to them
  (entity cap and no three in a row of one topic only), so they compete once switched on.
- [x] **Updates sheet** (`updates-sheet`, ported from Origami @ 619582e1: ChangesDialog.kt,
  GithubService.kt `compareCommits`, NightlyBuildsRepository `getCommitsSinceCurrentVersion`):
  About › Updates › Download and install opens `ui/settings/UpdatesSheet.kt`'s `UpdatesSheet` before downloading.
  `update/UpdateChanges.kt` (pure, `UpdateChangesTest`): range = installed sha (versionName) ...
  offered sha (asset `EnhancedFeed-main-<n>-<sha>.apk`); Stable: `v<installed>`...`v<offered>` (an installed
  nightly: its sha...tag); none for a local build. GitHub compare API unauthenticated, newest first,
  at most 30 (Origami's cap) plus "N earlier changes on GitHub"; since January 2027 one card per
  merged pull request, and release notes per stable release for a stable update (see "Readable
  Updates sheet" below). Ages in Origami's 8m/3h/2d units. `AppUpdater.changesFor`
  caches the latest range in memory and `cache/update_changes/<range>.json` (a range between two
  commits never changes), remembers a 403/429 until `x-ratelimit-reset` / `retry-after`, and falls
  back to the release notes (`UpdateChanges.releaseNotes`, the nightly's bullets without the build
  line and marker) with the reason: rate limit, offline, unknown commit, local build. Only fetched
  when the sheet opens (the daily check makes no compare call). Download, SHA-256 and signing checks
  unchanged. Strings `strings_update_changes.xml` (7 locales machine-translated).
- [x] **Google News pictures** (January 2027, nightly only, `gnews-pictures`): Google News topic
  stories (Top stories and its sections, `news.google.com/rss`) carry no picture and link to
  `news.google.com/rss/articles/<id>`. `feed/GoogleNewsLinks.kt` (pure, `GoogleNewsLinksTest`):
  `borrow` (run in `FeedRepository.rerank`, no network) gives a Google story without a picture the
  picture, width and link of a publisher-feed story with the same `headlineKey` (lower case, letters
  and digits, Google's " - Outlet" suffix dropped, at least 20 characters), ids unchanged;
  `articleId` / `oldStyleUrl` decode older ids (base64url protobuf 0x08 <type> 0x22 <varint> URL)
  locally; newer "AU_yqL…" ids go through `signature` (the article page's `data-n-a-ts` /
  `data-n-a-sg`), `batchBody` (batchexecute `Fbv4je` `garturlreq`, as news.google.com's web page)
  and `parseBatch` (`garturlres`). `LinkCache` keeps publisher URLs per id (800 newest) and failed
  ids for 2 h, on disk in `cache/fold_feed_gnews_links_v1.json`. `FeedImages` runs the lookup only
  from `prefetch` (the cards about to show, off the main thread, never holding the list back beyond
  the usual reveal timeout), one at a time, 1.5 s apart, 30 an hour, paused 6 h after a 429 / 403 /
  sorry page; Google requests carry consent cookies so the EU/UK consent page doesn't stand in for
  the article (a consent page still reached counts as a failure). Then the normal og:image lookup on
  the publisher URL. `FeedImages.shareLink` (now also used to open stories from the overlay and
  FeedActivity) and `faviconSite` (the feed's `<source url>`, else the resolved article's origin)
  use the cached publisher URL. A failure leaves the text card. No new strings. Shipped in 1.1.1.
- [x] **Picture regression fix, duplicates, pictures diagnostics** (January 2027, nightly only,
  `pictures-fix`). Root cause of 1.1.1's bare cards: `FeedImages.resolve` took the shared `gate`
  (4 permits) before the Google lookup, and the lookup then queued on a lock and slept 1.5 s
  between calls while holding the permit, then read a ~600 KB article page and a batchexecute call.
  With Google News stories ahead, all four permits sat in that queue, so RSS og:image lookups waited
  past the card reveal timeout (1.5 s) and the cards were laid out as text for the session (the
  layout is fixed the first time a card shows). Stories whose feed had a picture were unaffected.
  On top, a refusal (429 / sorry page; a user's debug log showed Google answering 429 to the news feeds
  themselves) paused lookups for 6 h silently: `mayFind` then returned false, prefetch settled the
  cards as text and nothing was logged. Fix: Google lookups run in their own lane
  (`FeedImages.resolveGoogle`: a coroutine `Mutex`, `delay` for the 1.5 s gap, at most 2 waiting
  beyond the running one, 30 an hour) and the gate is taken only for the publisher page; refusals
  pause 15 min doubling to 6 h while they continue; `LinkCache` failures back off 15 min doubling to
  12 h (`PictureHealth.Backoff`, v2 JSON in the same file, v1 failures dropped on load so they are
  retried); a story whose publisher page couldn't be read (exception, not "no og:image") backs off
  10 min doubling to 6 h in memory instead of being cached as "no picture" (that was final before,
  for RSS stories too); cache writes moved off the main thread. Verified from a datacenter server on
  1 Jan 2027: the gb Top stories RSS and a topic feed answer, the article page returns
  `data-n-a-ts` / `data-n-a-sg` near byte 611 000, publisher pages return og:image; batchexecute
  answers those servers with Google's 429 "sorry" page, so the decode itself is unverified off-phone.
  **Duplicates**: `StoryDedupe.cards` (pure, `StoryDedupeTest`) runs after `FeedRanker.rank` in
  `FeedRepository.rerank`: a story whose article key (host without www/m/amp, path without trailing
  slash / amp, no query; the resolved publisher URL for Google News via `FeedImages.knownArticle`)
  or `GoogleNewsLinks.headlineKey` appeared on an earlier card is dropped, within a card only the
  same article or the same headline from the same outlet, a card's lead replaced by its next story,
  an emptied card removed; the Top stories card is checked last and dropped below `CARD_MIN`.
  **Diagnostics**: `PictureHealth` (pure, `PictureHealthTest`) keeps counters per build in
  `files/feed_picture_stats_v1.json`: Google lookups ok / cached / decoded locally / failed /
  refused, skips by reason (paused, hourly cap, backoff, queue full; a prefetch that never starts a
  lookup counts its reason once per story), publisher pages found / none / error, Google News feeds
  refused (`GlanceNet.onRefused`, 429/403 on news.google.com), last error with time (hosts only).
  `FeedDiagnostics.statusText` adds five "pictures" lines after the stories line, with the cards'
  coverage (`FeedImages.noteShown`: leads with a picture / without / still looking, Google leads,
  borrowed by headline) and the lane (paused until, calls in the last hour, queued, links known,
  backing off). No new strings.
- [x] **Pictures queue, publisher refusals, nightly version, ML Kit keep rules** (January 2027,
  nightly only, `pictures-queue`). A nightly 193 report showed Google decoding working on the phone
  (9 ok, none failed or refused) but 67 lookups skipped as "queue full": with only 2 allowed to wait,
  every other Google story's prefetch settled as text for the session. Now the lane is a
  `LookupQueue` (pure, `LookupQueueTest`) of up to 24 stories served by one worker coroutine
  (`FeedImages.drainGnews`), nearest the screen first: FeedScreen passes each card's position and
  the visible range (`noteViewport`), a card on screen asks with `ON_SCREEN`, a story scrolled past
  is dropped at its turn, a full queue pushes out its farthest story. A story the lane skips (queue
  full, scrolled past, paused, hourly cap) is kept in `later` and prefetch asks for it again once
  the lane has room (the worker bumps `settledCount` after each lookup; a timer bumps it when a
  pause or cap ends). The hourly cap went from 30 to 60 (still 1.5 s apart, refusals still pause).
  A picture that arrives after its card was laid out as text is used the next time that card is laid
  out while off screen (`promote`, `cardShown`/`cardHidden`), never in view, so nothing jumps.
  Publisher pages: requests send a current mobile Chrome User-Agent plus browser Accept,
  Accept-Language, Upgrade-Insecure-Requests and Sec-Fetch headers; when a page still fails and the
  publisher is known to `PublisherFeeds` (pure, `PublisherFeedsTest`; Sky News's feeds.skynews.com
  sections), the picture comes from its RSS feed, matched by link then headline, each feed fetched at
  most every 20 min. From a datacenter server on 1 Jan 2027, news.sky.com answered 403 (Akamai) to
  every header set tried, so the headers fix is unverified for Sky while its feeds answered with a
  1920x1080 picture per story; www.mancity.com article pages answered 200 with og:image to the app's
  headers and 403 only to curl's default User-Agent, so the phone's 403 there is not reproducible
  off-phone. Diagnostics gain a "pictures queued for later" line (count, when the lane opens) and
  "from the publisher's feed after a refusal"; `Skip.SCROLLED_PAST` added. **Nightly version**:
  nightly, pull request and local builds are now `<appVersion>-<sha>` with `appVersion` in
  gradle.properties (1.1.1; bump it with each stable tag), instead of a hard-coded 1.0.0; the
  updater only reads the sha after the last "-". **ML Kit**: R8 had removed the no-arg constructors
  of ML Kit's `ComponentRegistrar` classes (confirmed in the nightly 193 APK's dex), so language id
  and Translate failed to register in release builds; proguard-rules.pro now keeps them (removed
  again with ML Kit, see "Translate without ML Kit").
- [x] **Google News pictures in bulk, Sky fallback matching, late pictures grow in** (January 2027,
  nightly only, `pictures-bulk`). A nightly 195 report ~20 min after install: 150 cards, 64 still
  looking; 94 Google News leads, 20 with a picture; Google lookups ok 37 but 340 skipped as "queue
  full", 38/60 of the hourly cap used: one decode at a time, 1.5 s apart, 60 an hour, can never keep
  up with ~90 Google leads. Now each Google News feed's web page (`GoogleNewsPages.pageUrl`: the RSS
  path without `/rss`, `/rss?` to `/topstories`) is read once per 30 min, 3 s apart, at most 30 pages
  an hour, only for feeds whose cards on screen still lack a picture (most such cards first), with
  the consent cookies and an HTML Accept, reading stopped early once every wanted story id is on the
  page (pages are 3-4 MB of HTML, about 0.5 MB gzipped). `GoogleNewsPages.parse` (pure,
  `GoogleNewsPagesTest` against `test/resources/gnews/topic-page.html`, a cut-down page with made-up
  stories) splits the page at `<article` (or at the `jsname="hXwDdf"` story links when there are no
  article tags) and takes from each block the `./read/<id>` (same id as the feed's
  `/rss/articles/<id>`), the first big-enough `/api/attachments/…` or `googleusercontent.com`
  picture (favicons, avatars under 60 px left out) resized to 720 px wide keeping its shape, the
  headline (`headlineKey`) and the publisher URL packed in the link's `jslog` ("5:<base64>", the
  URL last). `FeedImages` keeps thumbnails by id and by headline (`googleThumb`, on disk in
  `fold_feed_gnews_thumbs_v1.json`, 1500 max) and adds the publisher URLs to the link cache, so those
  stories open, share and show favicons without a batchexecute lookup. A Google story whose feed's
  page is still to be read waits for it (up to 90 s, `Skip.WAITING_FOR_PAGE`); the per-story lane
  stays as the fallback for stories the pages missed, skips a story whose thumbnail arrived while it
  waited, and a page refusal pauses every Google request with the lane's backoff (`noteRefused`).
  Not verified live: news.google.com (and web.archive.org) answered 429 / the "sorry" page to the
  build sandbox, so the markup comes from public scrapers' selectors (`article`, `./read/`,
  `img[src*="/api/attachments/"]`, `jsname="hXwDdf"`, jslog "5:") and the parser is tolerant of order
  and class names. **Sky fallback**: the 195 report had 12 page errors (last news.sky.com 403) and
  0 feed fallbacks. feeds.skynews.com answered 200 from the sandbox, but each section feed holds only
  ~10 stories, and Google News headlines differ from Sky's own ("Donald Trump reignites…" against
  "Trump reignites…"): of 9 Sky stories on Google's UK headlines page that day, 2 matched by exact
  headline, 4 more only by similar wording, 3 were not in any section feed. `PublisherFeeds.match`
  now also matches by site plus trailing story number ("…-13629038") and by headlines sharing 75% of
  their words (at least five each); a feed that failed is re-asked after a minute, not 20; and a
  refused Google story takes its Google page thumbnail first. Diagnostics: the publisher line adds
  feeds read / unreadable / no matching story, and a new "pictures Google pages" line (fetched,
  refused, failed, thumbnails found, matched to stories on screen, publisher links learned, pages in
  the last hour, still to read). **Late pictures**: `FeedImages.arrivals` bumps whenever a picture
  turns up (a page, a lookup); a text card on screen picks it up (`rememberStoryImage`) and, when its
  top is at or below the top of the list's content (`offset.y >= 0`), grows into the picture layout
  with a 260 ms `animateContentSize` (`growLayout` keeps that shape); a card at or above the top keeps
  the old rule and takes it the next time it is laid out off screen.
  **After-update sheet**: after nightly 193 -> 195 the old release-notes sheet (`WhatsNewSheet`,
  with a stale stable release's notes) opened instead of the Origami-style Updates sheet.
  `AfterUpdate.decide` (pure, `FirstRunTest`) now picks one sheet per update: `CHANGES` for a
  nightly/main build, `NOTES` only for a stable build whose version's notes weren't shown
  (`whats_new_notes_version`), `NONE` otherwise. `SetupPrefs.takeAfterUpdate` marks the build seen
  (number, commit in `whats_new_last_seen_sha`, stable version) whatever shows. `InstalledUpdatesSheet`
  reuses the Updates sheet layout (`ChangesSheet`, Close only) with `AppUpdater.changesSinceSeen`:
  GitHub compare from the last seen build's commit to the installed one; an install from before the
  commit was kept finds it from build.yml's successful main push runs (`UpdateChanges.shaForBuild`,
  build = run number + 100, else the newest main build before it; `UpdateChangesTest`), falling back
  to the installed build's notes inside the same sheet.
- [x] **Google lane in batches, page path off by default, picture source test, publisher UA fallback,
  Bing option** (January 2027, nightly only, `pictures-lanes`). A nightly 198 report ~1 min after
  install: 150 cards, 74 without a picture; Google pages fetched 0, refused 1, and that single page
  refusal paused the whole Google lane for 15 min (per-story lookups ok 0, 39 skipped "Google
  refusing (paused)"), while on 195 the per-story lane had worked from the phone and the RSS feeds
  were never refused. From the sandbox on 1 Jan 2027 every Google News web page (`/topstories`,
  `/topics/…`, `/home`, `/search`, `/articles/<id>`) answered 302 to `www.google.com/sorry/index`
  (429) whatever the headers, while `/rss` and `/rss/articles/<id>` answered 200: Google treats the
  web pages as browser-only, which is almost certainly the phone's refusal too (github.com/
  mohamidi74/gnews-decoder reports the same for `/search`, `/articles` and `/read`). Changes:
  **Lanes** (`PictureSources.Lanes`, pure, `PictureSourcesTest`): the per-story lane and the page
  path back off on their own; a page refusal (sorry page, 429, 403, or the consent page again after
  a retry with the edition's hl/gl/ceid, `GoogleNewsPages.withParams`) turns the page path off for
  the session, never pauses per-story lookups, and `PageRound.abort` releases every story waiting
  for a page at once (no 90 s wait). The page path is **off by default** behind a setting.
  **Refusal detail**: `FeedImages.http` reads what came back instead of the page
  (`PictureSources.Refusal`: status, final host and path after redirects, size, first 80 characters
  of `<title>` with any query cut) into the diagnostics for Google (publishers: status only, no
  article path). **Batched Google lane**, the method gnews-decoder measured live (50 of 50 with 50
  signature GETs and one decode call, Sep 2026) and SSujitX/google-news-url-decoder documents:
  `drainGnews` takes up to 16 waiting stories a round (nearest the screen first), fetches their
  `/rss/articles/<id>?<edition params>` signatures (`data-n-a-ts`, `data-n-a-sg`; both sit ~600 KB
  into the ~610 KB page, so reading stops a little after `data-n-a-sg=`) 3 at a time, then makes
  ONE batchexecute call for all of them (`GoogleNewsLinks.batchEntry` / `batchRequestMany`: one
  outer array holding one array of every entry, each with its own seq, the edition's ceid; rows
  matched back by seq in `parseBatchMany`, since Google can reorder and `[[e1],[e2]]` gets only the
  first answered). Rounds are at least 10 s apart while cards wait; a refusal pauses the lane 15
  min doubling to 6 h; the 1.5 s spacing and 60/h cap are gone (a 600 signature GETs/h safety cap
  remains); decoded URLs are cached per id as before, never the signatures (they change each
  fetch). From the sandbox the signature GETs worked (12 of 12 in 0.6 s with the consent cookie)
  but batchexecute itself answered 302 to the sorry page, even for one entry, so the batch is
  unit tested but not verified live; the test below checks it from the phone. **Publisher pages**:
  a 403 to Chrome's headers is asked once more with the pre-195 app User-Agent
  (`PictureSources.PublisherUa`, remembered per host, session only). From the sandbox
  androidauthority.com (Cloudflare) and news.sky.com (Akamai) answered 403 to both User-Agents and
  to link-preview bots, theguardian.com 403 to both browser UAs, mancity.com, bbc.co.uk and
  theverge.com 200 to both: the datacenter IP is blocked, so which UA the phone needs is for the
  test to show. **Bing News** (`PictureSources.Bing`, off by default): the RSS search
  `bing.com/news/search?q=<headline>&format=rss&mkt=<edition>` answers RSS only to a plain
  client User-Agent ("EnhancedFeed/1.1"; a browser's or anything naming Android gets the HTML page);
  the best headline match (same key, else 55% shared words, same outlet counts a little) gives
  `<News:Image>` as https with `&w=800` and the publisher URL from the apiclick link's `url=`; its
  own 1.5 s spacing, 120/h cap and 30 min pause on 429/403/HTML. Used for a Google story before
  its Google lookup and for a publisher story after its page and feed fallback failed. **Test
  picture sources** (then Settings › About & troubleshooting › Picture sources; since `picture-sources-debug`
  About › Developer options › Picture sources): picks up to 8 current
  stories without a picture (half Google leads, half publisher-direct when there are enough), tries
  each method once, 2.5 s apart: (a) one story per batchexecute call, (g) all Google stories in one
  batch, (b) one Google News page, (c)/(d) the publisher's og:image with Chrome headers and with the
  old app UA, (e) the publisher's own RSS, (f) Bing; a table per method (ok count, average time,
  commonest errors) and per story, labelled by kind and host only, shown in a dialog with Copy and
  added to Copy feed diagnostics (`files/feed_picture_source_test_v1.txt`). **Stale text cards**:
  cards remembered their shape per story for as long as they stayed composed, so one at the top when
  its picture arrived stayed text across reopen and refresh. `FeedImages.layoutEpoch` (bumped by
  `forgetLayouts` and by `reapplyPictures`, called on opening the feed and on pull to refresh) keys
  the card's remembered shape, and `reapplyPictures` clears the text shape of cards whose picture
  has since arrived. Diagnostics add a "pictures sources" line (page path state and why, Bing, the
  lane's batches) and "answered the old app UA after refusing Chrome's" on the publisher line.
  **F1 result pip**: on 1 Jan 2027 `api.jolpi.ca/ergast/f1/2027/last/results.json` answered 404
  (no 2027 races yet) and `GlanceNet.get` throws with nothing cached, so `FeedStrip.f1` never asked
  2026. Each season's fetch is now caught (404, unreachable = no data) and the next season asked;
  the pick is pure (`F1Results.pick`, `F1ResultsTest`): the newest season with a race decides, and
  its result shows for at most 7 days after the race (`F1Results.SHOW_FOR_MS`, every race, the
  finale included), then nothing until a session countdown applies. The schedule fetch failing no
  longer skips the result either.
- [x] **Picture sources from nightly 200's phone test** (January 2027, nightly only,
  `picture-sources-pick`). The test on the phone (nightly 200): (a) per-story decode 4/4, avg
  209 ms; (b) Google News web page 0/4, HTTP 429 google.com/sorry every time; (c) publisher
  og:image with Chrome headers 7/8, avg 323 ms; (d) with the old app UA 7/8, avg 240 ms (the same
  site refused both with 403); (e) publisher RSS 0/8 (no known feed for those sites); (f) Bing 4/8
  (the four publisher-direct stories; all four Google leads "no close headline"); (g) batched
  decode 4/4, avg 95 ms. Changes: **(g) stays** the Google lane. **The Google News web page path
  is removed** (`GoogleNewsPages`, its test and fixture, `PageRound`, the page half of
  `PictureSources.Lanes`, the setting, the thumbnails cache, which is deleted on load, the
  `WAITING_FOR_PAGE` skip, the "pictures Google pages" diagnostics line and test row (b)); the old
  `google_pages` preference is cleared on load. **Publisher pages** (`PictureSources.PublisherUa`):
  the old app UA first, Chrome's headers the retry on 403, whichever answered remembered per host.
  **Bing News on by default, last resort only**: `FeedImages.resolve` asks it when the publisher's
  page was refused (after the other UA and, for Sky, `PublisherFeeds`) or read with no og:image;
  never before a Google lookup any more. Matching (`PictureSources.Bing`, pure, `PictureSourcesTest`):
  the query is the headline without Google's " - Publisher" ending and a short " | Outlet" before it
  (`stripOutlet`; nightly 200 searched the whole Google headline); `words` makes curly quotes and
  dashes plain, drops a possessive "'s", punctuation, single letters and a few small words; an item
  is close when it shares at least 60% of the story's words and at least 3 words; of the close ones
  an item from the story's publisher comes first (`sameOutlet`: the same site name in its article's
  host, `siteName` giving "bbc" for bbc.co.uk and bbc.com, or the same source name with Bing's
  " on MSN" dropped), then the largest overlap. With no close item, one more search adds
  `site:<publisher host>` (`siteQuery`; the host is the resolved article's, else the story's site),
  and with still none, a last one with the headline exactly as the feed gave it (live, the stripped
  Guardian headline found only the Guardian's own item without a picture, while the full Google
  headline found a syndicated copy with one), each 1.5 s after the one before; every search counts
  toward the 120/h cap. The test's row (f) says whether the hit came from the story's publisher and
  which search found it. Live check from the sandbox on 1 Jan 2027
  (Google News GB top stories RSS, the Bing RSS search with the app's User-Agent): see the PR.
- [x] **Picture sources moved to Developer options** (January 2027, nightly only,
  `picture-sources-debug`). The picture source test and the Bing News switch are for working on the
  app, not for everyday use, so they left About & troubleshooting for a new hidden page, About ›
  **Developer options** (`SettingsRoute.DEVELOPER`, `DeveloperSettings`). Enhanced Feed had no
  debug page before; like Android's build number, tapping About › Version seven times (each within
  1.5 s, `VersionTaps`, `VersionTapsTest`) shows it as a row in Troubleshooting (`DeveloperOptions`,
  `developer_options` preferences, off by default, on the phone only), and its Show developer
  options switch hides it again. While hidden its rows (`PICTURE_SOURCE_TEST`, `BING_PICTURES`,
  `DEVELOPER_OPTIONS`) are left out of settings search. Bing stays on by default (`bing` in
  `fold_feed_pictures`, unchanged). The test's table is still added to Copy feed diagnostics and the
  debug logs only once a test has been run (`files/feed_picture_source_test_v1.txt`); with no test
  there is no table, just the "pictures sources" status line.
- [x] **Translate without ML Kit** (January 2027, nightly only, `drop-mlkit-translate`). ML Kit made
  the APK four times its 1.0.0 size: nightly 204 was 24.5 MB, of which `libtranslate_jni.so`
  (15.6 MB), `liblanguage_id_l2c_jni.so` (1.0 MB) and `assets/tflite_langid.tflite.jpg` (0.3 MB)
  came from `com.google.mlkit:translate` 17.0.3 and `language-id` 17.0.6 (1.0.0 was 6.1 MB). Both
  dependencies are gone, with `StoryTranslator`, the ML Kit R8 keep rules, the card's in-place
  translation (Translating… / Show original) and Look › Reading & touch's Download languages on
  mobile data (`translate_mobile_data`) and Remove downloaded languages, their strings in every
  language and their settings-search entries and backup key. **Translate** stays in a story's menu
  as a hand-off that adds nothing to the APK (`ui/StoryTranslate.kt`): the headline and summary go
  to the phone's translation app by `Intent.ACTION_TRANSLATE`; failing that, by
  `ACTION_PROCESS_TEXT` to a translation app that offers it (Google Translate, Microsoft Translator,
  DeepL, Papago, Yandex, or a text action labelled Translate); failing that, the article (the
  publisher's link when known, `FeedImages.shareLink`) opens through Google Translate's web page,
  `https://translate.google.com/translate?sl=auto&tl=<app language>&u=<url>`, in the browser. The
  manifest's `<queries>` declares the two intents so the app can see those apps. **When it's
  offered**: with no language identification, a story's language is what its feed declares, read at
  fetch time (`StoryLanguage.feedLanguage`, stored as `FeedItem.language`, JSON `lang`): a Google
  News feed's `hl` (else its `ceid`), so every regional edition gives its own language, else an RSS
  `<language>` / `dc:language` or Atom `xml:lang` (`FeedParser.Parsed.language`). The menu item
  shows when that base language differs from the app's (`StoryLanguage.offer`); a feed that
  declares nothing never offers it, and stories cached before the update gain a language on the next
  refresh. Regional editions never used ML Kit (grep: nothing else did). **Clean-up**: on the first
  launch after the update, `LegacyTranslateCleanup` (once, off the main thread, from
  `EnhancedFeedApp`) removes the `translate_mobile_data` key and, with plain file deletes, every
  `com.google.mlkit.*` entry in `no_backup/` and `files/` (the downloaded models,
  `com.google.mlkit.translate.models`, about 30 MB a language, plus ML Kit's install id and config)
  and any `com.google.mlkit.*` shared preferences; anything missed is still private app data that
  goes with the app. The APK stays arm64-v8a only; only two small AndroidX native libraries remain.
  `StoryLanguageTest` covers the feed-language rules, the hand-off text and the web URL.

- [x] **Readable Updates sheet, edge-to-edge strip, tools in Developer options** (January 2027,
  nightly only, `updates-readable-pills`). **Updates sheet** (`UpdateChanges`, pure,
  `UpdateChangesTest`; app-side only, no CI change): it listed every raw commit, so each pull request
  showed twice (its branch commits, then "Merge pull request #54 from …/release-1.1.1"). Now a
  **nightly** lists one card per merged pull request: `parseCompare` walks main's first-parent line
  from the newest commit in the compare answer (GitHub gives `parents`), so the branch commits a
  merge brought in are hidden; a "Merge pull request #N from owner/branch" commit becomes a card
  titled with the pull request's title (the merge message's first body line, else the branch name)
  and "#N • sha7 • age", tapping to the pull request; release bumps ("Release x.y.z", as a PR or a
  commit) are hidden; a commit made straight on main shows its first line ("by author • sha7 •
  age"), a squash title's "(#N)" becoming its number. A range of only a release bump says "Nothing to
  list" instead of the fallback. A **stable** update (the offered build is a `v*` release, or a stable
  install after an update) lists each stable release after the installed build up to the offered
  one, newest first (`releasesBetween`: GitHub's releases list, pre-releases, drafts and releases
  without a build marker left out, picked by the marker's build number), with its notes cleaned by
  `noteBlocks` (the leading "Enhanced Feed X." line, HTML comments such as the build marker and CI's
  "Build N from sha" line removed; headings, bullets with their wrapped lines joined, paragraphs;
  "No notes" and headings left empty dropped) and drawn as simple markdown (`spans`: `**bold**`,
  links as their text, `code` as plain text; `ReleaseNotesText` in `UpdatesSheet.kt`), tapping to
  the release page. The What's new sheet (after a stable update, About › Updates › What's new) draws
  its notes the same way, so bullets are no longer cut at their first line. The fallback (rate
  limit, offline, unknown commit, local build) keeps its reason line and now joins wrapped bullets
  and shows bold. `AppUpdater.cachedGet` caches either answer in memory and on disk as before
  (compare by range, releases by `releases_<from>_<to>`). **Strip pills**: the pill row sat inside
  the grid's side padding, so a long second pill ("Rain at …") ended in a flat cut 16-24 dp before
  the screen edge. `PillRow` now widens itself past the padding (`Modifier.bleed`: the page margin
  plus any system inset on each side, placed relative so right-to-left mirrors) and pads its content
  by the same amounts: the first pill lines up with the cards and the rest scroll off the real
  screen edge, in one lane, the wide two-lane layout (the strip spans both lanes) and the -1 overlay
  window (the same `FeedScreen`). Pill text never wraps (`softWrap = false`, measured unbounded), so
  a pill always sizes to its whole text. **Developer options**: Motion log and Copy feed diagnostics
  moved from About & troubleshooting › Troubleshooting to Developer options › Troubleshooting (and
  out of search while the page is hidden); Troubleshooting keeps Share debug logs with the report
  note, plus the Developer options row once unlocked. **Show developer options** is now the first
  row of the page; turning it off (`DeveloperOptions.hide`) hides the page, turns the motion log off
  (as Enhanced Glance does), starts the seven version taps again (`VersionTaps.reset`, one count for
  the app) and returns to About & troubleshooting (`SettingsStack.upTo`: down the stack when About is
  below, else About with home above it, e.g. when opened from search; `SettingsCatalogTest`,
  `VersionTapsTest`).

- [x] **Updates sheet rises once** (January 2027, nightly only, `fix/updates-sheet-rise`; app-side
  only). The sheet opened with a spinner row ("Loading the changes…") and grew when the list arrived
  about 0.3 s later, so the `ModalBottomSheet` (already `skipPartiallyExpanded`) re-anchored mid-rise:
  a jerky double swipe-up with an overshoot. Now its content is fetched before it opens and never
  changes after: `AppUpdater.changesForSheet` / `changesSinceSeenForSheet` run `changesFor` /
  `changesSinceSeen` in the updater's own scope (`withinSheetWait`, `async` + `withTimeoutOrNull`,
  since a blocking request isn't cancelled by a timeout) for at most `UpdateChanges.SHEET_WAIT_MS`
  (3 s), else open with the release notes and `Why.SLOW` ("GitHub is slow to list the changes right
  now…", `update_changes_slow`); the late answer still lands in the memory and disk cache, so the
  next open is instant. Download and install shows "Checking what's new…" (`update_changes_loading`,
  reworded) with a small spinner and is disabled meanwhile; `UpdatesSheet` / `InstalledUpdatesSheet`
  take the result and have no loading state. What's new (`loadWhatsNewNotes`, the row shows the same
  progress) and the after-update sheets (`WhatsNewAfterUpdate` composes nothing until loaded) work
  the same way. Strings in all 8 languages (7 machine-translated). Enhanced Glance gets the same fix.

- [x] **Top strip swipes cleanly** (January 2027, nightly only, `fix/strip-pill-row`; from a phone
  screen recording of the pills being swiped). **The page moved**: a pill swipe also scrolled the
  feed by up to about 20 px. The pill row's fling hands its leftover to the story list
  as a nested fling with no vertical velocity, and `FeedFlingBehavior` swapped that zero for the
  panel's own release velocity (meant for fold/unfold, where Compose's velocity can come out wrong),
  which was the finger's small vertical drift. `FeedPanelView` now decides a gesture that starts on
  the row per axis, as Compose decides between the row and the list (`PanelGesture.decide`: the row
  claims once the horizontal movement reaches the touch slop, the list once the vertical one does,
  the row first when both do), and a pill swipe (`STRIP_SWIPE`) keeps no release velocity, so the
  list never moves; a vertical drag started on the row is an ordinary scroll. That page move was also
  what went dark as the row reached its end: any scroll off the top fades in the status-bar band (a
  near-solid scrim from the status bar to 20 dp below it), so the top of the screen darkened on each
  swipe; with the page still, it no longer appears. **The pills changed
  shade**: their see-through glass fill let the blurred wallpaper show through, and a pill sliding
  sideways passed its light and dark patches. Strip pills (and the Saved pill) now get one solid
  colour (`StripPillFill.steady`: the pill tint over the scrim over mid-grey, the palette's usual
  blurred-wallpaper case, so text contrast is unchanged); the liquid layers and the launcher's grain
  still draw over it. Cards and the header button keep their see-through glass. The row's
  end-of-row overscroll (the platform stretch and spring back) is left as it was. No new setting.
  `PanelGestureTest` (the gesture table, pill swipe keeps no velocity) and `StripPillFillTest`.

## CI: what builds (`ci/skip-non-app-builds`, 2 Jan 2027)
`.github/workflows/build.yml` runs on every pull request and push to main (no `paths-ignore`, so
every pull request gets a green check), but a change that can't reach the app builds nothing. Its
first step, **What changed**, lists the changed files and picks a mode (shown in the run summary):

| Mode | When | Runs | Skips |
|---|---|---|---|
| full | any path not on the two allow-lists below: `src/main` of any module (even its `*.md`, which ship), the `core` submodule, `*.gradle*`, `gradle/`, `gradle.properties`, settings, `signing/`, proguard rules, the workflows, `tools/`, `licenses/`, anything new | unit tests, lint, signed APK, artifacts; on main the `feed-nightly` release | nothing |
| tests | only `*/src/test/**` and `*/src/androidTest/**`, maybe with docs | unit tests and their reports | lint (the app is unchanged), APK, signing, artifacts, nightly |
| docs | only `docs/**`, `*.md` outside `src/main`, `LICENSE`, `NOTICE`, `.github/ISSUE_TEMPLATE/**` | the check itself (seconds) | everything else |

- The non-build paths are an allow-list: a path not matched by it counts as app-affecting and builds in full. Widen the list in build.yml (What changed) and here together.
- A pull request compares its merge result with the base branch. A push to main compares with the
  commit the current `feed-nightly` APK was built from (the sha in its asset name), not with the
  previous push: a docs push that cancels a running app build (the workflow's concurrency group)
  still builds and publishes that app change, and a failed app build is retried by the next push.
  When that commit isn't found or isn't an ancestor, and for a manual run, it builds in full.
- A skipped run publishes nothing, so `feed-nightly`, its notes and the in-app updater (which reads that
  release) stay exactly as they were. Build numbers are still the run number + 100: a skipped run
  uses up its number, so nightly numbers can jump but only ever go up. The next full build's notes
  still list every pull request merged since the previous nightly, docs ones included.
- `release.yml` is unaffected: it builds and signs the stable APK on the tagged commit itself (it
  doesn't reuse a nightly APK), with a build number above build.yml's latest run and `feed-nightly`, so a
  tag on a commit that never got a nightly works the same.

## Install / sideload
1. On the phone, open **Releases → v1.0.0** (or the latest release) and download
   `EnhancedFeed-1.0.0.apk`; for every build as it lands, use **feed-nightly** instead (or use
   Obtainium; the repo is public, no token needed).
2. Install it. Open "Enhanced Feed" to read on its own.
3. In a supporting launcher, pick Enhanced Feed as the feed provider (see the table above; in
   Lawnchair-style launchers: Settings → Home screen → Feed provider, with Home screen → Feed on).
4. Later builds: Settings › About › Updates (in-app updater: an Update channel, Stable by default
   (the latest non-pre-release `v*` release, compared by the versionCode in its notes' build line,
   never a downgrade) or Nightly (GitHub's public releases API for `feed-nightly`); Nightly compares the run number in versionCode and the sha in versionName with the asset name
   `EnhancedFeed-main-<run>-<sha>.apk`, downloads, verifies the SHA-256 digest and the signing
   certificate (`hasSigningCertificate`, or the pinned release cert), installs with a PackageInstaller
   session; daily JobScheduler check with a notification, switchable). Allow "Install unknown apps"
   for Enhanced Feed once. Code: `update/` (`UpdateVersion` is JVM-tested).

### Signature hash (for launcher whitelists)
Lawnchair's `FeedBridge` compares `android.content.pm.Signature.hashCode()` of the
provider's signing certificate, which is `java.util.Arrays.hashCode(byte[])` of the certificate's DER
encoding (start at 1, then `h = 31 * h + b` for each **signed** byte, in 32-bit arithmetic).

For the retired CI key (`ci.p12`, alias `feed`, password `enhancedfeed`; no longer in the repo since
December 2026, it is the Actions secret `FEED_CI_P12_B64`;
SHA-256 `53:43:1B:B1:CE:AC:F6:F2:89:47:B0:36:D0:DE:CF:AD:95:F7:4D:CD:8F:8D:8E:DD:9E:90:83:E9:EA:3B:99:25`):
**`0xa5fc8e14`** (signed int -1510175212). Computed with:

```sh
openssl pkcs12 -in ci.p12 -passin pass:enhancedfeed -nokeys -clcerts | openssl x509 -outform DER -out ci.der
python3 -c "import sys;h=1
for b in open('ci.der','rb').read(): h=(31*h+(b-256 if b>127 else b))&0xffffffff
print(hex(h))"
```

Cross-checked against a CI-built APK (PR #2, run 52519698769): the certificate in its v2 signing block
is byte-identical to this one and hashes to the same value.

The Kotlin whitelist stores it as a Long literal (`0xa5fc8e14`) and compares `toInt()`, like the
existing Google entry `0xe3ca78d8`.

**Key rotation (2026-12-30): builds are now signed by `feed-release-2` (`E0:F1:B0:4F…51:34:C7`, `Signature.hashCode()` `0xbdd3a223`, v3 only, lineage ci → feed-release → feed-release-2; see [signing/README.md](../signing/README.md)).** Earlier: **Key rotation (2026-12-29).** Builds now carry an APK Signature Scheme v3 rotation from `ci.p12` to
the private `feed-release` key (SHA-256
`51:D5:68:8B:77:5C:21:3A:6A:B4:F8:75:9C:80:15:FF:06:1B:33:5D:0A:40:2D:0E:F3:9A:F7:4C:33:70:A1:8C`,
`Signature.hashCode()` **`0x25353b74`**); see [signing/README.md](../signing/README.md). `FeedBridge`
checks `signingCertificateHistory` on Android 9+, which still contains the old certificate, so
`0xa5fc8e14` keeps matching, but the old key is public. Launchers should trust the new certificate,
preferably with `PackageManager.hasSigningCertificate(pkg, sha256, CERT_INPUT_SHA256)`.

Builds are signed by CI (keystores from Actions secrets, see `signing/README.md`: v2 with the retired
CI key, v3 with `feed-release`), so updates
install over each other.
