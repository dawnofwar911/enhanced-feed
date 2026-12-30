# Settings

Enhanced Feed's settings follow Origami's settings design (its Compose preference components,
`lawnchair/ui/preferences/components`): a large collapsing title (pinned and small on expanded
screens), rows joined into rounded cards with Material's segmented gap, a primary-coloured heading
above each card and an optional description below it, a home page of categories with a 24 dp icon
and a summary of current values, list choices in a bottom sheet of radio rows, the pill search bar,
shared-axis X transitions and predictive back (see Motion). On an expanded screen (the unfolded inner screen of a
Fold: 840 dp wide and 480 dp tall or more) the home page stays on the left at 420 dp, as Origami's
two panes do, with the open category highlighted and shown on the right. Enhanced Glance's settings
use the same components, so the two apps look alike.

Colours (feed and settings, `ui/theme/SystemColorScheme.kt`, used by `FeedTheme` in
`ui/FeedHost.kt`): the same scheme as Origami's default accent ("System", Tonal spot style). The
system's Monet tonal palettes (`android:color/system_accent1..3_*`, `system_neutral1..2_*`) are
read from the context of the window the feed draws in (activity or overlay window) and mapped onto
Material roles exactly as Origami's `toComposeColorScheme` does (surfaces from neutral tone 40
re-lit to their L*). They are read again on every configuration change (fold/unfold, display move,
wallpaper or theme change), so the colours follow the screen in use. androidx's
`dynamicDark/LightColorScheme` is only the fallback when the palettes can't be read: on API 34+ it
reads the newer role resources (`system_primary_dark`, ...), which One UI can fill from another
source (grey on a Fold whose cover and inner wallpapers differ, while Origami is orange).

Opened from the launcher's -1 page, settings run in the translucent `OverlaySettingsActivity`, so the
feed stays where it was underneath and back uncovers it with no wallpaper flash; from the app they
run in `FeedSettingsActivity`. The page itself always paints an opaque background, including behind
a page shrinking under a predictive back swipe.

## Motion

The same spec as Enhanced Glance's settings, so the two apps move alike (`ui/settings/SettingsApp.kt`).

- **Between pages**: Material's shared axis X with its fade-through timing. The page being left
  fades out over the first 105 ms (35%) while its content slides 30 dp against the direction of
  travel; then the arriving page fades in over the remaining 195 ms while its content slides in
  from +30 dp (from the left going back or in RTL); both slides take 300 ms (fast-out-slow-in).
  Two pages' text is never on screen together; the old page stops being drawn when its alpha
  reaches 0. Every page and the floor are the same colour and backgrounds never slide. Every frame
  comes from `SettingsFrames.kt` (pure; the same file as Enhanced Glance's), and
  `SettingsFramesTest` steps through it a millisecond at a time. (Build 132 faded the new page in
  over the old one, so both pages' text overlapped for ~90 ms; before that the background slid
  with the content, leaving a strip of the old page; until build 125 there were near-empty
  frames.)
- **Predictive back** (`PredictiveBackHandler`): while you drag, the current page scales toward
  90%, its corners round to 28 dp and it moves 24 dp toward the edge the swipe started from. The
  page back will return to (`SettingsStack.previous`) is composed behind from the first event but
  not drawn yet, so only the page colour shows around the shrinking page.
- **Progress** (`SettingsBackProgress`, the same as Enhanced Glance's): the first event never moves
  the page; the system's progress is followed once two later events carry it, else the finger's
  travel past an 8 dp slop over 240 dp (at most half the window); the shown value moves at most
  0.1 per event. On a Galaxy Z Fold8 Ultra (One UI, Android 17) the first event carried about 0.07
  and every later one 0: the page jumped for one frame, the finger was never followed and the
  release never shrank.
- **Commit** (also the back key and a gesture without progress): one 300 ms timeline from where the
  gesture left the page. The page carries its shrink on to 90% over 105 ms while it fades out and
  slides on 30 dp; then the page back returns to fades in, sliding in from 30 dp on the other side.
  It ends still, and the stack pops with no second transition: it is the same composition (each
  page is keyed by its route and moves between roles), scroll position and collapsed title
  included. With no progress the commit starts from the still page, so the shrink is played as
  part of it. The header's back button uses the shared-axis slide.
- **Cancel**: the page springs back to full size and the page behind is removed.
- **Clock**: each timeline is driven by one value, the ms since its first frame on the frame clock
  (`playSettingsTimeline`), so slide, fade and shrink can't drift apart and a dropped frame skips
  ahead; the system's animator duration scale applies (0 = no animation).
- **Motion log**: About › Troubleshooting › Motion log draws a frame counter and the motion's
  state (phase, pages, ms, progress) at the top of the settings and writes every frame and back
  event to logcat (tag `SettingsMotion`, in the shared debug logs) with its uptime, to match a
  screen recording to the code.
- **Gesture progress**: the progress reaches the app only if the window's attributes are applied
  after the window attaches. `enableEdgeToEdge()` changes them before, so `FeedSettingsActivity`
  (and `OverlaySettingsActivity`) re-apply them in `onAttachedToWindow()`; without that, some
  Android 17 builds send only the start and end of the gesture and the page fades on release
  without ever shrinking. On a Fold8 Ultra that alone wasn't enough (progress stayed 0), hence the
  finger-travel progress and the played shrink above.
- **State**: each page keeps its scroll position and title while a page is open on top of it
  (`rememberSaveableStateHolder`, keyed by route) and starts at the top when opened again after
  back left it. On the settings home (and from a category in two panes) back is the system's own
  back-to-the-feed animation, since the settings close.
- Every page paints its own opaque, full-size background over an opaque floor of the same colour,
  so the background tone never changes and a sliding page never uncovers another. In two panes the pages are clipped to the right pane.
- **Window animations**: the settings over the -1 page (`OverlaySettingsActivity`) rise 6% over
  300 ms and are opaque in 100 ms (linear; was 220 ms, during which the feed showed through the
  page's cards); leaving, they sink 6% and fade over 200 ms. From Android 15 (`anim-v35`) the
  window's top edge is extended by the 6% for the whole move, as Android's own activity
  transitions do, so the feed never shows as a band above the moving page
  (`OverlaySettingsAnimTest`). `FeedSettingsActivity` uses
  `Theme.App.Settings`, whose window background is the pages' colour, so its first frame matches.

### Transition audit (December 2026)

Every navigation transition in the settings and the feed's screens, checked against five faults:
(a) part of another page showing outside the moving page, (b) see-through surfaces, (c) empty or
dark frames, (d) surfaces drawing late, (e) position jumps at the start or end. Where the motion
is ours it is checked frame by frame in `SettingsFramesTest` (every millisecond composited on a
model screen: two pages' content never shows at once, no page shows for at most two frames, no
layer is removed while its alpha is above 0.01, no value moves faster per ms than its curve
allows, the first frame of each motion is the frame before it, and the background stays the page
colour) and, for the window animations, `OverlaySettingsAnimTest`.

| Transition | Before | Now |
|---|---|---|
| Forward into any settings page (home > a category, a category > its sub-page, every route) | build 132: the new page faded in over the old one, both pages' text overlapping for ~90 ms; earlier a strip of the old page beside the new | fixed: fade-through timing, old content gone before new content starts |
| Back with the header arrow (shared axis, reversed) | as above, mirrored | fixed, same as forward |
| System back gesture with progress | build 132: the previous page showed around the shrinking page and the open page faded out over it; the commit curve dropped its last ~45% of alpha in two frames (a pop) | fixed: page colour around the shrinking page, fade out, then the previous page arrives |
| System back gesture without progress (Fold8 Ultra) and the back key | a stray first value jumped the page for a frame, disabled the finger fallback and skipped the shrink | fixed: first event ignored, finger followed, shrink played inside the commit |
| Cancelled gesture | the commit's exit wasn't reset if a cancel landed during it | fixed: the exit is reset with the spring back (as in Enhanced Glance) |
| Two panes (unfolded) | (a) the leaving page's content (and a committed page, up to 72 dp) drew over the home pane | fixed: pages clipped to their pane |
| Feed > settings, Customise > Your feed, Why this story > Your interests, Saved (from the app: `FeedSettingsActivity`) | pass: the system's activity transition; (c) the window's background was the DeviceDefault colour, not the page's, for the first frame | fixed: `Theme.App.Settings` |
| The same from the -1 page (`OverlaySettingsActivity`, deep links included) | (a) the rising window uncovered a 6% band of the feed above it, and sinking on the way out the same; (b) the feed showed through the page for 220 ms | fixed: top edge extended over the band on Android 15+, opaque in 100 ms |
| Deep link into a page | pass: opens straight on the page, no in-app transition; back from it closes the settings | pass |
| Back from the settings home to the feed | pass: the system's (app) or the overlay's own exit (-1 page, fixed above) | pass |
| First-run setup (`SetupActivity`) open, its step swipes and back between steps (pager) | pass: the system's activity transition; adjacent steps move together, nothing between them | pass (its page is `surfaceContainer`, so the settings' window colour isn't used there) |
| What's new sheet, option sheets | pass: Material bottom sheet over a scrim, opaque sheet | pass |
| Story open/close from the -1 page (`StoryTabActivity` + the browser's partial Custom Tab) | pass: our window holds still and is transparent; the tab's own slide is the browser's | pass (not ours to change) |
| Story from the app (Custom Tab) | pass: the browser's transition | pass |

## Opening and back

Opened from the feed on a page other than home (Customise and the footer's "Customise feed" open
Your feed; "Why this story? › Your interests" opens Your interests), settings are **deep-linked**:
that page is the root of the back stack, so back, predictive back included, closes settings and
returns straight to the feed, in both the -1 page's translucent `OverlaySettingsActivity` and the
standalone reader's `FeedSettingsActivity`. Pages opened from it (if any) walk back to it first. The
three-dot menu's "Settings" (and the launcher's app-preferences entry) opens the settings home,
with normal back inside it (a category returns to home, home returns to the feed).

On an expanded screen a deep-linked open keeps the two panes (home on the left, the page on the
right) like any other open: back from a category already leaves settings in two panes, so back
from the deep-linked page closes settings too. Picking another category on the left then behaves
as it does in two panes from the menu. (Chosen over a full-width page as the smaller, consistent
change: the layout never depends on how settings were opened.)

## Structure

| Page | What is on it |
| --- | --- |
| **Home** | The health check card at the top (switchable in About › Help): problems with a one-tap fix each (see below), or "Everything looks good". The categories below, each with its current values (topics and publications followed, interests learned, pills on, glass and background opacity, which launcher has the feed, version). Search button: finds any setting by name or keyword and opens its page. |
| **Your feed** ("What you follow") | Saved stories (opens the list). Topics as chips: Following (tap to stop), Suggested (presets and topics switched off; tap to follow), add any topic. Publications (RSS/Atom) with on/off, remove your own, add by URL. **Customise** (and the footer's "Customise feed") in the feed opens this page on its own, so back returns to the feed. |
| **Interests & learning** | Your interests (opens the list: followed, people/teams/companies/places, topics, outlets, muted; follow, mute or reset any), what "Why this story?" shows, Start over: Fresh start, Reset all learning. "Why this story? › Your interests" in the feed opens Your interests on its own, so back returns to the feed. |
| **Saved stories** (inside Your feed; the strip's Saved pill opens it on its own, so back returns to the feed) | Saved stories, newest first: picture, title, source, when saved. Tap to read (browser), the bookmark button removes one (Undo). Stored on the phone (`saved_stories`), so the list shows offline. |
| **Top strip** | Pills: Football (switch, and the row opens Football teams), Formula 1, Weather (asks for approximate location when switched on), Saved (`strip_saved`, on by default; the pill shows only while something is saved). Order: move each kind up or down; a live match or race always comes first; "Soonest first" puts the original order back. |
| **Look** | Reading comfort: Text size (`text_size`: small / default / large, card titles and summaries), Lighter feed (`lighter_feed`: no pictures, no picture lookups, compact cards without the summary), Vibrate on taps (`haptics`, on by default: switches, pills, chips, the heart). Glass background, Glass style (Standard / Liquid glass), Background opacity (shows the launcher's value when it sends one). Wallpaper (only while glass needs something: wallpaper access, live wallpaper capture with Shizuku, frame rate). Theme & greeting: light and dark (follows the launcher's theme on its -1 page, else the system's; shows which now) and greet you by name (contacts). A note says when the launcher's glass overrides these. |
| **Launcher** | Adapts to the phone's home app (re-read on resume; `LauncherHosts`, JVM-tested). Status: when the home app is the launcher that last bound the feed, which launcher shows it as its -1 page (and whether it is showing now); otherwise "<Home app> isn't using Enhanced Feed" with what to do for that launcher: One UI Home, Pixel Launcher and other launchers without third-party -1 pages can't show it (open Enhanced Feed from your apps or use Origami); Origami, Lawnchair-based and Neo get their own steps; others the AIDL Bridge. Home app row. Set up: only the home app's steps (Origami / feed provider picker / AIDL Bridge), the rest under "Other launchers". Permissions: display over other apps (for launchers that block activity starts). |
| **About & troubleshooting** | Version, source code; Updates (installed build, Check for updates, Download and install with progress then Android's install prompt, What's new (the installed build's release notes in a sheet), Show what's new after updates (`whats_new_enabled`), daily check with a notification, Allow notifications when needed); Help (Run setup again, Health check switch `health_card`); Share debug logs, Copy feed diagnostics. |

## Colours

Default: **System**. The system's Material You tonal palettes (`android:color/system_{accent1,accent2,accent3,neutral1,neutral2}_*`), read through the Context the screen is drawn in and re-read on every configuration change, mapped to Material roles exactly like Origami's `toComposeColorScheme` (`SystemColorScheme.kt`). Origami's accent option "System" does the same, so on System all three apps show identical colours.

Opt-in: **Use launcher's colours** (`pref_colourSource` = `launcher`). The Colours choice appears only while Origami is the default home app (checked on every resume and when Origami broadcasts `COLORS_CHANGED`); otherwise it is hidden and System is used. The stored choice is kept, so it comes back by itself when Origami is home again. Origami publishes its scheme through origami-core `LauncherColors` (provider `dev.dawnofwar911.foldlauncher.colors`, `getScheme`); an Origami that doesn't publish one leaves the app on System and the setting says so. Code: `LauncherColorsPayload.kt` (pure decision + payload decoding, JVM tests), `LauncherColorScheme.kt` (reader, Compose scheme).

Where: Look › Colours (first group). It colours the feed (standalone and as the -1 page) and the settings.

## Audit (December 2026)

Every setting the old single page had, and what happened to it. Pref keys of settings that stay are
unchanged, so nothing needs migrating except where noted.

| Setting (key) | Decision | Why |
| --- | --- | --- |
| Topic chips + add a topic (`fold_feed` `sources`, Google News kind) | **Keep, merge** into Your feed › Topics | Topics were shown twice: as chips and again as rows in Sources with their own switch. Now only chips: Following and Suggested. Unfollowing a built-in topic or a preset switches it off (it stays a suggestion); a topic you typed is removed, so suggestions don't fill up with old searches. |
| Sources list, add feed by URL (`sources`, RSS kind) | **Keep** as Your feed › Publications | Publications only (topics moved out). Same switch, remove and validation. |
| Strip: football, F1, weather (`strip_football`, `strip_f1`, `strip_weather`) | **Keep, move** to Top strip | Weather's own permission row ("Allow location for the weather card") is merged into the weather switch: switching it on asks. |
| Football teams picker (`smartspace_football_teams`) | **Keep, move** under Top strip › Football | The Football row's summary lists the teams; tapping it opens the picker. The legacy single-team keys (`smartspace_football_team_id`, `smartspace_football_league`) stay: they are the migration source for old installs (a team id someone actually stored there carries over), have no default team and no UI. With no team picked the football pill shows nothing. |
| Pill order (`strip_order`, new) | **Add** | Asked for. Unset keeps the original soonest-first order, so nobody's strip changes until they order it. |
| Glass background (`pref_glassBlurEnabled`) | **Keep, move** to Look | |
| Liquid glass style switch (`pref_glassBlurStyle`) | **Keep, change control** to Look › Glass style | A choice of style is a list in Origami, not a switch; same key and values (`standard` / `liquid_glass`). |
| Background opacity (`background_opacity`) | **Keep, move** to Look | Kept as "opacity" (not "transparency": higher means more opaque). Shown only when glass is on (it does nothing otherwise); disabled with the launcher's value when the launcher sends `glass.opacity`. |
| Wallpaper group (wallpaper access, `pref_glassLiveWallpaperCapture`, `pref_glassLiveWallpaperFps`) | **Keep, move** to Look | Still shown only while something is missing. |
| Glass radius (`pref_glassBlurRadius`) | **Keep (no UI)** | Not a setting in EF's UI; used as the default radius when the launcher sends none. |
| "Glass follows your launcher" note | **Keep, move** to Look | |
| Greet you by name (contacts permission) | **Move** to Look › Theme & greeting | Was in a generic Permissions group that appeared only when something was missing. |
| Open stories and settings from the launcher (display over other apps) | **Move** to Launcher › Permissions | Always visible now, showing "Allowed" when granted. |
| Your interests | **Keep, move** to Interests & learning | |
| Muted publishers rows (in "What the feed has learned") | **Remove** | Duplicated Your interests › Muted, which also has muted topics and entities. `FeedStore.mutedPublishers()` removed. |
| Reset what the feed has learned | **Merge** with Reset all learning | The same action (`resetLearning`) was on two pages. One Reset, on Interests & learning. |
| Fresh start | **Keep, move** to Interests & learning | Was inside Your interests. |
| v1 learning weights (`weights`) | **Remove (data)** | Read only to migrate into learning v2. Once v2 (`learning_v2`) is saved and read back, `weights` is deleted, including anything the retired Origami import left there. The v1 → v2 migration itself stays for installs that never ran v2. |
| Copy feed diagnostics, Share debug logs | **Keep, move** to About & troubleshooting | |
| Launcher heading (shown only without the overlay permission) | **Replace** with the Launcher page | Status (which launcher has the feed; `last_launcher`, `last_launcher_at`, new, written when a launcher binds), home app, setup steps. |
| Light and dark | **Add (read-only)** | There is no setting: the launcher's theme decides on its -1 page, else the system's. The row says which and what it is now. |

Removed strings: `feed_allow_location*`, `feed_liquid_glass`, `fold_feed_background_opacity`,
`fold_feed_google_news_topic`, `fold_feed_learning_description`, `fold_feed_learning_heading`,
`fold_feed_muted_publishers`, `fold_feed_reset_learning`, `fold_feed_sources_heading`,
`fold_feed_strip_weather`. The feed's footer entry reads "Customise feed" and, like "Customise", opens Your feed; the
three-dot menu's "Settings" (December 2026) opens the settings home (categories), translucent over
the -1 page, the normal activity in the standalone reader; back from it returns to the feed.

## Health check

At the top of the settings home (`HealthCard`, rules in `HealthRules`, JVM-tested in
`HealthRulesTest`); re-read on every resume, since fixes happen in system screens.

| Problem | When | One-tap fix |
| --- | --- | --- |
| The launcher isn't showing the feed | The home app can host it (Origami, Lawnchair-based, Neo) but isn't the launcher that last bound the feed | Set up: opens Launcher with its steps |
| Glass needs the live wallpaper capture | Glass on (own or the launcher's), a live wallpaper on this or the other screen, capture off | Turn on: switches it on (asking Shizuku's permission if needed); without Shizuku running, opens Look |
| Football has no teams | Football pill on, no team picked (the strip shows nothing for it) | Pick teams: opens Top strip › Football teams |
| Weather needs your location | Weather pill on, no approximate location | Allow: Android's prompt |
| Sources keep failing | A switched-on source failed in 2 refreshes in a row (`SourceHealth`; a refresh where every source failed is offline and counts for none; `source_failures`) | Switch off |

## First-run setup

`setup/SetupActivity` + `SetupScreen`: swipeable steps (a `HorizontalPager`, Back/Next, Skip, a
step indicator whose current step is a wider pill) built from the settings components, so it looks
like settings. Steps: Welcome; Topics and publications (the Your feed chips card and publication
switches, live); Top strip (football with its teams picker, F1, weather; the teams row and the
location row appear only when their pill is on); Your -1 page (Set up as my -1 page, preselected
when the home app can host it, or Just use the app; the steps for the current home app from
`LauncherHosts`: Origami's, the Lawnchair/Neo picker, the AIDL Bridge, or One UI's "can't show a
third-party -1 page" note; display over other apps); Permissions (notifications when the daily
update check is on, location when weather is on, else "Nothing else needed").

Shown by itself only on a fresh install's first launch of the reader: `SetupPrefs.init` decides
once, in `Application.onCreate` before the feed store exists (`FirstRun`, JVM-tested): feed data on
the device (`sources`, `learning_v2`, `last_launcher`) or an install updated in place means an
existing user, who never sees it automatically. Finishing, Skip or back all mark it done. About ›
Help › Run setup again opens it any time.

## What's new

After an update the reader (or settings, whichever opens first) shows a sheet with the installed
build's release notes, once (`SetupPrefs.takeWhatsNew`, `WhatsNewGate`): a fresh install starts at
its own build and sees nothing; an install from before this feature sees its first update's notes.
The notes are the feed-nightly release body, which CI writes from the titles of the pull requests
merged since the previous nightly (`build.yml`, "Write release notes"); the app lists its "- "
lines (`ReleaseNotes`). The updater caches the body when it checks, so the sheet works offline
right after an update; otherwise it reads the release, and says so when the nightly has moved on.
Also under About › Updates › What's new; "Show what's new after updates" switches the automatic
sheet off.

## Accessibility

Every icon-only button has a content description (the bookmark on a saved story names the story);
the feed's greeting, "For you" and each card's headline are headings, as are settings page titles
and group headings, so TalkBack can jump between them. Footer actions on cards (heart, share, menu)
and the pills are at least 48 dp; pills and the header menu announce themselves as buttons, a card
as "double-tap to open story". Haptics (Settings › Look › Vibrate on taps) on switches, pills,
topic chips and the heart, through the view's haptics so the system's touch feedback setting still
applies.

## Code

- `FeedSettingsActivity` / `OverlaySettingsActivity`: hosts; `intent(context, overlay, route)` (default
  `YOUR_FEED`; any route but `HOME` opens deep-linked), `interestsIntent` (Your interests).
- `ui/settings/SettingsRoute.kt`: routes, `SettingsStack` (back stack: `opening(start)` makes a deep-linked
  page the root, two panes), `SettingsSearch`.
  Pure, tested in `SettingsNavigationTest`.
- `ui/settings/SettingsApp.kt`: navigation, transitions, predictive back, two panes.
- `ui/settings/PreferenceComponents.kt`, `PreferenceControls.kt`: Origami's components.
- One file per page: `SettingsHome`, `YourFeedSettings`, `InterestsSettings`, `TopStripSettings`,
  `FootballTeamsSettings`, `LookSettings`, `LauncherSettings`, `AboutSettings`, `SettingsSearchScreen`.
- `feed/StripOrder.kt`, `feed/TopicChips.kt`: pure, tested in `StripOrderAndTopicsTest`.
- `setup/`: `FirstRun`, `WhatsNewGate`, `ReleaseNotes` (pure, `FirstRunTest`), `SetupPrefs`,
  `SetupActivity`, `SetupScreen`, `WhatsNewSheet`. `ui/settings/HealthRules.kt` (pure),
  `HealthCard.kt`, `feed/SourceHealth.kt` (pure; both in `HealthRulesTest`).
- `feed/SavedStories.kt` (`SavedStory`, `SavedStories`: newest first, one per id or link, at most
  500, JSON), `feed/ReadingComfort.kt` (`TextSize`): pure, tested in `SavedStoriesTest`.
  `feed/SaveStoryReceiver.kt`: "Save story" in a story's Custom Tab menu. `ui/Haptics.kt`.
