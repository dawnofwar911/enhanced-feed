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
2. **You can see and edit it.** *Settings → Your interests* lists the people, teams, companies,
   places, topics and outlets the feed has learned, strongest first, with a strength bar and
   "Growing this week" / "Long-term interest" / "Showing less". Each one: Follow (pin), Mute, Reset.
   Plus **Fresh start** (keep only the last 7 days) and **Reset all learning**.
3. **It tells you why.** Every card's menu has **Why this story?**: "Because you read about
   NASA", "Because you follow Climate", "Because you often read The Example Times", or
   "Exploring: Science". Exploration cards say so on the card.
4. **Quick to adapt, slow to forget, forgets eventually.** Two layers per interest: this week
   (half-life 3 days) and long term (half-life 60 days). A new obsession shows up the same day; an old
   one fades over a couple of months unless you keep reading it or follow it.
5. **No filter bubble.** About one card in eight (8th, 16th, 24th...; every 5th in the first week)
   is a good, recent story from a topic you have no opinion on yet, rotating topic by day. The ranker's diversity rules (one card
   per event, an entity on at most two of the first 15 cards, no three in a row of one topic) stay.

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
| Not interested in *source* ("Don't show stories from *site*") | −0.15 (and the outlet muted / feed switched off, as v1) | | | | both |
| Follow / Not interested in *entity* or *topic* (card menu, `StorySubjects`) | pin / mute, as Your interests | | | | flags |
| Scrolled past, repeated | −0.02 | −0.015 | | | short |

**From the card.** A card's menu offers its strongest entity (followed first, then the one you
read about most, else the first its headline names) and its topic: Follow pins every token of the
entity (or the topic key) with its label, Following ✓ unpins, Not interested mutes, each with Undo.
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

**Exploration.** Candidates: lead has a picture, ≤ 24 h old, and its topic and every entity are
within ±0.15 of neutral (nothing pinned or muted). Feeds of 12+ cards only. Slot 7, 15, 23…: the
best candidate of the next topic in today's rotation that the diversity rules allow. With Top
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
- explores more while it learns: every 5th card for the first 7 days (`Exploration.every`, from
  `learning_since`), then every 8th.

From there the learning works as above: opens, reading time, hearts, saves, shares, skips. An
install that already had feed data (`DefaultsGen.LEGACY`: sources, learning, edition, strip or
other feed keys stored) keeps exactly what it had: a saved list is never changed; one that never
saved its list has the old starter set saved once (`FeedDefaults.legacySources`), strip pills stay
on unless switched off, Top stories in your feed stays off, and there is no warm-up. **Reset all
learning** starts a new 7-day warm-up and forgets reading days (below); it doesn't change sources.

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

**Storage.** `learning_v2` in FeedStore's `fold_feed` file, one line per interest; at most 2,000
interests (over that, the ones closest to neutral go down to 1,800; pins and mutes never), faded
ones pruned on load; at most 400 story impression counts.

**Migration.** On first run, every v1 weight `w` becomes `long = ln w` (so ×w today, fading from
now on), 0 stays a mute, 1.0 is dropped. v1's `weights` key is left untouched (rollback-safe).

## 4. v1 is gone

Enhanced Feed is the single source of truth for feed behaviour; there is no other implementation to
keep in step with. v1 (multiplicative per-source-topic weights, no decay) survives only as the
migration input above and as `WeightsScorer`, which ranks a v1 weights map exactly as v1 did so the
ranker regression set (`FeedRankerRegressionTest`, `ranker_regression.json`) keeps guarding the
ranking and clustering themselves.
