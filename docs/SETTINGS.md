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
- **Motion log**: About › Developer options › Troubleshooting › Motion log (hidden until Developer
  options are shown) draws a frame counter and the motion's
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
with normal back inside it (a page returns to the page it was opened from, a category to home,
home to the feed). The update notification opens About › Updates the same way (deep-linked) and
downloads and installs the new build. Where each entry lands is `SettingsDeepLinks`
(`SettingsCatalog.kt`, JVM-tested in `SettingsCatalogTest`).

Every open from the feed lands on the page it asks for, never on the pages left open last time
(`SettingsLaunch`, JVM-tested in `SettingsLaunchTest`). The -1 page's settings run in their own task
(`.overlaysettings`); a bare `FLAG_ACTIVITY_NEW_TASK` start would only bring a leftover task (settings
left with Home rather than back) to the front on its old page, because Android compares intents
without their extras. So the -1 page's starts add `FLAG_ACTIVITY_CLEAR_TASK` (a fresh activity at the
route, fresh back stack, nothing restored), and the standalone reader's add `FLAG_ACTIVITY_CLEAR_TOP`
(replaces an old instance, keeps the feed below). Should an intent still reach a live instance,
`onNewIntent` starts the settings over at its route.

Inside the settings a page opened from its parent goes on top of it; a health check fix opens its
page with the pages above it (Pick teams opens Top strip › Football › Add a team, so back walks up
through Football and Top strip); a search result opens on top of search, so back returns to the
results (`SettingsStack.push`).

On an expanded screen a deep-linked open keeps the two panes (home on the left, the page on the
right) like any other open: back from a category already leaves settings in two panes, so back
from the deep-linked page closes settings too. Picking another category on the left then behaves
as it does in two panes from the menu. (Chosen over a full-width page as the smaller, consistent
change: the layout never depends on how settings were opened.)

## Structure

Reorganised in December 2026 to the approved mockups (the settings reorganisation proposal shared
with Enhanced Glance): at most about seven rows to a group and three or four groups to a page; a
card with options of its own gets a detail page whose first row is the pill **main switch**
(Origami's / Android Settings' "Use …" header, `MainSwitchPreference`), with the options under it
hidden while it is off (they slide away and keep their values; see "Rows that don't apply"); short choices are **segmented buttons** (`SegmentedPreference`:
Text size, Glass style, Top stories card; Origami's connected style: the chosen one filled with the
accent and a check, the others on `surfaceContainerHighest`, any grey line under them). Labels
never truncate: `SegmentedPreference` measures each label at the current width and font scale
(`SegmentedFit`, JVM-tested) and, when one wouldn't fit its button with room for the check, shows
the list-choice row instead (title, value · grey line, opens the choice sheet). Labels are kept
short so the buttons fit a 411 dp cover screen in all 8 languages (Auto / Always / Off; Standard /
Liquid; "12 h" where "12 hours" is long). Every navigation row carries its current values. The tree
(`SettingsRoute`, JVM-tested in `SettingsCatalogTest`):

```
Enhanced Feed                          [search]
  Health check card
  Your feed                            What you follow: Topics, people & teams ▸, Publications ▸, Top stories ▸;
                                       What you hide: Muted ▸, Match reports (switch); Edition; Saved: Saved stories ▸
    Topics, people & teams             Topics chips; People & teams chips (long-press: Move to …); From your reading (suggestions);
                                       Suggested chips; Add a topic
    Publications                       Add by link; From your reading; Added by you (switch + remove); Built in (switch);
                                       Outlets you follow (only while there are some); Muted (Unmute); OPML: Import, Export
    Top stories                        Top stories, Top stories card, Top stories in your feed
    Muted                              note; Publications, Topics, People, teams & places (each Unmute); Words and phrases (Unmute),
                                       Mute a word or phrase ▸
      Muted words                      Mute a word or phrase (field, story suggestions, For: 1 day / 1 week / Forever); Muted list
    Saved stories                      the list
  Interests & learning                 Your follows and mutes ▸ (to Your feed); What the feed has learned: Your interests ▸,
                                       Add from your reading, Why this story?; Start over: Fresh start, Reset all learning
    Your interests                     learned only: People, teams & places, Topics, Outlets (Follow; ⋮ Less, Mute, Reset)
  Top strip                            Pills: Football ▸ (two-target), Formula 1, Weather, Saved; Order
    Football                           main switch "Football pill"; Your teams; Add a team ▸
      Add a team                       search; league chips; results
  Look                                 Colours (only while Origami is home); Light and dark;
                                       Background: Glass & wallpaper ▸; Reading & touch; Units & formats; Language; Greeting
    Glass & wallpaper                  launcher note; main switch Glass background; Glass: style, opacity;
                                       Wallpaper (while glass needs something)
  Launcher                             Status, Home app; Set up: the home app's steps, Other launchers ▸; Permissions
    Other launchers                    the other launchers' steps; One UI Home / Pixel Launcher (can't)
  About & troubleshooting              Enhanced Feed: Version, Source code; Updates ▸, Backup & restore ▸; Help; Troubleshooting:
                                       Share debug logs (Developer options ▸ only once shown: tap Version seven times)
    Updates                            Update channel (Stable / Nightly), Check for updates (download / install), What's new, Latest release / Latest nightly build;
                                       Automatic: What's new after updates, Check daily, Allow notifications
    Backup & restore                   Back up: Saved stories in the backup (Full details / Links only), Export to a file;
                                       Restore: Import from a file (preview, then Restore)
    Developer options (hidden)         Show developer options; Troubleshooting: Motion log, Copy feed diagnostics, Background refresh;
                                       Picture sources: Test picture sources, Last test result, Bing News
```

| Page | What is on it |
| --- | --- |
| **Home** | The health check card at the top (switchable in About › Help): problems with a one-tap fix each (see below), or "Everything looks good". The categories below, each with its current values (topics, publications and saved stories, interests learned, pills on, glass and background opacity, which launcher has the feed, version). Search button (see Search). |
| **Your feed** (what you chose) | What you follow: Topics, people & teams ("4 topics · 3 people & teams"), Publications ("6 on · 1 muted") and Top stories ("On · card: Auto", or Off) as rows that open their pages. What you hide: Muted ("1 publication · 1 topic · 1 team · 3 words", or "Nothing muted"); **Match reports: only teams you follow** (`match_reports_followed_only`, on by default; see "Match reports" below); Edition (`edition`: a list of 13 editions, "United Kingdom · English" … "Polska · Polish", in the app's language; picking another asks first, then Google News topics, built-in and yours, move to that edition's `hl`/`gl`/`ceid`, built-ins tagged only for other regions go, the new edition's built-ins arrive as shipped, and publications you added never change. A new install starts from the phone's locale (its country, else its language, else United Kingdom); an install from before editions is United Kingdom, what it always had); Saved: Saved stories (how many, newest first), with the note that everything here is something you chose and what the feed learned by itself is in Interests & learning. **Customise** (and the footer's "Customise feed") in the feed opens this page on its own, so back returns to the feed. |
| **Your feed › Topics, people & teams** ("Topics" before January 2027) | Two sections since January 2027: **Topics** and **People & teams** (was "Following" and "People, teams & places"). Each topic you follow is a chip in one of them by what it is (`FollowKinds`, see "Topics, people & teams: follow kinds" below): a person or a sports team (club, national team, F1/Formula E team) in People & teams, everything else (topics, companies, brands, products, places, searches written as queries) in Topics. Sorting is quick and invisible: topics are sorted ahead of time, and a topic not known yet goes straight to the best local guess, with no indicator, and slides to its section if the answer differs (rare). Long-press a chip (or the screen reader's action) for **Move to People & teams** / **Move to Topics** and Stop following, in the feed's ⋮-menu style; your choice always wins (`follow_kind_overrides` in `fold_feed`, carried by Backup, in settings search). A chip keeps its Google News search wherever it shows. Topics: the topics you follow as chips (tap to stop). A topic is one kind of follow: following it here also follows it in the learning, a card's "Follow <topic>" also adds its Google News topic, and unfollowing either way does both; a topic followed in the learning before that (from a card or Your interests) with no Google News topic on still shows as a chip (tap to stop). People & teams: the topics that are people or teams (above) plus the names you follow (a card's "Follow <name>", Your interests' Follow) as chips, tap to stop; Your feed's summary counts the first with people & teams, not topics; a name followed as a topic too (Add from your reading adds a name as a topic) shows once, as the topic. A topic added from your reading has a sparkle, explained under the chips ("Added from your reading"); removing it keeps it from coming back for 90 days. From your reading: what you read a lot and don't follow yet (at most 5, strongest first), each with Add, and Not now (30 days) / Never in its menu. Suggested: broad presets (World news, Business, Technology, Science, Sport, Entertainment, Health) and topics switched off (tap to follow). Add any topic (a Google News search). A preset you stop following goes back to Suggested; one you typed is removed. Since January 2027 no Google News topic ships built in, so nothing is followed on a new install; an existing install keeps what it had (its old built-in topics stay, switched as they were). |
| **Your feed › Top stories** (moved out of Topics in January 2027: it is a source, not a topic) | Top stories (`top_stories`: Google News headlines and sections in your edition as the exploration pool, about one card in five to seven, marked; on for a new install, off on an install from before it) and Top stories card (`top_stories_card_choice`, segmented buttons: **Auto** (the default), **Always**, **Off**; hidden while Top stories is off). Automatic follows how well the feed knows you: 5 headlines after the 2nd card while it is new, fewer and lower as it learns, and kept as a compact 3 headlines after the 6th card once it knows you (since January 2027 it never hides the card; an install set to Automatic sees it again); the grey line under the buttons says how many ("3 headlines · shrinks as the feed learns you"). Always show and Off are your own choice and always win; "Turn off Top stories card" in the card's menu is Off, and the card leaves the feed on screen at once (Undo puts back the choice before). An install from before the list: the old switch (`top_stories_card`, kept in step) on becomes Automatic, off stays Off (docs/LEARNING.md, "Maturity"). A story in the card never also shows as a feed card (docs/LEARNING.md, "No duplicates"). Top stories in your feed (`top_stories_feed`: top stories rank as ordinary cards, weighted by what you read, spread out and at least one card in about ten however well the feed knows you, the Top stories card keeping the biggest headlines; hidden while Top stories is off; on for a new install, off on an install from before it; docs/LEARNING.md, "Cold start" and "Top stories in the feed"). |
| **Your feed › Publications** | Add by link (RSS or Atom; fetched and parsed first, so only a real feed is added) at the top; From your reading (an outlet you read a lot whose feed was found, when it is suggested rather than added: Add, Not now, Never); a publication added from your reading says "Added from your reading" before its address; Added by you (switch, remove); Built in (switch; every built-in ships switched off since January 2027; publications an update added are listed first and marked New, with a note that they stay off until switched on, until you leave the page). Outlets you follow (only while there are some: an outlet followed from Your interests, boosted when Google News brings its stories; Unfollow). Muted: every muted publication (the same list, from the same store, as Your feed › Muted's Publications, so the two never disagree), "Hidden everywhere, Google News included", "Muted from a story" when it was, and Unmute; the note says how to mute one (a story's ⋮ › Don't show stories from…). OPML: Import OPML (a file from another reader: a preview lists the new feeds, how many you already have and how many have no feed link; Add adds the new ones switched on) and Export OPML (the publications you have on, as an OPML 2.0 file; topics aren't included). |
| **Your feed › Saved stories** (the strip's Saved pill opens it on its own, so back returns to the feed) | Saved stories, newest first: picture, title, source, when saved. Tap to read (browser), the bookmark button removes one (Undo). Stored on the phone (`saved_stories`), so the list shows offline. |
| **Your feed › Muted** (new in January 2027) | One list of everything hidden, each with Unmute: Publications (an outlet's name and website are one row; "Muted from a story" when it was), Topics, People, teams & places (a name's words are one row), Words and phrases (the muted words still on, "For good" or "Until <date time>"), then **Mute a word or phrase** (opens Muted words). Unmuting a publication that "Don't show stories from" switched off switches its feed back on, and switching that feed back on in Publications unmutes it. Reads the learning's mutes (`learning_v2`) and `muted_words` (`FollowsAndMutes`). |
| **Your feed › Muted › Muted words** (a story's "Mute words…" opens it on its own, so back returns to the feed) | Mute a word or phrase: the field (Done or + adds it), "From the story" chips when opened from a story (its names; the first pre-fills the field), For (1 day / 1 week / Forever as segmented buttons, Forever by default). Muted: each word with "Until <date time>", "For good" or "Ended", and Unmute. Stories whose title or summary has a muted word (any case, whole words only) are hidden from the feed straight away (`muted_words`; `MuteWords`). Its row on Your feed shows how many are muted now. |
| **Interests & learning** (what the feed worked out) | **Your follows and mutes** at the top ("7 followed · 6 muted · in Your feed"; opens Your feed: follows and mutes are choices, so they live there and this page has no controls for them). What the feed has learned: Your interests ("23 learned · strongest: …"; opens the list: learned only, people/teams/companies/places, topics, outlets, each with a strength bar, **Follow** to move it into Your feed (a topic becomes one of your topics; a person, team or place a chip in Topics, people & teams; an outlet one of Publications' outlets you follow; not offered for something turned down or an outlet that is already a publication) and ⋮ **Less** (turns it down like "Less like this"), **Mute** (it moves to Your feed › Muted), **Reset**), Add from your reading (`reading_auto_add`, moved here from Topics in January 2027; on by default: topics and publications you keep reading are added for you, at most one of each a day, until 10; off, or after 10, they are suggested instead), what "Why this story?" shows. Start over: Fresh start (keeps the last 7 days; follows and mutes stay), Reset all learning (forgets everything learned, hidden, liked and seen stories; **your follows and mutes stay** since January 2027). "Why this story? › Your interests" in the feed opens Your interests on its own, so back returns to the feed. |
| **Top strip** | Pills: Football (two-target row: the switch toggles the pill, the name opens Football), Formula 1, Weather (asks for approximate location when switched on; loads on every open, resume and fold/unfold, retried within 15 s when the last load had no weather, and uses the remembered approximate place of the last fix, two decimals in the app's no-backup folder, where Android gives no location, e.g. on the -1 page right after an install or update), Saved (`strip_saved`, on by default; the pill shows only while something is saved). Order: move each kind up or down; a live match or race always comes first; "Soonest first" puts the original order back. |
| **Top strip › Football** | Main switch "Football pill" (`strip_football`, the same as the Top strip row). Your teams (`smartspace_football_teams`): order is priority (arrows), edit a team's short name, remove; Add a team (disabled at the maximum). The same page as Enhanced Glance's Football. |
| **Top strip › Football › Add a team** | Search ESPN's teams (debounced), or browse a league's chips; tap a result to add it. Network failures show a retry. |
| **Look** | Colours (see Colours; the group exists only while Origami is the home app). Light and dark (read-only: follows the launcher's theme on its -1 page, else the system's; shows which now). Background: Glass & wallpaper (its summary: glass follows your launcher, solid, or the style and opacity). Reading & touch: Text size (`text_size`: Small / Default / Large as segmented buttons, card titles and summaries), Font (`reading_font`: Default / Hyperlegible, i.e. Atkinson Hyperlegible, SIL OFL 1.1, for card titles and summaries), Line spacing (`line_spacing`: Default / Relaxed ×1.2 / Loose ×1.4 on their line height), High contrast (`high_contrast`, off by default: pure white or black text at full strength, secondary text and icons included, on solid black or white cards and pills with a firm rim), Lighter feed (`lighter_feed`: no pictures, no picture lookups, compact cards without the summary), Vibrate on taps (`haptics`, on by default: switches, pills, chips, the heart). Units & formats: Time (`time_format`: Phone / 12-hour / 24-hour as segmented buttons; the strip's kick-off, session and rain times) and Temperature (`temperature_unit`: Phone / °C / °F; the weather pill and the greeting's temperature); "Phone" follows the phone's setting and the row says what that is now. Language (no stored key: Android keeps the per-app locale): opens Android's per-app language screen (`Settings.ACTION_APP_LOCALE_SETTINGS`, Android 13+), which offers the locales in `res/xml/locales_config.xml` (English, Deutsch, Español, Français, Italiano, Nederlands, Polski, Português (Brasil)); its summary is the language picked there, or "Phone's language (…)"; on Android 12 it says the app follows the phone's language and opens the phone's language settings (`Settings.ACTION_LOCALE_SETTINGS`). Greeting: greet you by name (contacts). |
| **Look › Glass & wallpaper** | A note when the launcher's glass overrides these. Main switch Glass background (`pref_glassBlurEnabled`). Glass: Glass style (`pref_glassBlurStyle`: Standard / Liquid as segmented buttons), Background opacity (`background_opacity`; shows the launcher's value, not editable, when it sends one); the Glass group hides while no glass is on (own or the launcher's), and Glass style also while the feed's own glass is off. Wallpaper (only while glass needs something: wallpaper access, live wallpaper capture with Shizuku `pref_glassLiveWallpaperCapture`, frame rate `pref_glassLiveWallpaperFps` only while the capture is on). Without Shizuku running the capture row stays, says "Needs Shizuku", and a tap opens Shizuku (its download page when not installed). |
| **Launcher** | Adapts to the phone's home app (re-read on resume; `LauncherHosts`, JVM-tested). Status: when the home app is the launcher that last bound the feed, which launcher shows it as its -1 page (and whether it is showing now); otherwise "<Home app> isn't using Enhanced Feed" with what to do for that launcher: One UI Home, Pixel Launcher and other launchers without third-party -1 pages can't show it (open Enhanced Feed from your apps or use Origami); Origami, Lawnchair-based and Neo get their own steps; others the AIDL Bridge. Home app row. Set up: only the home app's steps (Origami / feed provider picker / AIDL Bridge), then Other launchers (a page, summary lists them). Permissions: display over other apps (for launchers that block activity starts). |
| **Launcher › Other launchers** | The steps for the launchers that aren't the home app, and One UI Home / Pixel Launcher, which can't show a third-party -1 page. |
| **About & troubleshooting** | Enhanced Feed: Version ("1.0.0" on a stable release; "1.0.0-abc1234 (151)", versionName and build, on any other build; `UpdateVersion.versionText`), Source code. Updates (its summary: the update state and whether it checks daily). Help: Run setup again, Health check switch (`health_card`). Troubleshooting: Share debug logs (one text file through the share sheet: version, phone and Android version, the feed's diagnostics, every stored setting with secrets, locations and long values left out (`DebugRedaction`), and this app's logcat with emails and coordinates removed), with the note on what the report holds, and Developer options (a page row, only once shown). Motion log and Copy feed diagnostics are in Developer options since January 2027. Tapping Version seven times, each within 1.5 s of the last (`VersionTaps`, JVM-tested), shows Developer options, with Android's "n more taps" hint for the last three; stored on the phone only (`developer_options` preferences, key `shown`, off by default; not in backups). |
| **About › Developer options** (hidden until shown; its rows are left out of search until then) | Tools for working on the app rather than using it (`DeveloperSettings`). First, **Show developer options** (at the top so it's obvious how to hide the page): turning it off hides the page (and its rows in search), turns the motion log off, starts the seven version taps again from nothing (`DeveloperOptions.hide`, `VersionTaps.reset`) and returns to About & troubleshooting (`SettingsStack.upTo`, also when the page was opened from search). Troubleshooting: Motion log (`settings_motion_debug`; see "Motion log" above), Copy feed diagnostics (the feed's diagnostics to the clipboard), Background refresh (when the last background refresh ran and its result, or "Not run yet"; `feed_prefetch` preferences, not in backups; a tap asks for one now, under the same rules: a network, not while the feed shows; `FeedPrefetch`). There is no setting for the background refresh itself: it follows Android's Battery saver and Data Saver. Picture sources: Test picture sources (tries every way of finding a story's picture once on about 8 current stories, a few seconds apart; a table of what worked, how long it took and what went wrong, in a dialog with Copy, and added to Copy feed diagnostics and the shared debug logs only once a test has been run), Last test result (only once one has run), Bing News (`fold_feed_pictures` preferences, key `bing`, on by default: the last-resort picture lookup by headline). |
| **About › Backup & restore** | Back up: Saved stories in the backup (`backup_saved_content`: Full details, the default, or Links only), Export to a file (Android's file picker; `enhanced-feed-backup-<date>.json`). Restore: Import from a file: the file is read and checked first, then a dialog lists what it holds (settings, topics, publications, football teams, saved stories; when and by which version it was made); Restore replaces the settings, topics, publications and teams and adds the saved stories to yours. See "Backup & restore" below. |
| **About › Updates** | Update channel (`update_channel`: Stable / Nightly as segmented buttons; see "Update channel" below). Check for updates (installed build), Download and install with progress then Android's install prompt, What's new (the installed build's release notes in a sheet), **Latest release** (Stable: GitHub's `/releases/latest`) or **Latest nightly build** (Nightly: the `feed-nightly` release), following the channel. The installed build reads "1.0.0" on a stable release and "build 151 · abc1234" on a nightly (`BuildId.display`). The same layout, labels and strings as Enhanced Glance's About and Updates. Automatic: Show what's new after updates (`whats_new_enabled`), daily check with a notification (`auto_check`), Allow notifications when needed. The update notification opens this page. |

### Old → new

Every option and stored key stayed; only where it is changed (and two controls).

| Option (key) | Before | Now |
| --- | --- | --- |
| Saved stories (`saved_stories`) | Your feed (top row) | Your feed › Saved › Saved stories (same page) |
| Topic chips, add a topic (`sources`, Google News kind) | Your feed › Topics group | Your feed › **Topics** page |
| Publications on/off, remove, add by URL (`sources`, RSS kind) | Your feed › Publications group | Your feed › **Publications** page: add field at the top, "Added by you" / "Built in" |
| Football pill (`strip_football`) | Top strip (the row opened the teams picker) | Top strip (two-target) and the main switch of **Football** |
| Football teams (`smartspace_football_teams`) | Football teams page (teams + search) | Football › Your teams, and **Add a team** for search and leagues (first-run setup keeps the single combined page) |
| Colours (`pref_colourSource`) | Look › Colours list sheet with an explanation | Look › Colours radio group: System ("Your wallpaper colours (default)"), Use launcher's colours (no summary) |
| Light and dark | Look › Theme & greeting | Look, its own card |
| Glass background, Glass style, Background opacity | Look › Background (style a list sheet; hidden while off) | Look › **Glass & wallpaper**: main switch, style as segmented buttons, both hidden while off |
| Wallpaper access, live capture, frame rate | Look › Wallpaper | Glass & wallpaper › Wallpaper (still only while needed) |
| "Glass follows your launcher" note | top of Look | top of Glass & wallpaper; Look's row summary says it too |
| Text size (`text_size`) | Reading comfort, list sheet | Look › Reading & touch, segmented buttons |
| Lighter feed, Vibrate on taps | Look › Reading comfort | Look › Reading & touch |
| Font, Line spacing, High contrast (`reading_font`, `line_spacing`, `high_contrast`) | (new) | Look › Reading & touch |
| Download languages on mobile data (`translate_mobile_data`), Remove downloaded languages | (new in 1.1.0) | removed (January 2027) with on-device Translate; the key is cleared on the first launch after the update |
| Greet you by name | Look › Theme & greeting | Look › Greeting |
| Other launchers | Launcher, expanded inline | Launcher › **Other launchers** page |
| Updates (check, install, What's new, after-update sheet, daily check, notifications) | About › Updates group | About › **Updates** page |
| Version | "Enhanced Feed · Version …" row | Enhanced Feed › Version |
| Top stories, Top stories card, Top stories in your feed (`top_stories`, `top_stories_card_choice`, `top_stories_feed`) | Your feed › Topics (top group) | Your feed › **Top stories** (January 2027) |
| Add from your reading (`reading_auto_add`) | Your feed › Topics | **Interests & learning** (January 2027; same key) |
| Muted words (`muted_words`) | Your feed › Muted words | Your feed › **Muted** (words listed with Unmute) › Muted words; a story's "Mute words…" still opens Muted words on its own |
| Muted outlets, topics, people (`learning_v2` mutes) | Interests & learning › Your interests › Muted | Your feed › **Muted** (and muted publications in Publications › Muted) |
| Followed people, teams, places (`learning_v2` pins) | Interests & learning › Your interests › Following | Your feed › **Topics, people & teams** (chips; outlets in Publications › Outlets you follow) |
| Topics (`sources`, Google News kind) | Your feed › Topics | Your feed › **Topics, people & teams** (renamed; one kind of follow with a card's Follow topic) |
| "Don't show stories from X" | RSS story: feed switched off; Google News story: outlet muted in Your interests | Always mutes the outlet by name and website (Google News included) and switches off a matching feed; listed as "Muted from a story". On a website with several outlets (bbc.co.uk) only that outlet's section |
| Reset all learning | Forgot follows and mutes too | Keeps follows and mutes |

### Search

Every option (`SettingsOption` in `SettingsCatalog.kt`: its page, its stored keys and extra search
words) has a search entry; titles and summaries come from an exhaustive `when` in
`SettingsSearchScreen`, so an option can't be added without one, and `SettingsCatalogTest` checks
that every page with settings and every stored key is covered. Each result shows its breadcrumb
("Look › Glass & wallpaper"). Picking one opens its page on top of search and highlights the row
(`SettingsHighlight`, `Modifier.searchTarget`): once the page has arrived the row is scrolled into
view and flashes twice in the primary colour. Colours is left out of search while its group is
hidden, and so is every row hidden while it doesn't apply (`SettingsShown`, below).

### Rows that don't apply (January 2027)

Per DESIGN.md 4.7 a row that depends on another setting **on the same page** is hidden, not greyed
out: it slides away (`ExpandAndShrink`: expand/shrink + fade), keeps its stored value, and search
leaves it out (`SettingsShown.hidden`, JVM-tested in `SettingsCatalogTest`). Top stories card and Top
stories in your feed (while Top stories is off); Glass style (while the feed's own glass is off);
Background opacity and its Glass group (while no glass is on, own or the launcher's); live wallpaper
frame rate (while the capture is off).

When the blocker is **outside the page** the row stays visible, says why in its grey line, and a tap
fixes it: live wallpaper capture without Shizuku running opens Shizuku (its download page when it
isn't installed); Language on Android 12 opens the phone's language settings.

Still disabled, as DESIGN.md allows: permission rows once allowed (Open from launcher, Greeting's
contacts, the setup pages), busy or done buttons (Check for updates, Download while loading or
downloading, What's new while loading, Backup export/import while running, Test picture sources while
running), Add a team at the maximum, fields not valid yet (add a topic, feed, muted word, OPML Add).
Two read-only rows stay grey without a tap: Background opacity while the launcher sends its own
("Set by your launcher: 60 %"; changed in the launcher) and Other launchers' "One UI Home, Pixel
Launcher" note (information, not a setting).

### Your feed vs Interests & learning (January 2027)

The principle: **Your feed is what you chose; Interests & learning is what the feed worked out**
(Follow promotes something learned into Your feed; Less and Mute turn it down). Every follow and
every mute is a choice, so each has exactly one home in Your feed, and Interests & learning only
links to them ("Your follows and mutes"). Mirrors (Publications › Muted, the counts) read and write
the same store as the Muted page (`FollowsAndMutes`, JVM-tested in `FollowsAndMutesTest`), so they
can't disagree.

- **"Don't show stories from X"** (`FeedLearning.notInterested`, `FeedStore.muteFromStory`) does one
  thing wherever the story came from: it mutes the outlet by name (`p:`) and by website (`w:<host>`,
  a key the learning never scores, checked only for a mute), so its Google News stories disappear
  too, and switches off any publication of it that is on (same feed, same name or same site);
  which feeds it switched off is remembered (`story_muted_sources`), so Unmute switches them back on
  and switching one back on unmutes the site. It is marked "Muted from a story" (flag `s` on the
  interest). Before, an RSS story only switched its feed off and a Google News story only muted the
  outlet, listed in Your interests › Muted with no label.
- **Muting an outlet, not a website** (January 2027, Alex: muting a BBC News story also hid BBC
  Sport). Most websites are one outlet and are still muted whole (`p:<name>` + `w:<host>`). A website
  that carries several outlets or sections is muted one section at a time (`Outlets`): the outlet is
  its name plus the host and first meaningful path section (`w:bbc.co.uk/news`, `w:theguardian.com/film`;
  edition parts such as `/uk/` are skipped). Its name is muted too unless the name is only the
  website's brand ("The Guardian", Google News' "BBC"), which would cover every section; such a row
  is labelled with its section ("The Guardian · Film"). A Google News story with no known section
  (its article not resolved yet) mutes only its own outlet name, never the whole website. A story is
  hidden when its outlet name matches (normalised: case, punctuation, a leading "The", a trailing
  ".com"; "BBC Sport" never matches "BBC News", and neither matches plain "BBC") or when its feed's
  website or article address is under a muted section. Only that outlet's publications are switched
  off (same section, or the same distinct name). A website is multi-outlet when it is on a small
  built-in list (bbc.co.uk, bbc.com, theguardian.com, telegraph.co.uk, independent.co.uk,
  thetimes.co.uk, dailymail.co.uk, nytimes.com, cnn.com) or the data says so: your publications on
  it have different names or sections, or stories arrive from it under distinct outlet names ("BBC
  News" and "BBC Sport"; spellings of one name such as "BBC" and "BBC News" don't count). There is
  no "whole website" option: you mute another section from one of its stories. **Migration** (once,
  `outlet_mutes_migrated`): a whole-website mute from 1.1.x on a multi-outlet website becomes the
  outlet it was muted from when that is known (the publication it switched off, or the outlet's own
  distinct name muted with it); otherwise it stays exactly as it was. Tested in `OutletsTest`.
- **One kind of follow** for topics: Topics' chips and a card's "Follow <topic>" both add the Google
  News topic and follow it in the learning; unfollowing either way does both (`FeedStore.followTopic`
  / `unfollowTopic`).
- **Migration**: nothing is converted or lost. Existing mutes show in Muted (and Publications ›
  Muted), existing pinned people, teams and places in Topics, people & teams, pinned topics without
  a Google News topic as topic chips, pinned outlets in Publications › Outlets you follow. Reset all
  learning now keeps follows and mutes (`InterestModel.keepChoices`), and backups carry them.

## Colours

Default: **System**. The system's Material You tonal palettes (`android:color/system_{accent1,accent2,accent3,neutral1,neutral2}_*`), read through the Context the screen is drawn in and re-read on every configuration change, mapped to Material roles exactly like Origami's `toComposeColorScheme` (`SystemColorScheme.kt`). Origami's accent option "System" does the same, so on System all three apps show identical colours.

Opt-in: **Use launcher's colours** (`pref_colourSource` = `launcher`). The Colours choice appears only while Origami is the default home app (checked on every resume and when Origami broadcasts `COLORS_CHANGED`); otherwise it is hidden and System is used. The stored choice is kept, so it comes back by itself when Origami is home again. Origami publishes its scheme through origami-core `LauncherColors` (provider `dev.dawnofwar911.foldlauncher.colors`, `getScheme`); an Origami that doesn't publish one leaves the app on System, silently (no note; the choice still shows as picked). Code: `LauncherColorsPayload.kt` (pure decision + payload decoding, JVM tests), `LauncherColorScheme.kt` (reader, Compose scheme).

Where: Look › Colours (first group): a radio group, System ("Your wallpaper colours (default)") and Use launcher's colours (the label only, no summary or note). It colours the feed (standalone and as the -1 page) and the settings.

## Audit (December 2026)

Every setting the old single page had, and what happened to it when it became categories (the
first reorganisation; where each one is now is under Structure). Pref keys of settings that stay are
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
| Glass needs the live wallpaper capture | Glass on (own or the launcher's), a live wallpaper on this or the other screen, capture off | Turn on: switches it on (asking Shizuku's permission if needed); without Shizuku running, opens Look › Glass & wallpaper |
| Football has no teams | Football pill on, no team picked (the strip shows nothing for it) | Pick teams: opens Top strip › Football › Add a team |
| Weather needs your location | Weather pill on, no approximate location | Allow: Android's prompt |
| Sources keep failing | A switched-on source failed in 2 refreshes in a row (`SourceHealth`; a refresh where every source failed is offline and counts for none; `source_failures`) | Switch off |

## First-run setup

`setup/SetupActivity` + `SetupScreen`: swipeable steps (a `HorizontalPager`, Back/Next, Skip, a
step indicator whose current step is a wider pill) built from the settings components, so it looks
like settings. Steps: Welcome; Topics and publications (the Your feed chips card: broad suggestion
chips, none pre-selected, and publication switches, all off; with nothing picked the first feed is
the edition's top stories); Top strip (football with its teams picker, F1, weather, all off on a new
install; the teams row and the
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

## Update channel

About › Updates › **Update channel** (segmented buttons; in search as "Update channel", keywords
stable, nightly, release, beta) picks where the in-app updater (`update/`) looks:

| Channel | Source | Asset |
| --- | --- | --- |
| **Stable** (default) | GitHub's latest release that is not a pre-release or draft, tag `v*` (`/releases/latest`) | `EnhancedFeed-<version>.apk`; its build number (versionCode) and commit are in a hidden `<!-- build: N sha: abc1234 -->` line in the release notes |
| **Nightly** | the rolling `feed-nightly` pre-release (every merge to main) | `EnhancedFeed-main-<build>-<sha>.apk` |

Stored as `update_channel` (`stable` / `nightly`) in the `app_updates` preferences; no stored value
(a fresh install, or an install from before channels) means Stable. Switching drops what the old
channel found (and a downloaded but uninstalled APK) and checks again at once. Builds are compared
by build number (versionCode), never offering a downgrade: on Stable, a later build is offered, the
same build is up to date, and an installed build later than the stable release (a newer nightly)
shows "You're ahead of the latest stable release" and offers nothing until a stable release with a
higher build number is out. Nightly keeps the nightly rule (a later build of a different commit).
The installer also refuses a downloaded APK whose versionCode isn't above the installed one. A stable
release without the build line is never offered. What's new strips the build line from the notes.
Logic in `UpdateVersion` (`Channel`, `verdict`, `parseStable`, `installAllowed`), JVM-tested in
`UpdateVersionTest`.

## Share to Feed

Not a setting: "Save to Feed" appears in other apps' share sheets for shared text with a link
(`share/ShareToFeedActivity`). Its sheet has **Save story** (adds the link to Saved stories, which
Your feed › Saved stories and the strip's Saved pill show; already saved: says so) and **Add
publication** (enabled once the site's RSS/Atom feed is found and checked; a feed you already
follow says so; adding it is the same as Publications › Add by link). Without a link it says so
and closes.

## Match reports

### Topics, people & teams: follow kinds

A topic is stored as free text (a Google News search), so the app doesn't know on its own that
"Tottenham Hotspur" is a club and "Electric cars" a subject. `FollowKinds` works out each followed
topic's kind (person, team, company, product, place, name or topic); first answer wins:

1. **Your choice**: Move to Topics / Move to People & teams on the chip (`follow_kind_overrides`).
2. **A query** ("Jaguar I-Pace OR electric cars", quotes, brackets, `site:`, `-word`): a topic, never looked up.
3. **Wikidata** (`FollowKindsRunner`): the name is searched (`wbsearchentities`, English, then the
   edition's language). **A general concept first** (`FollowKinds.readings`): Wikidata writes common
   nouns in lower case ("gaming", "space", "football", "technology") and proper nouns with a capital
   ("Gaming" the Austrian town, "Space" the 2014 game); a chip is always capitalised, so its case says
   nothing. When a result matches the name exactly as a concept, the name is that topic, unless the
   leading proper noun of the same name (the first of two with a kind) is a person, a team or a
   company ("Jaguar" the marque beats "jaguar" the cat; "Tesla"). A place, product or anything else
   with the same name never beats the concept, so Gaming, Space, Football, Technology, Rugby or Golf
   are topics, not a town, a game or a product. With no concept, the best match (an exact label or
   alias, then one that starts with the name, in Wikidata's order; disambiguation pages skipped)
   gives its "instance of"
   (P31) classes, followed up "subclass of" (P279) at most 3 levels to a known class: human →
   person; sports team / club / national team / Formula One team → team; company, business, brand,
   car maker → company; product, car model → product; city, town, country, region → place; league,
   competition, sport, taxon → topic. A league that is also a company stays a topic. A name ending
   in a sport ("McLaren F1", "England football") prefers a team among the top three matches, then
   tries "<name> team", "<name> national <sport> team" and "<name> Racing", so McLaren F1 is the team
   (not the road car) and England football the national team. "Jaguar" is the car marque (a
   company beats the animal concept), unless it is clearly the team ("Jaguar Formula E"). Answers
   kept by older rules (`FollowKinds.LOOKUP_VERSION`, 2 since January 2027) are asked again after
   the update, people and teams aside.
   Keyless and free: at most 30 requests per name, an hour's pause after a 429/403. **Ahead of
   time, never when the page opens** (`FollowKindsRunner`, `FollowKindsJob`; limits in
   `FollowKinds.namesAllowed` / `jobsFor`): a one-off JobScheduler job after an update or the first
   launch (`FollowKindsJob.onAppStart` from the app's start and `MY_PACKAGE_REPLACED`; a Wi-Fi job
   straight away plus an any-network job 15 min later, whichever runs first does up to 40 names;
   Lighter feed on keeps it to Wi-Fi); after each refresh for names not looked up yet (40 on
   Wi-Fi, 1 on mobile data, none with Lighter feed on; any left wait for the Wi-Fi job); and at
   once when you follow a topic (`FeedStore.followTopic` → `lookUpNow`, one name on any network,
   ahead of any batch). Batch requests go one every 1.2 s, a just-followed name's 0.3 s apart. The
   Add field waits up to 1.5 s (`FollowKinds.ADD_WAIT_MS`) for the lookup before adding the chip,
   with no spinner (the field keeps its text and the Add button is off meanwhile), so it lands in
   the right section first time. Each name's answer (and each class's kind) is kept for good in
   `follow_kinds` (`fold_feed`; not in backups, shown only by length in debug logs); a lookup cut
   short is not kept and is finished next run.
4. **The learning**: a name it has read in stories as an entity is a *name*: it knows it's a name,
   not what kind, so it stays in Topics.
5. Otherwise a **topic** (or *not looked up yet*).

**Where a chip shows** (`FollowKinds.placement`, `FollowsAndMutes.placements`): by its kind as
above, except a name still waiting for Wikidata, which is placed straight away, silently, by a
cheap local guess (being looked up or not; there is no "Sorting…" state or indicator since
January 2027): a name ending in a sport ("McLaren F1") or one you already follow as a name in
People & teams, otherwise where the learning puts it (Topics). If Wikidata's answer differs, the
chip moves to its section: while the page is open it slides there (300 ms, no bounce) and the
chips around it slide to close the gap and make room (`ChipMotion`: the chip's content is kept
across both sections, `movableContentOf` + `animateBounds` in a `LookaheadScope`), so nothing
pops; the page always opens in its final layout, so a move only animates while you watch. A chip
you just added fades in (195 ms) and the cards resize smoothly.

Only **person** and **team** go in People & teams. A person, a team, anything you moved there, and a
company are also followed by name in the learning (the name's entity keys pinned, labelled with the
topic; unfollowing the topic unfollows them), so the ranker and the match-report filter know them.
Moving a chip to Topics stops that. Nothing changes in what is fetched.

**Diagnostics**: Developer options › Follow kinds › "How your topics are sorted" lists each topic
with its kind and source ("team · wikidata Q18741", "topic · search query", "company · your
choice"), with Copy. Copy feed diagnostics and the debug logs carry counts only (`FollowKinds.summary`).

Your feed › **Match reports: only teams you follow** (`match_reports_followed_only` in `fold_feed`,
on by default, carried by Backup; `feed/MatchReports.kt`, JVM-tested in `MatchReportsTest`). With it
on, a football match report is hidden unless one of its teams is one you follow; off shows every
report. "Less like this" isn't the tool for this: it cools football as a whole, your team included.

- **A match report**: a scoreline between two names ("Blackpool 2-2 Doncaster", "Bayern 2:1
  Dortmund", "Blackpool 2 Doncaster 2"), "Team v/vs Team" with a reporting word (live, report,
  ratings, highlights, reaction, as it happened…; previews, odds and "how to watch" don't count),
  "Arsenal player ratings vs Chelsea", or, in a football story, a bare score ("Spurs beat Chelsea
  2-1"; not formations, ranges like "3-6 weeks", money or seasons) or "match report" / "player
  ratings". Only in a football setting: a football topic (Football, Premier League, La Liga…), a
  football link (`/football/`, `/soccer/`) or outlet (Football.London, Goal…), or a general sport
  topic, link or outlet (Top stories › Sport, Sky Sports) with at most 12 goals in all and no other
  sport named in the headline, link or summary (cricket, rugby, tennis, NFL, NHL, F1…). Tennis set
  scores never count. Each side scores at most 15.
- **Teams you follow** (`MatchReports.Follows`, built in `FeedRepository.followsOf`): the football
  pill's teams (Top strip › Football, name and short name), topics you follow (Google News searches
  switched on), and interests (people, teams, topics) you follow or the learning likes strongly
  (log score ≥ 0.47, about ×1.6). Competition and generic words are taken out ("Premier League"
  follows no team; "Tottenham Hotspur transfer news" follows Tottenham Hotspur). Names match
  loosely: case, accents, "FC"/"AFC", "Utd" = United, nicknames ("Spurs" = Tottenham Hotspur, "Man
  Utd", "Wolves", "Nott'm Forest"…), and one name inside the other when the shorter one says which
  team ("Tottenham" in "Tottenham Hotspur", never "City" in "Manchester City"). A followed team named
  anywhere in the headline keeps the report too.
- **Where**: `FeedRepository.rerank` filters the ranked cards (the app and the -1 page share it): a
  card goes only when every story on it is a hidden match report (a card with one other story stays
  whole); the Top stories card loses just those headlines and goes below 3. A card already on screen
  goes the same way (`visible`). Hidden stories never show, so they are never seen, skipped or learned
  from. The setting, the football pill's teams, the learning and the sources re-rank at once.
- **Diagnostics**: the debug report's header says how many match reports (stories and cards) the
  last ranking hid, or that the setting is off.

## Team stories in sport topics

A general sport topic gives general news (`feed/SportTeams.kt`, JVM-tested in `SportTeamsTest`;
the Wikidata lookup in `FollowKindsTest`). No setting and nothing on screen: following "Football"
no longer fills the feed with every club's stories.

- **A sport topic**: a Google News topic you follow that isn't a person or a team (follow kinds,
  above, read without the learning's name guess, so "Football" is a sport topic whatever Follow kinds
  shows for it) and whose every word, news words aside ("news", "latest", "transfers", "women's"…), is
  sport vocabulary: Football, Premier League, F1, Formula 1, Cricket, Rugby union, Tennis, Sport.
  "Tottenham Hotspur" or "England cricket" are not. Its sport comes from the same words (football,
  motorsport, cricket, rugby…; "Sport" is any sport).
- **The rule**: a story from a sport topic whose headline names a club (not a national team) is left
  out, unless it names a team you follow (by Wikidata item for a team in People & teams, or by name
  as for match reports: the football pill, topics, Follow on a card, a strong liking) or names three
  clubs or more (a league-wide round-up). League-wide stories, tournaments, transfers overviews and
  national teams stay. A club of another sport doesn't count ("Hamilton" the football club in F1).
  Only that topic's copy goes: the same story from a publication or Top stories still shows.
- **Clubs built in** (`SportTeamsSeed`): about 230 football clubs of the English top four divisions,
  the Scottish Premiership and the top divisions of Spain, Italy, Germany, France, the Netherlands
  and Portugal (Wikidata, CC0, read 2 Jan 2027), each with the names headlines use ("Spurs", "Man
  Utd", "Wolves"; a name that is also a common word or shared by two clubs only in its long form).
  Known from the first ranking, offline, with nothing looked up. A built-in name counts only where
  it ends its run of capitals ("Monaco" in "Monaco Grand Prix" is the race; "Newcastle Falcons" is
  rugby), and a possessive ends a run ("Arsenal's Saka"). Looked-up answers win over them.
- **Which names are clubs**: the names in sport topics' headlines (runs of capitalised words, at
  most 4, from sentence-case headlines; a headline's first word only once it also shows mid-headline;
  names made of sport words and "City"/"United" on their own never) that aren't built in are looked
  up once each on Wikidata after every refresh (`FollowKindsRunner`; the background refresh waits up
  to 4 minutes for them before its job ends, `FeedPrefetch.LOOKUP_WAIT_MS`, so they run while
  Android keeps the process, and it only runs when battery, Battery Saver and Data Saver allow; the same 1.2 s pacing and hour's pause after a
  429/403 as follow kinds; 25 names a refresh on Wi-Fi, 4 on mobile data, none there with Lighter
  feed on; at most 12 requests a name). In a sport topic a name is a team before a place: the search
  results that read like a team ("Liverpool F.C.", "association football club", "Formula One team")
  are checked first, by their P31 classes as for follow kinds; a label or description saying
  "national" makes it a national team. Kept in `sport_teams` (`fold_feed`; not in backups, shown
  only by length in debug logs), at most 3,000 names, oldest first out.
- **Quick and invisible**: nothing is looked up while ranking. A name not looked up yet is not a
  club, so its story shows until it is known. Newly known clubs apply at the next ranking; with
  the feed closed and no view held the stored view is ranked again at once, and a feed on screen
  never changes under you. Left-out stories are filtered before ranking, so they are never seen,
  skipped or learned from, and strict dedupe runs on what is left.
- **Diagnostics**: Copy feed diagnostics (Developer options › Troubleshooting) says how many stories
  the last ranking left out, from how many sport topics, and the clubs known: built in, and looked
  up (with how many names were looked up in all). The background refresh's line says how many team
  names it looked up. Counts only.

## Backup & restore

About › Backup & restore writes one JSON file (`feed/Backup.kt`, `"format": "enhanced-feed-backup"`,
`"version": 1`) with: `app` (versionName, versionCode), `exportedAt`, `settings` (file → key →
value, only the keys in `Backup.SETTINGS`, each with its type: the strip switches and order, text
size, edition, reading font, line spacing, high contrast, lighter feed, haptics, background opacity, time format, temperature unit, muted words, match reports, Top stories in your feed, the Top stories card's choice, Add from your reading, glass background,
style, radius and live capture, colours, update channel and daily check, What's new after updates,
health check card), `sources` (topics and publications as stored), `footballTeams` (the football
pill's teams) `savedStories` (`content` `full` or `links`; links-only entries carry the link and
when it was saved) and `choices` (since January 2027: your follows and mutes, each `key`, `label`,
`state` `follow` or `mute`, and `story` for one muted from a story; muted words travel as the
`muted_words` setting). Never in a backup: logins or keys (Enhanced Feed stores none), location, the
learned scores (the rest of `learning_v2`), what you read and what was added from it (`reading_days`, `reading_adds`), hidden and liked stories, caches, first-run and updater state.

Import reads the file (at most 8 MB), refuses one that isn't a backup or comes from a newer schema,
skips any key that isn't whitelisted or has the wrong type, and shows the preview; nothing changes
until Restore. Restoring goes through each store's setters (`FeedStore.importSettings` re-reads its
flows, `FeedPrefs.importValues`, `UpdatePrefs`, `SetupPrefs`), so the feed and settings change at
once. Sources: the backup's list, plus any built-in this version ships that the backup doesn't have
(as it would appear on an existing install). Saved stories: added to the current list, one per
story, newest first. Follows and mutes: added to yours (`FeedStore.importChoices`; only known kinds
of key, at most 2,000), so restoring never unfollows or unmutes anything; an older backup without
them leaves yours as they are. The preview counts them.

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
applies. A detail page's main switch is one switch for TalkBack (its label read with its state);
segmented buttons and the Colours radio rows announce their selection; search results read their
breadcrumb.

## Code

- `FeedSettingsActivity` / `OverlaySettingsActivity`: hosts; `intent(context, overlay, route)` (default
  `SettingsDeepLinks.CUSTOMISE`; any route but `HOME` opens deep-linked), `interestsIntent` (Your interests).
- `ui/settings/SettingsRoute.kt`: the page tree, `SettingsStack` (back stack: `opening(start)` makes a deep-linked
  page the root, two panes), `SettingsSearch`. `SettingsCatalog.kt`: `SettingsOption` (every option, its
  page and stored keys) and `SettingsDeepLinks`. Pure, tested in `SettingsRouteTest` and `SettingsCatalogTest`.
- `ui/settings/SettingsApp.kt`: navigation, transitions, predictive back, two panes.
- `ui/settings/PreferenceComponents.kt`, `PreferenceControls.kt`: Origami's components;
  `PreferenceExtras.kt`: the main switch, segmented and radio rows, page rows and the search highlight.
- Pages by file: `SettingsHome`; `YourFeedSettings` (Your feed, Topics, Publications); `SavedStoriesScreen`;
  `InterestsSettings`; `TopStripSettings`; `FootballTeamsSettings` (Football, Add a team, and setup's
  combined teams page); `LookSettings` (Look, Glass & wallpaper); `LauncherSettings` (Launcher, Other
  launchers); `AboutSettings`; `UpdateSettings` (Updates); `DeveloperSettings` (Developer options,
  `DeveloperOptions`, with `VersionTaps`); `SettingsSearchScreen`.
- `feed/StripOrder.kt`, `feed/TopicChips.kt`: pure, tested in `StripOrderTest` and `TopicChipsTest`.
- `setup/`: `FirstRun`, `WhatsNewGate`, `ReleaseNotes` (pure, `FirstRunTest`), `SetupPrefs`,
  `SetupActivity`, `SetupScreen`, `WhatsNewSheet`. `ui/settings/HealthRules.kt` (pure),
  `HealthCard.kt`, `feed/SourceHealth.kt` (pure; both in `HealthRulesTest`).
- `feed/SavedStories.kt` (`SavedStory`, `SavedStories`: newest first, one per id or link, at most
  500, JSON), `feed/ReadingComfort.kt` (`TextSize`): pure, tested in `SavedStoriesTest`.
  `feed/SaveStoryReceiver.kt`: "Save story" in a story's Custom Tab menu. `ui/Haptics.kt`.
