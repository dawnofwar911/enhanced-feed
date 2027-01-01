/*
 * Copyright (c) 2026 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.dawnofwar911.enhancedfeed.update

import dev.dawnofwar911.enhancedfeed.update.UpdateChanges.AgeUnit
import dev.dawnofwar911.enhancedfeed.update.UpdateChanges.Why
import dev.dawnofwar911.enhancedfeed.update.UpdateVersion.BuildId
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateChangesTest {
    @Test
    fun nightlyRangeComesFromVersionNameAndAssetName() {
        val installed = UpdateVersion.installed(390, "1.0.0-16780ec")
        val latest = UpdateVersion.parseAsset("EnhancedFeed-main-394-619582e.apk")!!
        val range = UpdateChanges.range(installed, latest)!!
        assertEquals("16780ec", range.base)
        assertEquals("619582e", range.head)
        assertEquals(
            "https://api.github.com/repos/dawnofwar911/enhanced-feed/compare/16780ec...619582e",
            UpdateChanges.compareUrl("dawnofwar911", "enhanced-feed", range),
        )
        assertEquals("16780ec...619582e", range.cacheKey)
    }

    @Test
    fun shaParsingIsCaseInsensitiveAndRejectsNonHex() {
        assertEquals("abcdef1", UpdateVersion.installed(200, "1.0.0-ABCDEF1").sha)
        assertEquals("", UpdateVersion.installed(200, "1.0.0-local").sha)
        // Nightlies after 1.1.1 are named after it (gradle.properties appVersion): still a nightly, same sha.
        val named = UpdateVersion.installed(194, "1.1.1-2b9a32a")
        assertEquals("2b9a32a", named.sha)
        assertEquals(194, named.build)
        assertFalse(named.isStable)
        assertEquals("abcdef1", UpdateVersion.parseAsset("EnhancedFeed-main-201-ABCDEF1.apk")!!.sha)
        assertNull(UpdateVersion.parseAsset("EnhancedFeed-main-201-xyz1234.apk"))
    }

    @Test
    fun stableComparesTags() {
        val installed = UpdateVersion.installed(250, "1.0.0")
        val latest = BuildId(300, "1a2b3c4", "1.1.0")
        assertEquals(UpdateChanges.Range("v1.0.0", "v1.1.0"), UpdateChanges.range(installed, latest))
        // A nightly installed, a stable release offered: its commit to the tag
        val nightly = UpdateVersion.installed(280, "1.0.0-abc1234")
        assertEquals(UpdateChanges.Range("abc1234", "v1.1.0"), UpdateChanges.range(nightly, latest))
    }

    @Test
    fun localBuildHasNoRange() {
        val local = UpdateVersion.installed(1, "1.0.0-local")
        assertNull(UpdateChanges.range(local, BuildId(394, "619582e")))
        assertNull(UpdateChanges.range(BuildId(390, "619582e"), BuildId(394, "619582E")))
    }

    /** A compare answer's commit: sha, parents, message, git author and date. */
    private fun commit(sha: String, parents: List<String>, message: String, author: String = "dawnofwar911", date: String = "DATE"): String =
        """{"sha": "$sha", "parents": [${parents.joinToString(",") { "{\"sha\": \"$it\"}" }}],
            "commit": {"message": ${org.json.JSONObject.quote(message)}, "author": {"name": "$author", "date": "$date"}}}"""

    @Test
    fun compareListsOneEntryPerMergedPullRequestTitledWithItsTitle() {
        // main: base -> (PR #40: b1 branch commit) m40 -> direct d1 -> (PR #41: b2, b3) m41 -> (PR #48 release) m48
        val json = """{"total_commits": 9, "commits": [
            ${commit("b1", listOf("base"), "Pictures: Google lookups in their own lane, retry failures")},
            ${commit("m40", listOf("base", "b1"), "Merge pull request #40 from dawnofwar911/pictures-fix\n\nPictures: own lane for Google lookups")},
            ${commit("d1", listOf("m40"), "Fix a typo in the README\n\nlonger body")},
            ${commit("b2", listOf("d1"), "Pictures: queue nearest the screen")},
            ${commit("b3", listOf("b2"), "Pictures: keep rules")},
            ${commit("m41", listOf("d1", "b3"), "Merge pull request #41 from dawnofwar911/pictures-queue\n\nPictures: lookup queue nearest the screen", date = "2027-01-01T10:58:00Z")},
            ${commit("r1", listOf("m41"), "Release 1.1.2")},
            ${commit("m48", listOf("m41", "r1"), "Merge pull request #48 from dawnofwar911/release-1.1.2\n\nRelease 1.1.2")},
            ${commit("s1", listOf("m48"), "Updates sheet: readable entries (#54)", author = "someone")}
        ]}"""
        val result = UpdateChanges.parseCompare(json)
        assertEquals(listOf("s1", "m41", "d1", "m40"), result.commits.map { it.sha })
        assertEquals(4, result.total)
        val pr41 = result.commits[1]
        assertEquals("Pictures: lookup queue nearest the screen", pr41.title)
        assertEquals(41, pr41.pr)
        assertEquals("", pr41.detail)
        assertEquals("2027-01-01T10:58:00Z", pr41.date)
        // A commit straight on main: its first line only.
        assertEquals("Fix a typo in the README", result.commits[2].title)
        assertEquals(0, result.commits[2].pr)
        assertEquals("", result.commits[2].detail)
        // A squash merge: the "(#54)" becomes the entry's number.
        assertEquals("Updates sheet: readable entries", result.commits[0].title)
        assertEquals(54, result.commits[0].pr)
        assertEquals("someone", result.commits[0].author)
        assertEquals(40, result.commits[3].pr)
        assertEquals(9, UpdateChanges.rawCount(json))
    }

    @Test
    fun aMergeWithoutABodyIsTitledWithItsBranch() {
        val json = """{"commits": [
            ${commit("b1", listOf("base"), "wip")},
            ${commit("m7", listOf("base", "b1"), "Merge pull request #7 from dawnofwar911/feed-strip-edge")}
        ]}"""
        assertEquals(listOf("feed-strip-edge"), UpdateChanges.parseCompare(json).commits.map { it.title })
    }

    @Test
    fun aReleaseBumpOnlyIsAnEmptyList() {
        val json = """{"total_commits": 2, "commits": [
            ${commit("r1", listOf("base"), "Release 1.1.2")},
            ${commit("m48", listOf("base", "r1"), "Merge pull request #48 from dawnofwar911/release-1.1.2\n\nRelease 1.1.2")}
        ]}"""
        val result = UpdateChanges.parseCompare(json)
        assertTrue(result.commits.isEmpty())
        assertEquals(0, result.total)
        assertEquals(2, UpdateChanges.rawCount(json))
    }

    @Test
    fun releaseBodyIsCleanedIntoHeadingsBulletsAndParagraphs() {
        val body = """Enhanced Feed 1.1.2.

### Changes
- **A much smaller app: Translate now uses your translation app.** The built-in translator (Google
  ML Kit) made up about 17 MB of the app's 24.5 MB download, so it's gone.
- Second change (#50)

### Fixes
Tapping the version keeps up.
- No notes

<!-- build: 212 sha: 0d9fcb6 -->
"""
        val blocks = UpdateChanges.noteBlocks(body)
        assertEquals(
            listOf(
                UpdateChanges.NoteBlock.Heading("Changes"),
                UpdateChanges.NoteBlock.Bullet(
                    "**A much smaller app: Translate now uses your translation app.** The built-in translator (Google " +
                        "ML Kit) made up about 17 MB of the app's 24.5 MB download, so it's gone.",
                ),
                UpdateChanges.NoteBlock.Bullet("Second change (#50)"),
                UpdateChanges.NoteBlock.Heading("Fixes"),
                UpdateChanges.NoteBlock.Paragraph("Tapping the version keeps up."),
            ),
            blocks,
        )
        // A heading with nothing under it (only "No notes") goes too.
        assertEquals(
            listOf(UpdateChanges.NoteBlock.Heading("Fixes"), UpdateChanges.NoteBlock.Bullet("B")),
            UpdateChanges.noteBlocks("## Empty\n- No notes\n## Fixes\n- B"),
        )
        assertEquals(emptyList<UpdateChanges.NoteBlock>(), UpdateChanges.noteBlocks("Enhanced Feed 1.0.0.\n<!-- build: 1 sha: abcdef1 -->"))
    }

    @Test
    fun inlineMarkdownBoldLinksAndCode() {
        assertEquals(
            listOf(UpdateChanges.Span("Bold", bold = true), UpdateChanges.Span(" then plain")),
            UpdateChanges.spans("**Bold** then plain"),
        )
        assertEquals("Open Settings and feed-nightly", UpdateChanges.plain("Open [Settings](https://x.y) and `feed-nightly`"))
        // An unpaired marker stays as written.
        assertEquals(listOf(UpdateChanges.Span("2 ** 3")), UpdateChanges.spans("2 ** 3"))
    }

    @Test
    fun stableReleasesBetweenTheInstalledAndOfferedBuilds() {
        val json = """[
            {"tag_name": "feed-nightly", "prerelease": true, "draft": false, "body": "Build 215 from abcdef1.", "published_at": "2027-01-01T16:00:00Z"},
            {"tag_name": "v1.2.0", "prerelease": false, "draft": false, "body": "Enhanced Feed 1.2.0.\n\n### Changes\n- C\n\n<!-- build: 230 sha: 1234567 -->", "published_at": "2027-01-02T10:00:00Z"},
            {"tag_name": "v1.1.2", "prerelease": false, "draft": false, "body": "Enhanced Feed 1.1.2.\n\n### Fixes\n- B\n\n<!-- build: 212 sha: 0d9fcb6 -->", "published_at": "2027-01-01T15:18:00Z"},
            {"tag_name": "v1.1.1", "prerelease": false, "draft": false, "body": "Enhanced Feed 1.1.1.\n\n- A\n\n<!-- build: 192 sha: 1151ad4 -->", "published_at": "2027-01-01T08:12:00Z"},
            {"tag_name": "v1.0.9", "prerelease": false, "draft": true, "body": "<!-- build: 200 sha: 1111111 -->"},
            {"tag_name": "v1.0.0", "prerelease": false, "draft": false, "body": "no marker"}
        ]"""
        // Nightly 195 installed, 1.2.0 offered: 1.2.0 and 1.1.2, newest first.
        val between = UpdateChanges.releasesBetween(json, 195, 230)
        assertEquals(listOf("1.2.0", "1.1.2"), between.map { it.version })
        assertEquals(listOf(UpdateChanges.NoteBlock.Heading("Fixes"), UpdateChanges.NoteBlock.Bullet("B")), between[1].notes)
        assertEquals("2027-01-01T15:18:00Z", between[1].date)
        // 1.1.1 installed (build 192), 1.1.2 offered.
        assertEquals(listOf("1.1.2"), UpdateChanges.releasesBetween(json, 192, 212).map { it.version })
        assertTrue(UpdateChanges.releasesBetween(json, 230, 230).isEmpty())
    }

    @Test
    fun fallbackNotesJoinWrappedBullets() {
        val body = "Enhanced Feed 1.1.2.\n\n### Fixes\n- **Pictures are back.** In 1.1.1 a story\n  waited.\n\n<!-- build: 212 sha: 0d9fcb6 -->"
        assertEquals(listOf("**Pictures are back.** In 1.1.1 a story waited."), UpdateChanges.releaseNotes(body))
    }

    @Test
    fun compareKeepsTheNewestThirty() {
        val items = (1..40).joinToString(",") { i ->
            """{"sha": "${"%07x".format(i)}", "commit": {"message": "c$i", "author": {"name": "a", "date": "2026-12-31T00:00:00Z"}}}"""
        }
        val result = UpdateChanges.parseCompare("""{"total_commits": 40, "commits": [$items]}""")
        assertEquals(UpdateChanges.MAX_COMMITS, result.commits.size)
        assertEquals("c40", result.commits.first().title)
        assertEquals("c11", result.commits.last().title)
        assertEquals(40, result.total)
    }

    @Test(expected = Exception::class)
    fun notACompareAnswerThrows() {
        UpdateChanges.parseCompare("""{"message": "API rate limit exceeded"}""")
    }

    @Test
    fun fallbackReasons() {
        assertEquals(Why.RATE_LIMITED, UpdateChanges.whyFor(403))
        assertEquals(Why.RATE_LIMITED, UpdateChanges.whyFor(429))
        assertEquals(Why.UNAVAILABLE, UpdateChanges.whyFor(404))
        assertEquals(Why.OFFLINE, UpdateChanges.whyFor(null))
    }

    @Test
    fun rateLimitRetryTime() {
        val now = 1_000_000L
        assertEquals(1_798_759_662_000L, UpdateChanges.retryAt(now, "1798759662", "30"))
        assertEquals(now + 30_000, UpdateChanges.retryAt(now, null, "30"))
        assertEquals(now + 60_000, UpdateChanges.retryAt(now, "junk", null))
    }

    @Test
    fun fallbackNotesAreTheReleaseBullets() {
        val body = "Build 219 from e28e6fb. Download the APK on your phone and install it over the previous build.\n\n" +
            "## What's new\n- Timers: countdown in step (#49)\n- Second change (#50)\n<!-- build: 219 sha: e28e6fb -->"
        assertEquals(listOf("Timers: countdown in step (#49)", "Second change (#50)"), UpdateChanges.releaseNotes(body))
        assertEquals(emptyList<String>(), UpdateChanges.releaseNotes("Build 1 from abcdef1. Download.\n\n## What's new\n- No notes"))
        assertEquals(listOf("Plain line"), UpdateChanges.releaseNotes("Plain line"))
        assertEquals(emptyList<String>(), UpdateChanges.releaseNotes(null))
    }

    @Test
    fun headerShowsBuildsOrVersions() {
        assertEquals(
            UpdateChanges.Header(false, "#390", "#394"),
            UpdateChanges.header(BuildId(390, "16780ec"), BuildId(394, "619582e")),
        )
        assertEquals(
            UpdateChanges.Header(true, "1.0.0", "1.1.0"),
            UpdateChanges.header(BuildId(250, "", "1.0.0"), BuildId(300, "1a2b3c4", "1.1.0")),
        )
        assertEquals(
            UpdateChanges.Header(false, "", "#394"),
            UpdateChanges.header(UpdateVersion.installed(1, "1.0.0-local"), BuildId(394, "619582e")),
        )
    }

    @Test
    fun ageLikeOrigami() {
        val now = Instant.parse("2026-12-31T22:30:00Z").toEpochMilli()
        assertEquals(UpdateChanges.Age(AgeUnit.JUST_NOW, 0), UpdateChanges.age(now, "2026-12-31T22:29:30Z"))
        assertEquals(UpdateChanges.Age(AgeUnit.MINUTES, 8), UpdateChanges.age(now, "2026-12-31T22:22:00Z"))
        assertEquals(UpdateChanges.Age(AgeUnit.HOURS, 3), UpdateChanges.age(now, "2026-12-31T19:00:00Z"))
        assertEquals(UpdateChanges.Age(AgeUnit.DAYS, 2), UpdateChanges.age(now, "2026-12-29T22:00:00Z"))
        assertEquals(UpdateChanges.Age(AgeUnit.WEEKS, 2), UpdateChanges.age(now, "2026-12-15T00:00:00Z"))
        assertNull(UpdateChanges.age(now, "not a date"))
        assertTrue(UpdateChanges.age(now, "2027-01-01T00:00:00Z")!!.unit == AgeUnit.JUST_NOW)
    }

    private val runs = """{"total_count":4,"workflow_runs":[
        {"run_number":95,"head_sha":"f2d838b0000000000000000000000000000000aa","head_branch":"main","event":"push","conclusion":"success"},
        {"run_number":94,"head_sha":"9999999000000000000000000000000000000000","head_branch":"pictures-queue","event":"pull_request","conclusion":"success"},
        {"run_number":93,"head_sha":"2b9a32a0000000000000000000000000000000bb","head_branch":"main","event":"push","conclusion":"success"},
        {"run_number":91,"head_sha":"1151ad40000000000000000000000000000000cc","head_branch":"main","event":"push","conclusion":"success"}
    ]}"""

    @Test
    fun theCommitOfALastSeenBuildComesFromTheMainRuns() {
        assertEquals("2b9a32a0000000000000000000000000000000bb", UpdateChanges.shaForBuild(runs, 193))
        // 194 was a pull request build: the newest main build before it.
        assertEquals("2b9a32a0000000000000000000000000000000bb", UpdateChanges.shaForBuild(runs, 194))
        assertEquals("1151ad40000000000000000000000000000000cc", UpdateChanges.shaForBuild(runs, 192))
        assertNull(UpdateChanges.shaForBuild(runs, 150))
        assertNull(UpdateChanges.shaForBuild("not json", 193))
        assertNull(UpdateChanges.shaForBuild(runs, 0))
    }

    @Test
    fun theRangeSinceTheLastSeenBuildEndsAtTheInstalledCommit() {
        val installed = UpdateVersion.BuildId(195, "f2d838b")
        assertEquals(UpdateChanges.Range("2b9a32a", "f2d838b"), UpdateChanges.sinceRange("2b9a32a", installed))
        assertNull(UpdateChanges.sinceRange(null, installed))
        assertNull(UpdateChanges.sinceRange("f2d838b0000", installed))
        assertNull(UpdateChanges.sinceRange("2b9a32a", UpdateVersion.BuildId(200, "", "1.2.0")))
    }
}
