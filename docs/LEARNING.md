# Feed learning v2

How the feed learns what you like, why it is built this way, and how it differs from v1.
Code: `app/src/main/java/dev/dawnofwar911/enhancedfeed/learning/` (pure Kotlin, no Android, unit
tested in `app/src/test/.../learning/`), wired in through `feed/FeedLearning.kt`, `feed/FeedRanker.kt`
and `feed/FeedStore.kt`.

## 1. How other apps learn (short research, December 2026)

| App | What it learns from | Short vs long term, decay | Unit of interest | Explicit controls | Diversity / exploration | "Why am I seeing this" |
| --- | --- | --- | --- | --- | --- | --- |
| **Google Discover** | Account activity (Web & App Activity: searches, browsing), cards you view or customise, "Not interested" topics, followed sites ([help](https://support.google.com/websearch/answer/9507369), [customise](https://support.google.com/websearch/answer/2819496)) | Not published; in practice reacts within a day to new searches. Since Aug 2026 you can type what you want more or less of in any card menu and "the feed will adjust on the fly" ([Google blog](https://blog.google/products-and-platforms/products/search/personalize-search-discover-news)) | Knowledge-graph topics (people, teams, places), sites | Follow, Not interested in *topic*, Don't show *site*, Manage your interests | Mixes trending and new topics | Minimal; topic chip on the card |
| **Apple News** | Stories you read, save, share; follows and blocks; Suggest More / Less ([support](https://support.apple.com/guide/iphone/see-news-stories-chosen-just-for-you-iph5b557ed3d/ios)) | Not published | Channels (outlets) and topics | Follow, Block channel/topic, Stop Suggesting, Suggest More/Less | Top Stories are the same for everyone (editors) | No |
| **Artifact** (shut down Feb 2024, tech bought by Yahoo) | Clicks, **dwell and read time**, shares, DMs, explicitly to avoid clickbait ([TechCrunch](https://techcrunch.com/2023/03/07/the-tech-behind-artifact-the-newly-launched-news-aggregator-from-instagrams-co-founders)) | Learned fast; a reading-stats screen | Categories, then narrow topics ("ChatGPT"), publishers | Block / pause publishers, pick categories | Users reported clickbait creeping back late on | **Stats screen** of what you read by topic and publisher |
| **SmartNews** | Follows plus an editorial team | Mostly editorial | Channels, topics | Follow topics/publishers | Algorithms "optimised for diversity", "News From All Sides" slider ([PolitiFact](http://politifact.com/article/2021/may/12/filter-bubbles-be-gone-smartnews-and-politifact-te/)) | No |
| **Flipboard** | Follows, likes, views, Less like this ([help](https://flipboard.helpshift.com/hc/en/1-flipboard/faq/501-blocking-topics/)) | "Less like this is a signal that accumulates over time" | Topic tags, magazines, sources | Tune (add/remove topics), Less like this, mute source | Suggests related topics | No |
| **Ground News / Particle** | Follows and reading | — | Stories (clustered coverage), people/places/things to follow | Follow anything | **Blindspot** feed, "My News Bias" ([Ground](https://ground.news/frequently-asked-questions)); "Opposite Sides" ([Particle](https://particle.news/blog/introducing-particle-the-news-organized)) | Your reading bias shown back to you |
| **Feedly Leo** | Priorities you define, boards you save to, Less like this ([blog](https://francescosomaini.com/meet-leo-your-ai-research-assistant/)) | Explicit priorities, no hidden decay | Entities and topics ("Smart Topics"), with an "aboutness" knob | Add / pause / remove priorities, mute entities | — | **Every prioritised article has a label and an explanation** |

What the good ones share: interests at **entity** level, not per feed; **reading time** rather than
clicks; explicit follow / less / mute; and a fast reaction to change (Discover). What none of the
mainstream ones do: run on the device, show you the learned model, let you edit it, or tell you
why each story is there. Feedly explains, Artifact showed stats, Ground shows your bias; no one does
all three in a personal feed.

## 2. Enhanced Feed's USP

**Private, transparent, editable, quick to adapt, no filter bubble.**

1. **On the phone only.** Nothing about what you read leaves the device; no account. The whole
   model is a few thousand numbers in the feed's own preferences file.
2. **You can see and edit it.** *Settings → Interests & learning → Your interests* lists the
   people, teams, companies, places, topics and outlets the feed has learned by itself, strongest
   first, with a strength bar and "Growing this week" / "Long-term interest" / "Showing less". Each
   one: **Follow** (promotes it into Your feed), and in its menu **Less**, **Mute** (it moves to
   Your feed › Muted) and **Reset**. What you chose (follows and mutes) isn't listed there: it lives
   in *Settings → Your feed* (Topics, people & teams; Publications; Muted), linked from the top of
   Interests & learning ("Your follows and mutes"; docs/SETTINGS.md, "Your feed vs Interests &
   learning"). Plus **Fresh start** (keep only the last 7 days) and **Reset all learning**, which
   forgets everything learned but keeps your follows and mutes.
3. **It tells you why.** Every card's menu has **Why this story?**: "Because you read about
   NASA", "Because you follow Climate", "Because you often read The Example Times", or
   "Exploring: Science". Exploration cards say so on the card.
4. **Quick to adapt, slow to forget, forgets eventually.** Two layers per interest: this week
   (half-life 3 days) and long term (half-life 60 days). A new obsession shows up the same day; an old
   one fades over a couple of months unless you keep reading it or follow it.
5. **No filter bubble, and no locked-down news set.** About one card in five while the feed is
   new, one in six or seven once it knows you, smattered at varied positions (never two together),
   explores: two in three something **related** to what you read ("Because you read about X"),
   one in three something **new for you**. The ranker's diversity rules (one card per event, an
   entity on at most two of the first 15 cards, no three in a row of one topic) stay.
6. **Generic news gives way, but never goes.** The region's top stories carry a new feed; as the
   feed learns you ([Maturity](#maturity)) the Top stories card shrinks and moves down (and stays, a
   compact 3 headlines), and top stories in the feed count for less unless they match what you read,
   yet keep at least one card in ten, so the feed is never purely personal.
7. **One story shows once.** Never the same story twice: not in the Top stories card and the feed,
   not from two outlets, not from a related search and your own source ([No duplicates](#no-duplicates)).
8. **The feed never moves under you.** Once it is on screen the cards you can see keep their order;
   a refresh that lands offers "New stories" instead ([The feed view](#the-feed-view)).

## 3. The model

Per interest key (`t:` topic, `e:` entity token, `p:` outlet, `s:` source), two log-scores, 0 =
neutral, plus a timestamp, a label, pin and mute flags:

- `score(now) = clamp(short·½^(Δt/3d) + long·½^(Δt/60d), ±ln 4)`; a pinned key scores at least ln 2.
  Decay is lazy: applied when read, and folded in (and the timestamp moved) when a signal lands.
- A signal adds its amount to `short` (clamped ±ln 3) and 30% of it to `long` (clamped ±ln 4, v1's
  0.25–4.0 range).
- A story's multiplier: `e^(topic + source + outlet + entity term)`, clamped to ×⅛…×8. The entity
  term is the two strongest positive phrases plus the most negative one, clamped ±ln 3. A phrase
  ("Ada Lovelace") shares a signal between its tokens, so it counts as one name. Anything muted → 0
  (hidden). Ranking stays `recency (14 h half-life) × picture × headline × multiplier` plus
  clustering, where *headline* is the clickbait penalty (`Clickbait`: 1, ×0.85, ×0.78, at least ×0.7
  for withheld information, exaggeration, listicles, heavy capitals, a closing "?" or "!").
  A card's lead: a picture > a specialist (an RSS publication whose topic is the card's main topic)
  > the preferred source and outlet > the outlet that published first.

| Signal | Topic | Entity (per phrase) | Outlet | Source | Layer |
| --- | --- | --- | --- | --- | --- |
| Open | +0.06 | +0.05 | +0.04 | +0.02 | both |
| Dwell (× time ÷ expected, 0 under ¼, max ×2; expected = words ÷ 230 wpm, 20 s–6 min, 60 s when unknown) | +0.05 | +0.05 | +0.03 | | both |
| Bounce (< 6 s) | −0.03 | −0.02 | −0.02 | | short |
| Heart / un-heart | ±0.30 | ±0.25 | ±0.10 | | both |
| Share | +0.20 | +0.20 | +0.06 | | both |
| Save (card menu or story tab; once per story) | +0.40 | +0.30 | +0.12 | +0.04 | both |
| Less like this | −0.36 | −0.25 | | | both |
| Hide | −0.05 | −0.08 | | | both |
| Not interested in *source* ("Don't show stories from *site*") | −0.15 (and the outlet muted by name and website, Google News included, and a matching feed switched off; "Muted from a story") | | | | both |
| Follow / Not interested in *entity* or *topic* (card menu, `StorySubjects`) | pin / mute ("Muted from a story"); following a topic also adds its Google News topic | | | | flags |
| Less (Your interests' menu) | −0.36 (topic, outlet) | −0.25 shared | | | both |
| Scrolled past, repeated | −0.02 | −0.015 | | | short |

**From the card.** A card's menu offers its strongest entity (followed first, then the one you
read about most, else the first its headline names) and its topic: Follow pins every token of the
entity (or the topic key) with its label, Following ✓ unpins, Not interested mutes, each with Undo.
A topic is one kind of follow: "Follow <topic>" also adds (or switches back on) its Google News
topic, and Following ✓ switches it off or removes it, as Topics' chips do; a topic that is one of
your Google News topics shows as Following ✓. A mute made from a card carries the flag `s` ("Muted
from a story"). **Don't show stories from X** mutes `p:<outlet>` and `w:<host>` (the outlet's
website, from the story's `publisherSite`; `StoryKeys.siteKey`, checked only for a mute and never
learned) and switches off any feed of it that is on. On a website that carries several outlets
(BBC News and BBC Sport on bbc.co.uk; `feed.Outlets`) it mutes that section instead,
`w:<host>/<section>` (`StoryKeys.sections` / `sectionKeys`, from the feed's website and the
article's address), plus the outlet name unless it is only the website's brand. Muted outlet names
match normalised (`InterestKeys.outletName`: case, punctuation, "The", ".com"), so "The Guardian"
also hides "Guardian", while "BBC News", "BBC Sport" and "BBC" stay distinct.
"Why this story?" returns `WhyThis.Reason`s (a kind and a name) that the feed words from string
resources, so it reads in the app's language.

**Saves.** "Save story" is the strongest positive signal (above the heart): saving is a deliberate
"I want this", where a heart can be a passing nod. It counts once per story (saving it again from
the story tab does nothing). Removing a story from Saved takes nothing back, since that usually
means "I've read it", not a change of mind; "Reset all learning" leaves Saved alone (they are your
stories, not something learned).

**Impressions.** A card on screen (half visible) for ≥ 1 s that scrolls off unopened counts once
per session (open → close). Once a story has been passed in two sessions, its topic and entities get
the gentle "scrolled past" nudge, at most 6 times a session and once per key, so a fast scroll or one
dull session can't sink everything. Opened stories never count.

**Seen stories (Discover-style refreshes, separate from the learning).** A card on screen for
≥ 1 s counts as *seen* (once per view; a pull to refresh starts a new view), whether or not it then
scrolls off, and an opened story as *opened*. This teaches the learning nothing: it only decides
the order after a refresh (`FeedFreshness`): never-seen cards first, seen ones below a "Seen
earlier" line (at most 10, more when there is little new), dropped after 3 impressions, opened
ones gone unless 2+ never-seen stories joined the event since. Kept as `seen_stories` (48 h, at most
1,500 stories) on the phone only: not in backups or debug reports; Reset all learning clears it.

**Exploration (January 2027: smattered, adjacent first).** Feeds of 12+ cards only. Where:
`Exploration.slots`, laid out once a day (seeded by the day, so re-ranks keep them): the first at
the 4th to 6th card, then gaps of the average ±1.5 (rounded, never under 3, so two exploring cards
are never adjacent), the average 5 while the feed is cold and 6.5 once it is mature, in between as
it grows ([Maturity](#maturity)). What: two kinds take turns, adjacent, adjacent, new (two in three
adjacent; each falls back to the other kind when it has no candidate the diversity rules allow):

- **adjacent** ("Because you read about X" on the card, "Exploring: related to X" in Why this
  story): a story none of whose names you follow or already know (±0.15), with a name (or its
  neutral topic) linked at least 1.5 to one of your five strongest interests in the related-topic
  graph, or a story the related-topic hunt fetched (below); lead with a picture (or from Google
  News), ≤ 24 h old; the interests they relate to take turns;
- **new for you** ("Exploring: *topic*" on the card, "New for you · Exploring: *topic*" in Why
  this story): lead has a picture, ≤ 24 h old, and its topic and every entity are within ±0.15 of
  neutral (nothing pinned or muted); the best candidate of the next topic in today's rotation. With Top
stories on (`TopStories`: Google News headlines and sections in the edition), cards made only of
top stories are candidates first and are labelled "Top stories · *topic*"; they show nowhere else
(except the Top stories card), so exploring finally reaches beyond your own sources. With Top
stories in your feed on (a new install's default, see Cold start), top stories rank as ordinary
cards instead and exploring draws from every card. A section's
stories count towards the feed's own topic of that name (Technology, Science, World news, Film &
TV), so what you learn there is shared.

**Cold start (January 2027).** The feed starts knowing nothing about you, and nothing the
developer reads is built in. A new install (`DefaultsGen.NEUTRAL`, decided once in `FeedStore` and
stored as `defaults_gen`):

- follows no topic and no publication: every built-in publication ships switched off (suggestions
  in setup and Publications), no Google News topic ships at all, no interest is pinned and no
  outlet boosted; the learning model is empty;
- gets **Top stories in your feed** (`top_stories_feed`, on): the edition's Google News headlines
  and its seven sections (World news, Business, Technology, Science, Film & TV, Sport, Health;
  edition from the phone's locale) rank as ordinary cards, with the biggest headlines kept for the
  Top stories card. So the first feed is the region's top stories plus whatever broad topics the
  first-run setup picked (suggestion chips: World news, Business, Technology, Science, Sport,
  Entertainment, Health; nothing pre-selected);
- has every top strip pill off (Football, Formula 1, Weather; setup asks);
- explores more while it learns: about one card in five while it is cold, spreading to one in six
  or seven as it matures ([Maturity](#maturity), from `learning_since` and what you read).

From there the learning works as above: opens, reading time, hearts, saves, shares, skips. An
install that already had feed data (`DefaultsGen.LEGACY`: sources, learning, edition, strip or
other feed keys stored) keeps exactly what it had: a saved list is never changed; one that never
saved its list has the old starter set saved once (`FeedDefaults.legacySources`), strip pills stay
on unless switched off, and Top stories in your feed stays off. **Reset all learning** starts the
maturity again from zero and forgets reading days and related topics (below); it doesn't change
sources, and keeps your follows and mutes.

**From your reading (January 2027).** What you keep reading becomes part of what you follow,
instead of staying a hidden weight. `ReadingDays` (`reading_days`) notes, per topic, per name
(entity phrase, "ph:" + its tokens) and per Google News outlet, on which of the last 14 days you
really read something about it: opened and stayed past a glance (dwell above ¼ of a minute), or
hearted, saved or shared it. One busy evening is one day. `ReadingAdds` turns that into candidates
when both hold:

- **strength**: the long-term layer (60-day half-life) at least 0.15 for a topic or name (summed
  over a name's tokens), 0.08 for an outlet, so one click never counts;
- **habit**: read on 3 or more separate days of the last 14.

Left out: anything already a topic (on or off) or the topic of a source that's on, a publication
you have (same site or name), anything followed or muted, "Top stories" itself, and anything
declined. Candidates are ranked by long-term score × days.

After each refresh (never at any other time; `ReadingAddsRunner`), with **Add from your reading**
on (`reading_auto_add`, the default): the strongest topic is added as a Google News topic (in the
edition) and followed (pinned), marked "Added from your reading" (a sparkle on its chip); the feed
says once "Added X to your topics" with Undo. The strongest outlet has its feed looked for: feed
autodiscovery on its homepage (`<link rel="alternate" type="application/rss+xml">` or `atom+xml`,
a section feed whose title or address names the topic you read it for first), then `/feed`, `/rss`,
`/rss.xml`, `/feed.xml`, `/atom.xml`, `/index.xml`, at most 6 tries, each checked by parsing it
(`FeedDiscovery`). Found: it is added as a publication ("Added X to your publications", Undo); not
found: nothing is added (the learning keeps boosting the outlet) and it isn't looked for again for
30 days. The search only runs on an unmetered network with Lighter feed off, with 15 s timeouts and
45 s in all; free public pages only.

Caps: at most one topic and one publication a day; after 10 automatic additions, or with the setting
off, candidates are suggested instead: a card at the top of For you ("You read a lot about X. Add it
as a topic?" Add / Not now / Never; at most one new suggestion a day) and in Settings › Your feed ›
Topics (and Publications) under "From your reading". Not now: not again for 30 days. Never: never
(until Reset all learning). Removing or switching off something added from your reading (or Undo)
unfollows it and keeps it from being added again for 90 days. `reading_days` and `reading_adds`
stay on the phone: not in backups, and the debug report shows only their length.

### Maturity

How well the feed knows you (`LearningMaturity`, January 2027), 0 to 1:

    score = 0.6 × min(1, strong interests ÷ 10) + 0.4 × min(1, days of history ÷ 21)

- a **strong interest** is a topic, a name (its tokens' long-term scores added) or an outlet with a
  long-term score of at least 0.15, or one you follow; "Top stories" and anything muted never count;
- **days of history**: days since the learning started (`learning_since`: a new install or Reset
  all learning) or the days you really read something in the last 14 (`ReadingDays`), whichever is
  more; an install whose learning predates cold start (no start recorded) counts as a full 21, so
  an established install is judged by its interests (five strong ones make it mature).

Cold below 0.3, growing below 0.7, **mature** from 0.7. *Progress* (score ÷ 0.7, at most 1) drives:

| | Cold (0) | Growing | Mature (1) |
| --- | --- | --- | --- |
| Top stories card on automatic (`TopStories.cardPlan`) | 5 headlines, after the 2nd card | 5 → 3 headlines, moving down to after the 6th | 3 headlines after the 6th (kept) |
| Top story in the feed that matches nothing you read (`TopStories.genericWeight`) | ×1 | ×1 → ×0.3 | ×0.3 |
| Top stories in the feed, at least (`TopStories.FEED_EVERY`, with Top stories in your feed on) | one card in 10 | one card in 10 | one card in 10 |
| Exploring: one card in (`Exploration.meanGap`) | 5 | 5 → 6.5 | 6.5 |

A top story *matches* when Why this story would give it a learned reason (its log score ≥ 0.12, or
its topic or a name followed); it then ranks like any of your own stories. The card's choice
(`top_stories_card_choice`, Settings › Your feed › Top stories › Top stories card): **Automatic** (the
default) as above; **Always show** (5 headlines after the 2nd card) and **Off** are your own choice
and always win. Turning the card off from its menu is Off, with Undo back to what it was (and it goes
from the feed on screen at once). An install from before the choice: the old switch on becomes
Automatic, off stays Off. Since January 2027 Automatic never hides the card (it briefly did: a feed
that knew you lost it); an install whose choice is Automatic sees it again with no migration, since
the stored "auto" is kept and only its meaning changed.

**Top stories in the feed (January 2027).** With Top stories in your feed on (`top_stories_feed`),
top stories rank like your own (weighted by what you read, ×0.3 when they match nothing once
mature) and are spread: never two in a row while another card fits, and when the last 10 cards
had none, the best top story that fits goes next (`FeedRanker.arrange`, `TopStories.FEED_EVERY`).
Off, they only explore and fill the card, as before.

### No duplicates

Discover shows a story once; so does Enhanced Feed (January 2027):

- **One card per event, everywhere.** The clusterer groups stories about one event; a cluster kept
  apart only by its size cap is folded into the first card of that event, now from the Top stories
  and related-search pools too, so an exploring or related card never repeats an event already on a
  feed card. The Top stories card takes one headline per event; a headline whose event has one of
  your own stories goes to the feed (your card) instead, and the rest of a card headline's event
  stays out of the feed (`FeedRanker`).
- **The same story from two feeds** (`StoryDedupe`, after ranking): the same article link (Google
  News links resolved to the publisher's when known), the same Google News story (its article id,
  shared by the headlines and a section feed), the same headline (the outlet suffix removed), or a
  near-identical headline (80% of the significant words shared, at least 4 each; numbers count, so
  "day 2" and "day 3" stay apart). Your own sources' cards are checked first, then cards made only of
  Top stories or related and interest searches, then the Top stories card, which never takes a story
  from a feed card: it swaps in its spare headline (`FeedCluster.spares`) and goes below 3.
- **Across refreshes in a session.** A story shown in the Top stories card never comes back as a
  feed card, and a story seen as a feed card never moves into the card, until the next view after a
  long time away (in memory only). A feed card about that event keeps what joined it since. Seen
  cards otherwise follow Seen earlier ([FeedFreshness]).
- **Diagnostics**: "duplicates removed (last ranking)", by reason (same article link, same Google
  News story, same headline, near-identical headline, card headline already a feed card, shown in
  the card earlier, same event). Counts only.

### The feed view

What happened before (January 2027): the feed opened on one set of cards, a rebuild swapped in another,
and a background refresh a few seconds later swapped in a third. Now (`FeedViewLock`, tested in
`FeedViewLockTest`):

- **A view** starts when the feed shows and lasts while it shows and for 10 minutes after it closes
  (`FeedViewMemory.KEEP_MS`). Repeated "opened" calls (the launcher can report two) change nothing.
- **Nothing on screen moves.** A new ranking (a refresh, the learning, what you've seen, a hidden
  story) keeps the cards in their order; only hidden, muted or switched-off cards go (Undo brings one
  back). Stories new to the feed wait behind the **New stories** pill at the top, which loads them on
  a tap (it no longer drops them in by itself at the top). A pull to refresh is yours and shows at once.
- **Only a pull fetches while it shows** (January 2027): opening the feed shows the view the
  background refresh stored (`FeedPrefetch`) and fetches nothing, unless nothing is stored at all;
  no timer refreshes stories. The background refresh (about every 2 hours, after an unlock, when
  topics or publications change) never runs while the feed shows, and a pull during one joins it
  and shows its result. Prefetched cards don't count as seen until they are on screen.
- **The next view is built out of sight**: 10 minutes after the feed closes, what you saw goes below
  Seen earlier and held-back stories come in, so opening it later shows the new view at once, not a
  swap a second later. This uses what is stored, no network. Left open underneath (a story tab, the
  launcher stopped), you come back to the same list.
- **Diagnostics**: "feed view: … open calls coalesced, refreshes coalesced, rebuilds deferred".

### Related topics

Discover reaches just past what you read: the teammate of the driver you follow, the company behind
the product. Enhanced Feed does it on the phone:

- **The graph** (`RelatedGraph`, `related_graph`): every story you really engage with (read past a
  glance, heart, save, share: the same moments as "From your reading") links each pair of its
  subjects (its topic, never "Top stories", and its names) by 1, and each of its subjects to the
  names of the other stories about the same event (its card's related coverage, Google News stories
  included) by 0.5. Links fade with a 30-day half-life; at most 1,500 are kept.
- **Adjacency** (`RelatedTopics.Adjacency`): for the five strongest interests (topics and names,
  long-term ≥ 0.15 or followed), their links of at least 1.5; a story is adjacent when it names a
  linked subject you have no opinion on yet and nothing you already know.
- **The hunt** (`RelatedTopics.plan`, `RelatedHunt`): for those interests, the linked subjects you
  don't follow or know yet (not muted, not a topic you follow), taking turns between interests, at
  most **6 Google News searches** (free public RSS, in your edition). Their stories only ever fill
  adjacent exploring slots, labelled "Because you read about X". A hunted story keeps the name it
  was searched for as its first entity (its topic's words aren't taken out as for other sources),
  so reading it teaches that name as usual, and one you keep reading is added to your topics by
  "From your reading".
- **Volume** (`RelatedTopics.volume`): a name you follow or read a lot that no topic of yours
  covers and that fewer than 3 fetched stories mention gets its own search (at most **3**); those
  stories rank as ordinary cards, so a feed with few sources isn't starved to generic news.
- **Rate limits**: searches run only with a refresh; a new plan at most every 6 hours (`related_hunt`
  keeps it); each search is read from the cache for 6 hours, so it reaches the network at most that
  often. Lighter feed: none (and hunted stories leave the feed); a metered network: 3 + 2.
  `related_graph` and `related_hunt` stay on the phone: not in backups, the debug report shows only
  their length, and Reset all learning clears them.

### Follow kinds

Topics you follow are free-text Google News searches; `FollowKinds` (docs/SETTINGS.md, "Topics,
people & teams: follow kinds") works out which are a person, a sports team, a company, a product or
a place, from your own choice, then Wikidata (looked up once per name, kept; a word Wikidata knows
as a general concept, such as "Gaming" or "Football", is a topic unless the same name is a person,
team or company), then the learning (a
name it has read in stories as an entity; it records that something is a name, not its kind, so on
its own it can't say person or team). For the learning this means a followed person, team or
company is pinned as an entity too (its name's entity keys, labelled with the topic), so stories
naming it rank as a follow even when they didn't come from its search, and the match-report filter
matches it by name. Places, products and plain topics stay topic follows only. Its Wikidata cache
(`follow_kinds`) stays on the phone; Reset all learning keeps it (it describes names, not you).

**Same-day adaptation.** The short-term layer (3-day half-life) is what makes a new interest show
the same day: reading something new properly two or three times today (open plus a full read, about
+0.11 to its topic each time, a name's tokens likewise) lifts it by roughly ×1.5, which in a feed
of ten even topics takes it from one of the first ten cards to three or more
(`FeedRankerTest`). No extra boost was needed; volume searches keep a new name supplied
with stories.

**Diagnostics** (Settings › About › Copy feed diagnostics): the maturity score and stage with its
strong interests and days, the generic share of the first 20 cards (and the card's choice and
plan, and how many top stories are feed cards), exploring cards by kind, duplicates removed by reason,
the feed view counts, and the related and interest searches the last refresh ran (how
many went to the network) with the graph's size. Counts only, never the topics.

### Storage and migration

**Storage.** `learning_v2` in FeedStore's `fold_feed` file, one line per interest (flags `p`
pinned, `m` muted, `s` muted from a story; an older build ignores `s`); at most 2,000 interests (over
that, the ones closest to neutral go down to 1,800; pins and mutes never), faded ones pruned on
load; at most 400 story impression counts. Pins and mutes are your choices: **Reset all learning**
keeps them, at neutral, with their labels (`InterestModel.keepChoices`), and a backup carries them
(`choices`, docs/SETTINGS.md) while the learned scores stay on the phone.

**Migration.** On first run, every v1 weight `w` becomes `long = ln w` (so ×w today, fading from
now on), 0 stays a mute, 1.0 is dropped. v1's `weights` key is left untouched (rollback-safe).

## 4. v1 is gone

Enhanced Feed is the single source of truth for feed behaviour; there is no other implementation to
keep in step with. v1 (multiplicative per-source-topic weights, no decay) survives only as the
migration input above and as `WeightsScorer`, which ranks a v1 weights map exactly as v1 did so the
ranker regression set (`FeedRankerTest.rankerRegressionCases`, `ranker_regression.json`) keeps guarding the
ranking and clustering themselves.
