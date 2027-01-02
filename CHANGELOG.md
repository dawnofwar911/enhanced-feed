# Changelog

All notable changes to Enhanced Feed. Versions follow [Semantic Versioning](https://semver.org/);
every build in between is on the rolling `feed-nightly` pre-release.

## Unreleased

On the rolling `feed-nightly` pre-release only; not in a stable release yet.

### Fixed
- **The same story no longer shows as two cards under two headlines.** An outlet's own feed and
  Google News can give one article different headlines (Android Police's "5 unconventional Android
  keyboards worth trying" came back from Google as "I got tired of QWERTY, so I tried these 5 weird
  Android keyboards"), and the Google copy's link is only known once its picture has been looked up,
  after the feed is built. Now a story with the same picture from the same outlet, published within
  a few hours, counts as one, and the feed checks again as pictures arrive, so a repeat goes even
  while you look. The card that stays keeps its place and takes the subtitle if it had none. Logos
  and placeholder pictures never count, and different outlets' stories are never merged this way.
  Copy feed diagnostics counts "same picture, same outlet" and repeats removed after pictures arrived.
- **Sport topics really give general news now.** Following Football, Premier League or Sport left
  other clubs' stories in, because the app never got to learn which names are clubs when the feed
  only refreshes in the background. It now knows the clubs of the main English, Scottish and
  European leagues from the start, with no network, and keeps learning others during the
  background refresh. Teams you follow keep their stories.
- **General topics are no longer mistaken for places or products.** Topics such as Gaming, Space,
  Football or Technology were sorted as a town, a video game or a name, because a place or a game
  shares the word. They are topics again after the update; a company, team or person of the same
  name (Jaguar, Tesla) is still recognised.
- **Swiping the top strip's pills no longer scrolls the feed.** A sideways swipe on the pills (the
  match, race and weather row under the greeting) moves only the pills; an up or down swipe that
  starts on them still scrolls the page, and the top of the screen no longer darkens as the pills
  reach the end of the row.
- **The pills keep one shade while they slide.** They no longer lighten and darken as they pass over
  the wallpaper behind them.

## 1.2.0 (2 January 2027)

### New
- **A sport topic gives that sport's general news, not every club's.** Following Football, F1,
  Cricket or another sport no longer fills the feed with stories about individual clubs you don't
  follow: league-wide stories, tournaments, transfer round-ups and national teams stay, and the
  teams you follow (People & teams, the football pill) keep their stories. The app learns which
  names are clubs in the background, from Wikidata, a few at a time; nothing to set up.
- **The feed refreshes in the background, like Google Discover.** About every 2 hours, and when you
  unlock your phone after half an hour or more, Enhanced Feed fetches new stories, ranks them and
  gets the top pictures ready, so opening the feed shows fresh stories straight away, with nothing
  loading and nothing reshuffling. While the feed is open it only fetches when you pull down to
  refresh; stories that arrive while it's open wait behind "New stories". It doesn't run while the
  feed is on screen, with Battery saver on, on a low battery, or under Data Saver on mobile data.
  Changing your topics or publications fetches their stories in the background too. Developer
  options shows when it last ran.
- **Your feed is what you chose; Interests & learning is what the feed worked out.** Every follow
  and mute now lives in Settings › Your feed, and Interests & learning links to them ("Your follows
  and mutes"). Nothing you followed or muted is lost: it shows in the new places.
  - **"Don't show stories from X" hides the site everywhere**, wherever the story came from: its
    Google News stories go too, and its publication is switched off if you have it. It's listed as
    "Muted from a story". Before, a Google News outlet muted this way only showed deep in Your
    interests.
  - **Muting mutes the outlet, not the whole website.** On a website with several outlets or
    sections, such as BBC News and BBC Sport, "Don't show stories from BBC News" now hides BBC News
    only, and switches off only BBC News publications; BBC Sport keeps showing. Mute another
    section from one of its stories. Websites with one outlet are muted whole, as before. A
    website you muted before this change becomes the outlet you muted it from where the app can
    tell, and otherwise stays as it was.
  - **New Your feed › Muted**: muted publications, topics, people, teams and places, and muted
    words in one list, each with Unmute, plus "Mute a word or phrase". Publications has a **Muted**
    group (the same list) and says "6 on · 1 muted".
  - **Topics is now Topics, people & teams**, with the people, teams and places you follow as
    chips. Following a topic from a card adds it to your topics, and the other way round.
  - **New Your feed › Top stories** page for Top stories, the Top stories card and Top stories in
    your feed.
  - **Add from your reading** moved to Interests & learning. **Your interests** lists only what the
    feed learned, each with Follow, and Less, Mute and Reset in its menu.
  - **Reset all learning keeps your follows and mutes**, and backups now include them.
- **People and teams you follow as topics move to People & teams.** Topics, people & teams now
  has two sections, **Topics** and **People & teams** (was "People, teams & places"). A topic that
  is really a person or a sports team (a club, a national team, an F1 or Formula E team), such as a
  football club you added as a Google News search, moves to People & teams by itself; companies,
  brands, products and places stay under Topics. The app works it out from the stories it has
  already read and from Wikidata (free, no account; each name is looked up once, on Wi-Fi or very
  sparingly on mobile data, and the answer is kept). Long-press a chip to move it yourself ("Move to
  People & teams" / "Move to Topics"); your choice always wins and is in backups. Nothing changes in
  what is fetched: every chip keeps its Google News search. A person or team (and a company) is
  also followed by name, so the feed and the match-report filter know it. Developer options shows
  how each topic was sorted and why.
- **Top stories stay, in the card and in the feed, and never twice.** On Automatic the Top stories
  card no longer hides once the feed knows you: it stays as a compact card of 3 headlines a little
  further down (installs set to Automatic get it back; Always show and Off, including Off from the
  card's menu with Undo, work as before). With Top stories in your feed on, a few top stories are
  spread through the feed, weighted by what you read, and at least one card in about ten is one, so
  the feed is never purely personal.
- **No duplicates.** A story in the Top stories card never also shows as a feed card, and the same
  story from two outlets, two Google News feeds, a related search and your own source, or with a
  near-identical headline shows once; your own sources keep their copy. A story you saw in the card
  doesn't come back as a feed card later in the session. Copy feed diagnostics counts duplicates
  removed by reason.
- **The feed gets more personal as it learns you, like Discover.** How well the feed knows you
  (strong long-term interests and days of reading) now decides how much generic news it carries.
  The **Top stories card** is full while the feed is new, then shorter and further down (it no
  longer hides by itself, see above); Settings › Your feed › Topics › **Top stories card**
  is now Automatic (the default), Always show or Off, and your own choice always wins. Top stories
  in the feed that match nothing you read count for less as it learns, while ones about your
  interests rank as usual.
- **Exploring, smattered through the feed and related to what you read.** Instead of every 8th
  card, about one card in five (new feed) to one in six or seven (once it knows you) explores, at
  varying positions and never two together. Two in three are **related** to what you read (a name
  that keeps turning up next to one you follow, marked "Because you read about X"), one in three is
  **new for you**. Why this story says "Exploring: related to X" or "New for you".
- **Related topics.** The feed notes which names and topics turn up together in what you read and
  their related coverage, and after a refresh runs a few free Google News searches for related ones
  you don't follow yet (at most 6, plus up to 3 for interests of yours that your sources barely
  cover, each at most every 6 hours; none with Lighter feed, fewer on mobile data). Reading them
  teaches the feed as usual, and ones you keep reading are added from your reading. Kept on the
  phone; Reset all learning clears it. Copy feed diagnostics shows the learning maturity, the
  generic share, exploring counts and the searches run.
- **Match reports only for teams you follow.** Football scores and match reports of teams you
  don't follow ("Blackpool 2-2 Doncaster", "LIVE: X vs Y", "X player ratings vs Y") no longer fill
  the feed, while your own teams' reports still show: the teams in the top strip's football pill,
  topics you follow, and teams you follow or read a lot about in Your interests. Names match loosely
  ("Spurs" and "Tottenham Hotspur", "Man Utd", "FC" and accents ignored). Only football stories
  count, so cricket, rugby or tennis scores and other numbers are left alone. A card stays when it
  has any other story. Turn it off in Settings › Your feed › **Match reports: only teams you
  follow** to see every report. The debug report says how many were hidden.
- **A new install starts neutral and learns from you.** Nothing is followed out of the box: no
  built-in topics, every built-in publication switched off (offered in setup), no pinned interests
  or boosted outlets, and the top strip's pills off until setup turns them on. The first feed is
  **Top stories in your feed**: your edition's Google News headlines and sections, ranked like any
  other story, plus any broad topics you pick in setup (World news, Business, Technology, Science,
  Sport, Entertainment, Health). While it is new about every 5th card explores, so the feed samples
  widely while it learns. Existing installs keep everything they had.
- **Added from your reading.** A topic, a name or an outlet you keep reading (a strong long-term
  interest, read on 3 or more days in two weeks) is added to your topics or publications for you,
  marked "Added from your reading", with a one-time "Added X to your topics" and Undo. An outlet's
  RSS or Atom feed is found from its homepage (on Wi-Fi, after a refresh); without one the feed just
  keeps favouring it. At most one topic and one publication a day; after 10, or with Settings › Your
  feed › Topics › **Add from your reading** off, they are suggested instead (a card in the feed and
  under "From your reading" in Settings: Add, Not now for 30 days, Never). Removing one keeps it
  from coming back for 90 days.

### Fixed
- **Topics no longer hop from Topics to People & teams.** The first time you opened Topics, people &
  teams, chips showed under Topics and then moved to People & teams one by one as the app worked
  out what each was. Topics are now sorted in the background ahead of time: once right after an
  update or the first launch (on Wi-Fi, or on mobile data after a short wait for this small one-off
  batch; Lighter feed keeps it to Wi-Fi), after each refresh for anything new, and straight away
  when you follow a topic. Opening the page no longer looks anything up. A topic you add from the
  field waits up to a second and a half for its answer (no spinner), so it lands in the right
  section first time. Sorting is quick and invisible: there is no "Sorting…" group. In the rare
  case a topic isn't known yet, it goes straight to the best guess (a name ending in a sport, a
  name you already follow, what the feed has learned), and if the answer turns out different the
  chip slides smoothly to its section, with the chips around it sliding to make room.
- **Short choices look the same as in Origami.** Segmented buttons (Text size, Font, Line spacing,
  Time, Temperature, Glass style, Muted words › For, Backup's saved stories, Update channel) are now
  joined, filled buttons: the one you chose is filled with the accent colour and keeps its tick, the
  others sit on a soft grey, and any note sits under them. Top stories card (Automatic / Always show
  / Off) is now one of these rows instead of a pop-up list. TalkBack still reads each as a choice
  and says which is selected.
- **Follows the shared design language** (origami-core DESIGN.md, now linked from docs/DESIGN.md):
  the "New" mark on suggested topics and new publications is plain grey text instead of a coloured
  tag, and Cancel in the Updates sheet is a text button beside Download.
- **Settings that don't apply slide away instead of sitting greyed out.** Top stories card and Top
  stories in your feed hide while Top stories is off; Glass style and Background opacity hide while
  glass is off (opacity stays while your launcher's glass is on). Each comes back with the choice
  you had, and search no longer offers a hidden one (the live wallpaper frame rate too, while the
  capture is off). Where the fix is outside the page, the row stays and fixes it when you tap it:
  the live wallpaper capture opens Shizuku (or its download page) when Shizuku isn't running, and
  Language on Android 12 opens the phone's language settings. Cancel in a list of choices and
  "Release page" in What's new are now text buttons, as elsewhere.
- **Choice buttons never cut their labels.** On the cover screen the Top stories card's buttons read
  "Autom…" and "Always sh…". They are now **Auto / Always / Off**, the grey line under them just
  says "3 headlines · shrinks as the feed learns you", and Top stories and Top stories in your feed
  have one short line each. Other choice buttons got shorter labels where a language needed it
  (Glass style is Standard / Liquid; "12 h" instead of "12 hours"; shorter words for Default,
  Forever and Full details in some languages). If a label still wouldn't fit, at a large font size
  say, the row becomes a normal list choice (it shows the value and opens a sheet) instead of
  cutting the text.
- **The feed no longer swaps its stories under you.** Opening the feed showed one set of cards, then
  a rebuild a second later and a background refresh a few seconds after that each swapped in another.
  Now the last built feed shows at once and stays put while you look: repeated open calls change
  nothing, at most one background refresh runs per open (open, timer and pull merged into one), and
  what it brings waits behind the **New stories** pill at the top until you tap it. What you have
  seen only reorders the next view, built while the feed is closed. Copy feed diagnostics counts
  open calls and refreshes coalesced and rebuilds deferred.

### Internal
- **CI builds only what can reach the app.** A pull request or push that changes only docs
  (docs/, Markdown, LICENSE/NOTICE, issue templates; an allow-list, anything else builds) passes in seconds without building, and one
  that changes only tests runs the unit tests without building an APK; neither publishes a new
  `feed-nightly`. Everything else builds as before (docs/PLAN.md "CI: what builds").
- **Tests: edit before you add.** The test suite follows the testing rules shared with Origami and
  Enhanced Glance (origami-core TESTING.md; linked from the README and docs/PLAN.md) and was audited
  against them (docs/TESTS_AUDIT.md): 580 tests in 76 files became 553 in 75 with nothing left
  unchecked. The ranker's hand-written cases that repeated the regression fixture run from it, the
  ranker's and Top stories' tests each sit in one file, one-rule-many-inputs tests became tables, and
  single checks moved to their class's file.

## 1.1.4 (1 January 2027)

### Fixes
- **The Updates sheet rises once.** About › Updates › Download and install used to open the sheet
  short with "Loading the changes…", then jump up (and overshoot) when the list arrived. The row now
  says **Checking what's new…** while it fetches (at most 3 seconds), and the sheet opens already
  filled, straight to its final height. If GitHub is slower than that, it opens with the release
  notes and says so; the list is kept when it comes, so opening again is instant. What's new and the
  sheet after an update are fetched first the same way.

## 1.1.3 (1 January 2027)

### Changes
- **The feed's glass matches Origami's.** Liquid glass cards and pills now have Origami's own liquid
  layers (frosted fill, soft top gloss, inner glow, fine rim and corner highlights) instead of a
  brighter rim only. When the launcher sends its glass texture, the feed draws the same grain over
  its glass and cards: Origami's paper grain or film grain, at the launcher's strength. This needs
  an Origami build that sends the texture; diagnostics show what is drawn ("drawn=").
- **Motion log and Copy feed diagnostics moved to Developer options.** About & troubleshooting's
  Troubleshooting now has just Share debug logs (and Developer options once you've tapped Version
  seven times). **Show developer options** is now at the top of that page: turning it off hides the
  page, turns the motion log off, takes you back to About & troubleshooting, and the seven taps start
  again from the beginning.

### Fixes
- **Lawnchair's setup steps are honest.** Stock Lawnchair lists only feed apps on its built-in
  whitelist, so Enhanced Feed isn't in its Feed provider picker (only Google is) until you turn on
  `pref_ignoreFeedWhitelist` in its debug menu. Setup, Settings › Launcher and the health check no
  longer say "choose Enhanced Feed" in Lawnchair as if it just works: they give those steps, and the
  plain picker steps are for Neo Launcher, which lists any feed app.
- **The Updates sheet is readable.** On a nightly it lists each change once, by its pull request's
  title with its number, commit and age, instead of every raw commit (each change appeared twice,
  once as "Merge pull request #… from …"); version bumps are left out, and a change made straight on
  main shows its first line. A stable update lists the release notes of each stable release since
  the one you have, with their headings, bullets and bold, and What's new after a stable update
  shows its notes the same way (long bullets were cut at their first line). When GitHub can't be
  reached, the release notes still show.
- **The top strip's pills scroll edge to edge**: the row no longer ends in a flat cut before the
  screen edge; the first pill still lines up with the cards and the others slide off the edge of the
  screen, in the wide two-column layout and on the launcher's feed page too. A pill's text is never
  cut short inside it.

## 1.1.2 (1 January 2027)

### Changes
- **A much smaller app: Translate now uses your translation app.** The built-in translator (Google
  ML Kit) made up about 17 MB of the app's 24.5 MB download, so it's gone. "Translate" is still in a
  story's menu: it sends the headline and summary to your phone's translation app (such as Google
  Translate), or, if you don't have one, opens the article in Google Translate's web page in your
  browser, in the app's language. It shows on stories whose feed or Google News edition is in
  another language than the app; regional editions work as before.
- **Look › Reading & touch** no longer has "Download languages on mobile data" or "Remove downloaded
  languages". Languages the old Translate downloaded (about 30 MB each) are deleted the first time
  the updated app starts.

### Fixes
- **Tapping the version to show Developer options keeps up with your taps.** The "n taps away"
  messages queued up one behind another, so they lagged behind the taps and looked like more were
  needed. Each message now replaces the last straight away, and once Developer options are on you
  get one "enabled" message; tapping on doesn't stack more behind it.
- **Copy feed diagnostics**: the publisher pages line now says how many pages **answered Chrome
  headers after refusing the old app UA** (the order pages are tried in since pictures moved to the
  old app UA first); it had the two the wrong way round. The Google lane line now says what is
  waiting to retry: Google News links whose publisher URL isn't found yet, and stories whose
  picture lookup failed.
- **Pictures are back on most cards.** In 1.1.1 a story looking for its picture could wait behind
  the Top stories lookups (which go one at a time), so most cards gave up waiting and showed as
  text only; only stories whose feed already came with a picture kept one. Finding a Google News
  story's article now has its own queue and never holds up the other pictures. When Google is
  refusing the phone's requests, those lookups pause for 15 minutes at first (longer only while it
  keeps refusing) instead of six hours.
- **Nothing is given up on for good**: a picture or article that couldn't be fetched (no signal,
  a page that didn't answer, Google saying no) is tried again later, waiting a little longer each
  time, instead of being remembered as "no picture". Lookups that failed in 1.1.1 are tried again.
- **The same story no longer shows twice.** A story on one card isn't repeated on a later card
  when it's the same article (the publisher's link, including the one behind a Google News story)
  or the same headline.
- **Copy feed diagnostics** (and the shared debug logs) now has **pictures** lines: how many cards
  have a picture, how the Google News lookups went (found, remembered, failed, refused) and why any
  were skipped (paused, hourly limit, waiting to retry), Google refusing the news feeds themselves,
  and the last error with its time. Kept on the phone, so a report shows them even long after.
  Counts, reasons and website names only, never a headline or a link.
- **Pictures for more Top stories.** Finding a Google News story's picture no longer gives up when
  several are waiting: stories wait their turn, the cards on screen and just below first, and one
  that had to wait is asked for again once there's room. A picture that turns up after its card
  showed as text appears the next time the card comes back into view, so cards never jump while
  you're reading. Up to 60 lookups an hour now (was 30), spent on what you're about to see.
- **Pictures from sites that turn the app away** (such as Sky News): page requests now look like a
  phone browser's, and when Sky News still refuses, the picture comes from its own news feed.
- **Nightly builds show the version they follow**: About now reads e.g. "1.1.1-2b9a32a" instead of
  "1.0.0-…".
- **Copy feed diagnostics** has a **pictures queued for later** line, and counts pictures taken from
  a publisher's feed after its page refused.
- **A picture that arrives late shows up in its card** when the card is below the top of the screen:
  it opens smoothly to make room, and only the cards below it move. Cards at the top, where you're
  reading, still wait until they're off screen, so the text you're reading never jumps.
- **More Sky News pictures when its site turns the app away**: its own news feed is now matched even
  when Google words the headline a little differently or the link has changed.
- **After a nightly update, only the Updates sheet opens**, listing the changes since the build you
  last saw, in the same layout as the Updates page. The older "What's new" sheet (which could show
  an old stable release's notes first) now opens only after a new stable release, and never both.
- **Top stories' pictures, found in batches.** Instead of one Google lookup at a time, the feed now
  asks Google about up to 16 stories in a single request, nearest the screen first, a batch every
  ten seconds or so while cards are waiting.
- **Test picture sources** (now in Settings › About & troubleshooting › Developer options): tries every way
  of finding a story's picture once on a few current stories and shows what worked, how long it
  took and what went wrong. The result is added to Copy feed diagnostics.
- **Pictures from more sites that turn the app away**: a site that refuses the phone-browser
  request is asked once more the way older versions asked, and the way that works is remembered.
- **Cards stay text less often**: a card that was at the top of the screen when its picture arrived
  now takes it when you open the feed again or pull to refresh.
- **F1 result in the top strip, for a week**: after a race its result shows for up to 7 days, then
  nothing until the next session's countdown. A new season with no races yet no longer stops the
  app from finding last season's result (so the final race's result shows in its week even across
  New Year).
- **Copy feed diagnostics** says exactly what a refused Google request got back (status, where it
  was sent, size and page title), which picture sources are on, and how many batches were made.
- **Picture sources chosen from the phone's test**: Google's batched lookup stays the way Top
  stories find their articles. Reading Google News's own web pages is gone (Google refused it every
  time), along with its setting and its row in the test. Publisher pages are now asked the way
  older versions asked first (just as many answer, and faster), with the phone-browser request as
  the retry when a site turns that away; whichever works is remembered per site.
- **Bing News fills the last gaps, on by default**: only when a story's own page turns the app away
  (and, for Sky News, its own feed has nothing) or has no picture, the picture is looked up in Bing
  News by headline. It now finds Top stories too: Google's " - Publisher" ending is left out of the
  search, quotes and punctuation don't count, the same story must share at least 60% of its words,
  a copy from the story's own publisher is preferred, and with no close headline it searches that
  publisher's site, then the headline exactly as Google gave it. It can be turned off in
  Settings › About & troubleshooting › Developer options (see below).
- **Picture source tools moved to Developer options**: Test picture sources and the Bing News
  switch are no longer in About & troubleshooting. They're on a new hidden page, **Developer
  options**: tap **Version** (Settings › About & troubleshooting) seven times and it appears under
  Troubleshooting; its "Show developer options" switch hides it again. Bing News stays on. A test's
  result is still added to Copy feed diagnostics once a test has been run.

## 1.1.1 (1 January 2027)

### Fixes
- **New stories at the top appear in place**, like Google Discover: when new stories arrive while
  the feed is at (or very near) the top, they slide in above the cards you're looking at, with no
  "↑ New stories" pill. The pill is now only for when you've scrolled down into the stories; tapping
  it still jumps to the top and shows them, and scrolling back to the top yourself shows them too
  and takes the pill away. The pill no longer sits over the greeting: it only floats just under the
  status bar, once the header has scrolled away.
- **Pictures for Top stories**: stories from Google News (Top stories and its sections, such as
  World news and Sport) now get the publisher's picture, as your own publications' stories do. When
  one of your publications has the same headline, its picture and link are used straight away;
  otherwise the feed finds the publisher's article behind Google's link, the way Google News's own
  web page does (one at a time, a few a minute at most, remembered on the phone so each story is
  looked up once), for the cards about to show only. The story then opens the publisher's page
  directly, and shows the publisher's icon. When the article can't be found, the card stays text
  only, as before.

## 1.1.0 (1 January 2027)

### Updates sheet: what changed since your build
- **About › Updates › Download and install** now opens an **Updates** sheet first, like Origami's:
  "Build #390 → #394" (or "1.0.0 → 1.1.0" between stable releases), then a card for every commit
  between your build and the new one, newest first, merges included: the commit title, "by
  <author> • <short commit> • <age>" and its first body line in grey. Tap a card to open the commit
  on GitHub. **Cancel** or **Download update** (download, checks and install are unchanged).
- The list comes from GitHub's public compare API (no account): your build's commit against the
  offered nightly's, or release tags on the Stable channel. It is cached, so opening the sheet again
  costs nothing. When GitHub's limit is reached, you're offline or it's a build of your own, the
  sheet shows the build numbers and the release notes instead, with a line saying why.
- The sheet's new text in German, French, Spanish, Italian, Brazilian Portuguese, Dutch and Polish
  is a machine translation (corrections welcome).

### Fixes
- The three-dot menu's **Settings** now always opens the settings home. Opened over the launcher's
  -1 page it could come back on the page you last left open (say Look › Glass & wallpaper) if
  you'd left settings with Home rather than back. Customise still opens Your feed, and the other
  shortcuts into settings (Why this story, Mute words, the Saved pill, the update notification)
  still open their own page.

### Fresher refreshes, Discover style
- Pull to refresh now brings fresh stories to the top instead of the same set again. Stories you
  haven't seen come first; ones you've already seen (on screen for a second or more) move below a
  "Seen earlier" line, and leave the feed after you've passed them three times; stories you opened
  leave too, unless the story has moved on (two or more new reports since). When there's nothing
  new, the top of the feed says you're all caught up rather than reshuffling. A pull also asks your
  sources again (it used to reuse what they said up to 10 minutes earlier). What you've seen is kept
  on the phone for 48 hours only, isn't backed up, and Reset all learning clears it.

### Discover-style cards
- **Follow and Not interested from the card**: a story's menu now offers *Follow Lando Norris* (or
  *Following Lando Norris ✓* to stop) and *Not interested in Lando Norris* for the person, team,
  company or place it's most about, and the same for its topic (*Follow Formula 1*), each with Undo.
  They're the same follows and mutes as Interests & learning › Your interests. The site item is now
  worded like Discover: *Don't show stories from BBC Sport*.
- **Sharper pictures**: when a feed only gives a small thumbnail (under about 800 px, or no size),
  the feed reads the article's own picture and uses it when it's bigger, as Discover does. Stories
  whose picture is still small (or whose site only allows small previews) get a compact card with a
  square picture beside the headline instead of a blurry stretched one.
- "Why this story?" and story ages ("5m", "3h", "2d") are now in the app's language.

### Discover-style ranking
- **Top stories**: Google News' own headlines and sections (world, business, technology, science,
  film & TV, sport, health) in your edition, from Google's free public RSS. They never fill the
  feed by themselves: they are where exploring now comes from (about one card in eight, marked
  "Top stories · Science"), and the optional **Top stories card** groups the 3 to 5 biggest
  headlines into one card near the top (its menu hides them or turns the card off, with Undo). A top
  story about the same event as one of yours joins that card as more coverage. Your feed › Topics,
  on for a new install, off on an existing one until you switch it on.
- **Clickbait penalty**: headlines that hold back the point ("You won't believe…", "This is why…"),
  exaggerate ("shocking", "mind-blowing"), shout in capitals, are number listicles or end in "?" or
  "!" rank a little lower (×0.85 down to ×0.7), on the phone. Opening a story and coming straight
  back now nudges its outlet down a little too.
- **Who leads a story**: when several outlets cover one event, a publication about that topic (BBC
  Sport · Formula 1 for a Formula 1 story) now leads over a general one, then your preferred
  source, then the outlet that published first (usually the original report) instead of the newest.
- **Neutral defaults**: a new install no longer switches on Formula 1, Premier League, Game
  development, Electric cars and Android (or the Formula 1, games, cars and Android publications);
  setup and Topics offer them as suggestions. Existing feeds keep exactly what they had.
- Picture and article lookups ask for your edition's language instead of always British English.

### Fixes (1.0.1)
- Weather (the pill and the greeting's temperature) now loads when the feed opens, comes back or
  changes screen, including right after installing or updating the app, on the cover and inner
  screens alike, instead of staying empty or old until a Refresh. The first load after an install or
  update runs in the background, where Android gives no location; the feed now tries again within
  seconds when it opens, remembers the approximate place of the last fix (rounded to about a
  kilometre, on the phone only: never backed up, exported or in a debug report, and forgotten if
  location is turned off for the app), and keeps the weather already shown for up to 3 hours when
  one load can't get it. The debug report gains a "weather:" line saying what the last load did.
- Faster start: a baseline profile for the reader and the -1 page, installed on first launch
  (also for sideloaded builds), so their start-up code runs compiled ahead of time.
- About › Troubleshooting › Share debug logs now also includes your settings (every stored option,
  with secrets, locations and long lists left out) and strips emails and coordinates from the log;
  still one text file through the share sheet, with the app version, phone and Android version.

### Units & formats
- Look › Units & formats: times (kick-off, session and rain times) in 12-hour or 24-hour, and
  temperatures (the weather pill and the greeting) in °C or °F. Both follow the phone by default.

### Backup & restore
- About › Backup & restore: export your settings, topics, publications, football teams and saved
  stories (with their details, or links only) to a JSON file you choose, and import one with a
  preview of what it holds before anything changes. No passwords, keys, location or learning.

### Share to Feed
- Share a link from any app to **Save to Feed**: a small sheet offers Save story (once; a link
  already saved says so) and, when the site has an RSS or Atom feed, Add publication (a feed you
  already follow says so).

### Muted words
- Your feed › Muted words: hide stories whose title or summary has a word or phrase (any case,
  whole words), for a day, a week or for good (spoilers). "Mute words…" in a story's menu opens it
  with the story's names offered. Included in backups.

### OPML
- Your feed › Publications › OPML: import the feeds from another reader's OPML file (a preview
  lists what's new and how many are already there or unusable before anything is added) and
  export your publications as OPML.

### Reading accessibility
- Look › Reading & touch: Font (Default or Atkinson Hyperlegible, which makes similar letters and
  figures easier to tell apart), Line spacing (Default / Relaxed / Loose) and High contrast
  (full-strength text on solid cards) for story cards. Included in backups and settings search.

### Translate
- "Translate" in a story's menu when the story is in another language than the app: the card's
  title and summary are translated on the phone (Google ML Kit, free), with "Show original" to flip
  back. Each language downloads once (about 30 MB), on Wi-Fi only unless Look › Reading & touch ›
  "Download languages on mobile data" is on; "Remove downloaded languages" frees the space.

### Regional editions
- Your feed › Edition: pick the country and language the feed is for (13 editions, including
  Ireland, US, Canada, Australia, India, Germany, France, Spain, Italy, Brazil, the Netherlands and
  Poland). Topics follow that edition of Google News and each edition has its own built-in national
  news. A new install starts from your phone's region; existing installs stay on United Kingdom with
  their publications untouched until you change it. Included in backups and settings search.

### Translations
- The app in German, French, Spanish, Italian, Brazilian Portuguese, Dutch and Polish. It follows
  the phone's language; on Android 13 and newer, Look › Language picks one for Enhanced Feed only.
  The translations are AI-written: corrections are welcome as issues or pull requests.

### Film & TV and Gaming
- New built-in topics **Film & TV** and **Gaming** (Google News searches in your edition) and new
  built-in publications: Collider, IGN · Movies, Deadline, Variety, The Hollywood Reporter, Screen
  Rant, /Film, IGN · Games and VGC in every edition, plus Empire, BBC News · Entertainment & Arts,
  BBC Culture, The Guardian · Film and Eurogamer in the United Kingdom edition. Every feed checked.
- They all arrive **switched off**, so nothing in your feed changes until you choose: the topics
  are suggestions in Your feed › Topics (and in the first-run setup), and after an update the new
  ones are marked **New** in Your feed › Topics and Publications (listed first, counted in the Your
  feed summaries) until you have seen that page once.

## 1.0.0 (30 December 2026)

The first stable release: a Discover-style news feed as its own app, and the -1 page for launchers
that accept third-party feeds.

### Reading
- A Discover-style reader with story cards, a top strip (football, F1, weather and saved-story
  pills, in your order), a new-stories pill and full-screen stories.
- Topics and publications you choose, and feed learning that ranks what you actually read.
- Saved stories, kept offline.
- Reading comfort: text size, Lighter feed, accessibility and haptics.

### -1 page
- A launcher overlay provider for Origami, Neo Launcher, Lawnchair-style launchers and bridges such
  as AIDL Bridge; the settings' Launcher page adapts to your home app with its own setup steps.
- Glass & wallpaper: standard or liquid glass and background opacity, matching the launcher's glass
  when it sends it; on phones without compositor blur, a blurred copy of the wallpaper (a live
  wallpaper through Shizuku).
- Colours: the system palette by default, or the launcher's colours while Origami is the home app.

### Settings
- First-run setup and a health check on the settings home with one-tap fixes.
- Settings reorganised: Topics, Publications, Saved stories, Glass & wallpaper, Football and Updates
  have their own pages; search finds every option; two panes on an unfolded Fold; predictive back.
- In-app updates (About › Updates) with an **Update channel**: Stable (the default; `v*` releases)
  or Nightly (`feed-nightly`), compared by build number and never offering a downgrade; a daily
  check with a notification, and What's new after each update.

### Install
- Sideload `EnhancedFeed-1.0.0.apk` from the v1.0.0 release (Android 12 or later; allow "Install
  unknown apps" once). It is signed with APK Signature Scheme v3 key rotation to the `feed-release`
  key and installs over earlier builds, nightlies included.

### Known limitations
- Samsung One UI Home and the Pixel Launcher can't show a third-party -1 page; open Enhanced Feed
  as an app there.
- Lawnchair lists only whitelisted feed providers: switch on its "Ignore feed whitelist" debug
  option first.
- On Android 14 and later, a launcher must bind the feed with `BIND_ALLOW_ACTIVITY_STARTS`, or
  opening a story, Share or Settings from the -1 page is blocked (Enhanced Feed offers the
  display-over-other-apps permission as a workaround).
