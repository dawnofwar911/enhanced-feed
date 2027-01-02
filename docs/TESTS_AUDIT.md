# Enhanced Feed test suite audit — 2 Jan 2027

Applied in the same PR (branch `tests/edit-before-you-add`) against `main` @ `9d32006` (#64, nightly
245). Test dir: `app/src/test/java/dev/dawnofwar911/enhancedfeed` (+ `app/src/test/resources`).
Rules: origami-core [TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md)
("Tests: edit before you add"). Structure copied from Origami's audit of the same day and Enhanced
Glance's (its `docs/TESTS_AUDIT.md`, PR #65).

## 0. Headline

- **Before: 580 tests in 76 files. After: 553 tests in 75 files (−27, ≈4.7%).** Nothing a test
  asserted before is lost: every removed test is listed in §2–§4 with the place its rule is still
  asserted. No app code changed.
- No coverage tool is configured (no JaCoCo in `app/build.gradle.kts`), so coverage was checked by
  hand, rule by rule: each removed or merged test's assertions were matched to a row or line that
  still asserts the same input → output, and where none did, the line was moved with it (noted as
  *moved*). Where a table replaced several tests, every old input is a row.
- The suite was already mostly one file per class, and no file was named after a PR or build. The
  overlap came from three places:
  1. the ranker: `FeedRankerTest`, `FeedRankerLearningTest`, `FeedRankerMaturityTest` and
     `FeedRankerRegressionTest` all tested `FeedRanker.rank` (added per feature: learning v2,
     Discover maturity, the Origami handover fixture), the maturity file also held the Top stories
     card rules, and three hand-written ranker tests repeated cases the regression fixture already
     asserts exactly;
  2. one rule, several hand-picked inputs, several tests (`LaunchCheck.blocked` ×6,
     `FeedDarkness.resolve` ×4, `SegmentedFit.fits` ×3, `SettingsStack.initial` ×4, `ReadingStyle`
     sizes ×3);
  3. single asserts of class A living in class B's file (`Dwell` in StoryTab's, `TextSize` and
     `Signal` in SavedStories', `UpdateVersion` in UpdateChanges', `GoogleNewsLinks` in
     PictureSources', `ImpressionTracker` in FeedFreshness', `FeedDefaults` in Editions').
- Files named after two classes were split so each class has its own file (`StripOrderAndTopicsTest`,
  `ExplorationAndWhyTest`), and two were renamed after the class they test (`GlanceFootballParseTest`
  → `GlanceFootballTest`, `SettingsNavigationTest` → `SettingsRouteTest`).
- No screenshot goldens in this repo (no Paparazzi/Roborazzi), so §5 is empty. CI time is dominated
  by Kotlin compile, the release build and lint, not the ~550 JVM tests; the gain is maintenance
  (one file to change per rule), not speed.

## 1. Count by area and growth

| Area (package) | Files before → after | Tests before → after |
|---|---|---|
| `feed` (ranker, Top stories, pictures, follows, defaults, backup…) | 39 → 37 | 321 → 307 |
| `ui/settings` (routes, catalog, motion frames, health) | 8 → 8 | 65 → 60 |
| `learning` (interest model, exploration, why this, maturity) | 7 → 8 | 49 → 52 |
| `update` | 2 → 2 | 34 → 33 |
| `glance` (football strip, clock, teams) | 4 → 4 | 32 → 32 |
| `overlay` | 3 → 3 | 24 → 18 |
| `blur` | 2 → 2 | 15 → 15 |
| `ui/theme` | 3 → 3 | 13 → 13 |
| `ui` | 4 → 4 | 12 → 8 |
| `setup` | 1 → 1 | 8 → 8 |
| root (settings launch, overlay animations) | 2 → 2 | 6 → 6 |
| `manifest` | 1 → 1 | 1 → 1 |
| **Total** | **76 → 75** | **580 → 553** |

`learning` gains 3 tests only by moves in (`ImpressionTracker` ×2, `Signal` ×1, `WhyThis` ×1).
Largest files after: GoogleNewsLinksTest 23, FollowKindsTest 22, UpdateChangesTest 19,
PendingStoriesTest 18, InterestModelTest 18, TopStoriesTest 16, FeedRankerTest 15.

Growth (tests on main after selected merges, `git grep -c @Test`, commit time GMT):

| When | Merge | Tests | Files |
|---|---|---|---|
| 29 Dec 18:40 | #3 feed-parity (suite starts) | 41 | 8 |
| 29 Dec 22:46 | #7 ef-learning | 114 | 17 |
| 30 Dec 15:08 | #15 settings-reorg | 237 | 37 |
| 30 Dec 23:24 | #32 signing-rotate-2 | 304 | 48 |
| 31 Dec 05:02 | #35 discover-cards | 350 | 54 |
| 1 Jan 12:43 | #43 pictures-lanes | 456 | 64 |
| 1 Jan 21:00 | #54 release 1.1.4 | 468 | 65 |
| 2 Jan 00:18 | #57 discover-maturity | 523 | 71 |
| 2 Jan 09:17 | #64 follow-kinds-ahead | 580 | 76 |
| this PR | tests: edit before you add | **553** | **75** |

Since the suite started: 580 tests in four days, and until this PR only #44 (picture-sources-pick)
ever lowered the count (−10).

## 2. Duplicates / overlaps → merged or tabled

| # | Tests (before) | Why | Action | Δ | Rule still asserted in |
|---|---|---|---|---|---|
| D1 | `FeedRankerTest.{emptyAndTooOld, hiddenStoriesAreLeftOut, sameHeadlineFromTheSameOutletCountsOnce}` + `FeedRankerRegressionTest.rankerRegression` | Each is a case the regression fixture asserts exactly (whole card list, lead first): empty feed; `f1-old` at 120 h (= 24 × 5) dropped; `tech-hidden` hidden (and "hiding most of a card hides it"); `f1-sky`/`f1-sky-dup`, the same headline from Sky Sports twice, counted once | Deleted; the fixture runner moved into `FeedRankerTest` as `rankerRegressionCases` (its doc names which row covers which rule) | −3 | `ranker_regression.json` cases "empty", "mixed feed: … age limit, hidden…", "hiding most of a card hides it", "no weights, nothing hidden" |
| D2 | `FeedRankerRegressionTest`, `FeedRankerLearningTest` (5), `FeedRankerMaturityTest` (ranker half, 5) | Three more files for `FeedRanker.rank`, with copies of the same `item()`/`distinct()`/`model()` helpers | All in `FeedRankerTest` (one `item()` helper with every parameter the three had; sections: ordering, learning, adjacent exploration); three files deleted | 0 | `FeedRankerTest` |
| D3 | `FeedRankerMaturityTest.{theAutomaticCardShrinksMovesDownAndStays, anExistingSwitchBecomesAChoice, theRankerPlacesAShorterCardLower, genericTopStoriesFadeUnlessTheyMatchWhatYouRead}` | `TopStories.cardPlan` / `CardChoice` / `genericWeight`, in the ranker file | Moved to `TopStoriesTest` (same names) | 0 | `TopStoriesTest` |
| D4 | `TopStoriesTest.{theTopStoriesCardGroupsHeadlinesNearTheTop, inTheFeedTheCardKeepsTheBiggestHeadlines}` | Same rule (card at `CARD_POSITION`, first `CARD_MAX` headlines in Google's order), with and without top stories in the feed | One test `theCardTakesTheFirstHeadlinesInGooglesOrderNearTheTop`, both runs, every assert kept (one card only; spare; ordinary cards not exploring; total) | −1 | `TopStoriesTest.theCardTakesTheFirstHeadlinesInGooglesOrderNearTheTop` |
| D5 | `TopStoriesTest.withoutExplorationTopStoriesStayOut` | The other side of `topStoriesOnlyFillExplorationSlots` (same feed, v1 weights) | Its assert is now the last line of that test | −1 | `TopStoriesTest.topStoriesOnlyFillExplorationSlots` |
| D6 | `EditionsTest.{ukListIsThePublicationCatalogue, filmTvAndGamingBuiltInsShipOffWithTheirRegionTags, everyEditionHasItsOwnNewsAndTheInternationalSites, allIdsCoverEveryEdition, presetSuggestionsAreBroadAndNothingIsFollowed}` | They test `FeedDefaults`, in `Edition`'s file | First three moved to `FeedDefaultsTest`. `allIdsCoverEveryEdition` (UK and PL only) is now a line in the every-edition loop, so it checks every edition. `ukList…`'s "no Google News topic / nothing on" lines dropped (same asserts for every edition in `aNewInstallFollowsNothing`). `presetSuggestions…` deleted: see §4 (counted there) | −1 | `FeedDefaultsTest.{ukListIsThePublicationCatalogue, filmTvAndGamingBuiltInsShipOffWithTheirRegionTags, everyEditionHasItsOwnNewsAndTheInternationalSites, aNewInstallFollowsNothing}` |
| D7 | `LaunchCheckTest` (6: `nothingHappenedIsBlocked`, `fullScreenStartPausesTheLauncher`, `splitScreenOrPopUpTakesFocusWhileTheLauncherStaysResumed`, `ownActivityRunning`, `detachedMeanwhileIsNotReported`, `withoutFocusToWatchOnlyThePauseCounts`) | Nine hand-picked inputs of one function, `LaunchCheck.blocked` | One table `blockedOnlyWhenNothingShowsTheActivityOpened`, 9 rows (each old assert is a row, comments kept) | −5 | `LaunchCheckTest` |
| D8 | `FeedDarknessTest.{followsTheSystemWithoutAHost, hostThemeWinsOverTheSystem, aGlassTintDecidesByItsLightness, aTintWithoutGlassIsIgnored}` | Seven inputs of `FeedDarkness.resolve` | One table `darkFromTintThenHostThenSystem`, 7 rows; `luminance` kept | −3 | `FeedDarknessTest` |
| D9 | `SegmentedFitTest` (3: `shortLabelsFitThreeButtons`, `oneLongLabelFallsBack`, `exactFitStillFitsAndTwoButtonsGetHalfEach`) | Five inputs of `SegmentedFit.fits` | One table `labelsFitTheirShareOfTheRow` (4 rows + the empty-list line) | −2 | `SegmentedFitTest` |
| D10 | `SettingsNavigationTest.{customiseLandsOnYourFeedWithHomeBehindIt, nestedStartWalksUpThroughItsCategory, whyThisStoryOpensYourInterestsAlone, savedIsInsideYourFeed}` | Five inputs of `SettingsStack.initial`; their back checks repeat the pop rules tested next to them | One table `initialStackWalksUpThroughItsCategory` (5 rows). Saved's `opening` is a row of `deepLinkedPageIsTheRootSoBackReturnsToTheFeed` (so its pops on both panes are checked too), its category a line in `categories`. The dropped pops: `[HOME, YOUR_FEED]` → `[HOME]` and `[HOME]` → null are the same one-pane rule as `menuSettingsOpensHomeWithNormalBackInside`; `[YOUR_INTERESTS]` → null on both panes is a row of `deepLinkedPageIsTheRoot…` | −3 | `SettingsRouteTest` |
| D11 | `ReadingStyleTest.{defaultStyleLeavesSizesAlone, sizeAndSpacingMultiply, lineHeightNeverBelowFontSize}` | Three inputs of `ReadingStyle.fontSize` / `lineHeight` | One table `sizeAndSpacingMultiplyAndLineHeightNeverFallsBelowTheFont` (3 rows + the relaxed-spacing line). `assertFalse(ReadingStyle().highContrast)` dropped: see §4 | −2 | `ReadingStyleTest` |
| D11b | `FeedClockTest.{ticksJustAfterMidnight, onTheHourWaitsAWholeHour}` | Two inputs of `FeedClock.millisUntilNextHour` | One test `waitsUntilJustAfterTheNextHour` (both asserts and the next-day check); the 500-step sweep kept | −1 | `FeedClockTest` |
| D12 | `SavedStoriesTest.textSizeKeys` | `TextSize.fromKey`, in SavedStories' file; `ReadingStyleTest` already round-trips the other two reading enums | Lines added to `ReadingStyleTest.keysRoundTripAndUnknownIsDefault` | −1 | `ReadingStyleTest.keysRoundTripAndUnknownIsDefault` |
| D13 | `StoryTabTest.subSecondDwellIsIgnored` | `Dwell.counts`, in StoryTab's file; `Dwell` is tested in `InterestModelTest` | Lines added to `InterestModelTest.dwellIsNormalisedByLength` | −1 | `InterestModelTest.dwellIsNormalisedByLength` |
| D14 | `UpdateChangesTest.shaParsingIsCaseInsensitiveAndRejectsNonHex` | `UpdateVersion.installed` / `parseAsset`, in UpdateChanges' file (as in Enhanced Glance's D10) | Rows in `UpdateVersionTest`: non-hex sha refused → `parsesNightlyAssetNames`; upper-case sha lower-cased and "-local" at build 200 → `readsTheInstalledBuild`; a 1.1.1-named nightly (sha, build, not stable) → `stableReleaseInstalled`. The upper-case asset name was already a row there | −1 | `UpdateVersionTest` |
| D15 | `FeedFreshnessTest.{aCardOnScreenForASecondCountsOncePerView, anOpenedStoryIsNotCountedAsShownAgain}` | They test `ImpressionTracker.takeShown` / `opened`, in FeedFreshness' file | Moved to `ImpressionTrackerTest` (same names) | 0 | `ImpressionTrackerTest` |
| D16 | `PictureSourcesTest.{aBatchIsOneArrayOfEveryEntryNotOneArrayEach, batchAnswersAreMatchedBySeqNotOrder, ceidComesFromTheEditionParams}` | `GoogleNewsLinks` batch request/answer and `ceidOf`, in PictureSources' file | Moved to `GoogleNewsLinksTest`, next to the single-entry batch tests | 0 | `GoogleNewsLinksTest` |
| D17 | `SavedStoriesTest.saveIsTheStrongestPositiveSignal` | Tests `Signal` weights | Moved to `InterestModelTest` (the `Signal` tests' home) | 0 | `InterestModelTest.saveIsTheStrongestPositiveSignal` |
| D18 | `ReadingAddsTest.theDebugReportNeverShowsWhatYouRead` | `DebugRedaction.value` | Moved to `DebugRedactionTest` | 0 | `DebugRedactionTest.theDebugReportNeverShowsWhatYouRead` |
| D19 | `ReadingStyleTest.readingSettingsAreBackedUp` | `Backup.SETTINGS` | Moved to `BackupTest` | 0 | `BackupTest.readingSettingsAreBackedUp` |
| D20 | `StorySubjectsTest.whyReasonsAreStructuredForTranslation`, `ExplorationAndWhyTest` (file) | `ExplorationAndWhyTest` held two classes (`Exploration`, `WhyThis`); a fourth `WhyThis` test sat in StorySubjects' file | Split: `ExplorationTest` (4) and `WhyThisTest` (4, with the one from StorySubjects). The moved test uses WhyThisTest's story (same source title; its entities don't matter with an empty model) | 0 | `ExplorationTest`, `WhyThisTest` |
| D21 | `StripOrderAndTopicsTest` (file) | Two classes, `StripOrder` and `TopicChips` | Split: `StripOrderTest` (4) and `TopicChipsTest` (2) | 0 | — |
| D22 | `GlanceFootballParseTest`, `SettingsNavigationTest` | Named after a job, not the class (`GlanceFootball`; `SettingsStack`/`SettingsRoute`/`SettingsSearch` in `SettingsRoute.kt`) | Renamed `GlanceFootballTest`, `SettingsRouteTest` | 0 | — |

Not flagged (looked, distinct enough):
- `FootballStripLiveTest.scoreGuardKeepsTheLastScoreAcrossLoads` vs `GlanceFootballTest.keepScoresWhenTheFeedDropsThem`:
  the first checks the guard survives an encode/decode of the strip's book (`FootballStripLive`),
  the second `GlanceFootball.keepScores` itself, including a real goal winning. Likewise the strip's
  live-window checks run through `fullTimeAt` and the book, `liveWindowRunsFromFive…` through
  `GlanceFootball.isLiveWindow` directly.
- `EffectiveGlassTest` darkness tests vs `FeedDarknessTest`: `EffectiveGlass.feedDark` maps the host
  bundle onto `FeedDarkness.resolve` (`host?.enabled ?: ownEnabled`, a null host), which is its own
  rule; the truth table is in `FeedDarknessTest`.
- `HostGlassTest.textureKeys` vs `GlassGrainTest.wire values`: bundle parsing vs `GlassTexture.fromWire`
  (a cross-app wire pin, rule 5's exception).
- `ClickbaitTest.theRankerPutsAPlainStoryAboveAnEquallyFreshClickbaitOne`: the clickbait rule
  through the ranker, one test; kept with the rule.
- `TopStoriesTest.explorationComesMoreOftenWhileTheLearningIsNew` vs `ExplorationTest.aboutOneInFiveColdAndOneInSixOrSevenMature`:
  the ranker passing maturity through vs the slot maths.
- `FeedRankerTest.aboutTwoInThreeExploringCardsAreAdjacent` vs `ExplorationTest.twoInThreeExploringCardsPreferAdjacent`:
  the share on a ranked feed vs `Exploration.wantsAdjacent`.
- `PendingStoriesTest` (18): `hasNew`, `apply`, `inPlace` and the scroll rules are different
  functions; each "nothing new" test is a different one of them.
- `LauncherColorSchemeTest` vs `LauncherColorsPayloadTest`: scheme mapping vs payload decoding.
- `SettingsLaunchTest.everySettingsIntentCarriesTheLaunchFlags` reads `FeedSettingsActivity.kt`'s
  source text: brittle, but it guards a real bug no JVM test can reach without Robolectric; kept.
- Candidates left for the next PR that touches them: `ReadingAddsTest.{readingDaysCountSeparateDaysInTheWindow, marksNameTheTopicThePhraseAndAGoogleNewsOutlet}`
  test `learning/ReadingDays` and `HealthRulesTest.{sourcesFailInARowBeforeTheyCount, sourceHealthJson}`
  test `SourceHealth`; neither class has a test file, and rule 1 makes a new file only for a new
  class, so they stay until one is needed.

## 3. Obsolete / superseded

| # | Test | Why | Action | Δ |
|---|---|---|---|---|
| O1 | `StoryLanguageTest.translateSettingIsGone` | A negative check left from removing on-device Translate (1.1.2): `translate_mobile_data` is not in `Backup.SETTINGS`. The setting's code is gone, so the test guards nothing (rule 4); an unknown key in a backup is refused by the whitelist, asserted in `BackupTest.onlyWhitelistedSettingsOfTheRightTypeAreRead` | Deleted | −1 |

One-time migrations still have live code, so their tests stay until the code goes (rule 4: delete
them in the PR that removes the migration):

| # | Test | Migration |
|---|---|---|
| M1 | `StoryLanguageTest.onlyMlKitFilesAreCleanedUp` | `LegacyTranslateCleanup` (ML Kit leftovers after Translate moved to the translation app) |
| M2 | `InterestCodecTest.v1WeightsBecomeTheLongLayerAndMutesStay` | `InterestMigration.fromV1` (learning v1 → v2) |
| M3 | `TopStoriesTest.anExistingSwitchBecomesAChoice` (its `migrate` lines) | `TopStories.CardChoice.migrate` (the old on/off switch) |
| M4 | `OutletsTest.{oldWholeWebsiteMutesBecomeTheirOutlet, oldGuardianMuteBecomesItsSection}` | `Outlets.migrate` / `FeedStore.migrateOutletMutes` |
| M5 | `GlanceFootballTeamsTest.storedOldSingleTeamCarriesOver` (and the `migrate` lines of `noTeamByDefault`) | `GlanceFootballTeams.migrate` (single team → list) |
| M6 | `FeedDefaultsTest.{addedBuiltInsArriveOffOnAnExistingInstall, anOlderInstallKeepsItsOldStarterSet, defaultsGenerationIsDecidedOnce}` | Existing-install defaults (`ADDED_DEC_2026`, `legacySources`, `DefaultsGen`); these run on every old install and on restore, so they go only with that code |

## 4. Trivial (constants / getters / tautologies)

| Test | Action | Δ |
|---|---|---|
| `EditionsTest.presetSuggestionsAreBroadAndNothingIsFollowed` | Deleted. Its first line pins the `PRESET_TOPICS` list (a constant, rule 5); the rest (setup suggests exactly the presets and follows none) is asserted line for line in `FeedDefaultsTest.aNewInstallFollowsNothing`, which also checks the presets are broad (no niche topic, no Premier League) | −1 |
| `ReadingStyleTest.defaultStyleLeavesSizesAlone`'s `assertFalse(s.highContrast)` | Dropped with D11: a data-class default | 0 |

Kept on purpose (rule 5's exception, or behaviour rather than a constant):
`GlassGrainTest.wire values` and `HostGlassTest` key tests (the launcher glass bundle, a cross-app
contract), `EditionsTest.acceptLanguageFollowsTheEdition` (the header sent to every feed),
`UpdateVersionTest.releasePageFollowsTheChannel`, the `fromKey` round trips with their fallbacks
(`Units`, `ReadingStyle`, `Update channel`, `Edition`), `SettingsEntryManifestTest` and
`OverlaySettingsAnimTest` (real manifest/resource scans).

## 5. Screenshot goldens

None in this repo.

## 6. Result

| | Files | Tests |
|---|---|---|
| main @ 9d32006 | 76 | 580 |
| §2 merges/tables | −3 (`FeedRankerLearningTest`, `FeedRankerMaturityTest`, `FeedRankerRegressionTest`) +2 (splits: `TopicChipsTest`, `WhyThisTest`) | −25 |
| §3 obsolete | 0 | −1 |
| §4 trivial | 0 | −1 |
| **This PR** | **75** | **553** |
| Later, with migration sunsets (M1–M5) | 75 | ≈545 |

## Top consolidations

1. **D1–D3 one file for the ranker, the fixture is its table** — −3, four files → one; a ranker
   bug fix is a row in `ranker_regression.json` or a line in `FeedRankerTest`.
2. **D7–D11b tables for one-rule tests** (`LaunchCheck`, `FeedDarkness`, `SegmentedFit`,
   `SettingsStack.initial`, `ReadingStyle`, `FeedClock`) — −16.
3. **D12–D19 one home per assert** (`Dwell`, `TextSize`, `Signal`, `UpdateVersion`,
   `ImpressionTracker`, `GoogleNewsLinks`, `DebugRedaction`, `Backup`) — −3, and the next change to
   any of them touches one file.

## Standing rule

Follow origami-core [TESTING.md](https://github.com/dawnofwar911/origami-core/blob/main/TESTING.md)
("Tests: edit before you add"); `app/src/test/README.md` points there. Each PR states tests added /
changed / removed and the new total.
