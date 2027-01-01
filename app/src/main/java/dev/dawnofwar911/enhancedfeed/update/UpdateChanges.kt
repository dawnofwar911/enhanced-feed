/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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

import java.time.Instant
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * What changed between the installed build and the offered one, for the Updates sheet
 * ([UpdatesSheet]). A nightly lists one entry per merged pull request (its title, number, commit and
 * age; [parseCompare]); a stable release lists the GitHub release notes of each stable release in
 * between ([releasesBetween], [noteBlocks]). Originally the raw commit list, Ported from Origami's updater, itself Lawnchair's (dawnofwar911/origami @
 * 619582e1: ui/preferences/about/ChangesDialog.kt for the card text and the age, GithubService.kt
 * `compareCommits` and NightlyBuildsRepository `getCommitsSinceCurrentVersion` for the range):
 * GitHub's public compare API, `repos/{owner}/{repo}/compare/{base}...{head}` with no token,
 * newest first, at most [MAX_COMMITS] entries.
 *
 * The range: a nightly compares the installed build's commit (the sha in versionName) with the
 * offered nightly's (the sha in its asset name); a stable release compares tags (`v1.0.0...v1.1.0`),
 * or the installed nightly's commit with the offered tag. When there is no range (a local build)
 * or GitHub can't answer (rate limit, offline, unknown commit) the sheet shows the build numbers and
 * the release notes instead ([Result.Fallback]). Pure logic, no Android calls (UpdateChangesTest).
 */
object UpdateChanges {
    /** Origami's MAX_FALLBACK_COMMITS. */
    const val MAX_COMMITS = 30

    /**
     * One card. A merged pull request: [pr] is its number and [title] its title (the merge commit's
     * first body line), [sha] the merge commit. A commit made straight on main: [pr] is 0 (or the
     * number a squash merge put at the end of its title, "(#12)") and [title] its first line.
     */
    data class Commit(
        val sha: String,
        val title: String,
        val detail: String,
        val author: String,
        val date: String,
        val pr: Int = 0,
    ) {
        val shortSha: String get() = sha.take(7)
    }

    /** A line of release notes, with its inline markdown (**bold**) still in [text] ([spans]). */
    sealed interface NoteBlock {
        val text: String

        data class Heading(override val text: String) : NoteBlock
        data class Bullet(override val text: String) : NoteBlock
        data class Paragraph(override val text: String) : NoteBlock
    }

    /** One stable release's notes, cleaned ([noteBlocks]); [date] is when it was published. */
    data class Release(val version: String, val build: Int, val date: String, val notes: List<NoteBlock>)

    /** Why the sheet shows release notes instead of commits. */
    enum class Why {
        RATE_LIMITED,
        OFFLINE,
        UNAVAILABLE,
        NO_RANGE,

        /** GitHub didn't answer within [SHEET_WAIT_MS], so the sheet opened with the notes (the answer is cached when it comes). */
        SLOW,
    }

    /**
     * How long a tap on Download and install (or What's new) waits for the changes before the
     * sheet opens anyway with the release notes: the sheet opens already filled, so it rises once
     * to its final height instead of opening short with a spinner and jumping up.
     */
    const val SHEET_WAIT_MS = 3_000L

    sealed interface Result {
        /**
         * Newest first; [total] is how many entries there are (more than shown when over
         * [MAX_COMMITS]). Empty when every commit in the range was hidden (a release bump only).
         */
        data class Commits(val commits: List<Commit>, val total: Int) : Result

        /** Stable: the release notes of each stable release after the installed build, newest first. */
        data class Releases(val releases: List<Release>) : Result

        /** No commit list: the offered build's release notes (bullets), possibly none. */
        data class Fallback(val why: Why, val notes: List<String>) : Result
    }

    /** The compare range (base to head), or null when the installed build has no commit or tag to compare. */
    data class Range(val base: String, val head: String) {
        /** A file name for the cached answer: the range, safe for any file system. */
        val cacheKey: String get() = "$base...$head".replace(Regex("[^A-Za-z0-9._-]"), "_")
    }

    /**
     * Nightly: installed sha ... offered sha. Stable release offered: installed tag (`v1.0.0`, a
     * stable install) or installed sha (a nightly install) ... the offered tag.
     */
    fun range(installed: UpdateVersion.BuildId, latest: UpdateVersion.BuildId): Range? {
        val base = when {
            installed.isStable -> "v${installed.version}"
            else -> installed.sha
        }
        val head = when {
            latest.isStable -> "v${latest.version}"
            else -> latest.sha
        }
        if (base.isEmpty() || head.isEmpty() || base.equals(head, ignoreCase = true)) return null
        return Range(base, head)
    }

    /**
     * CI's build numbers are the workflow run number plus this (build.yml `BUILD_NUMBER_OFFSET`: the
     * repository was recreated and its run numbers restarted).
     */
    const val BUILD_NUMBER_OFFSET = 100

    /** The main branch's push builds of build.yml, newest first: run numbers and commits ([shaForBuild]). */
    fun runsUrl(owner: String, repo: String): String =
        "https://api.github.com/repos/$owner/$repo/actions/workflows/build.yml/runs?branch=main&event=push&status=success&per_page=100"

    /**
     * The commit of nightly [build], from the workflow runs answer: the successful main push run
     * whose build number ([BUILD_NUMBER_OFFSET] + run number) is [build], else the newest one before
     * it (the build last seen may have been a pull request's or skipped). Null when none matches.
     */
    fun shaForBuild(json: String, build: Int, offset: Int = BUILD_NUMBER_OFFSET): String? {
        if (build <= 0) return null
        val runs = runCatching { JSONObject(json).getJSONArray("workflow_runs") }.getOrNull() ?: return null
        var best: Pair<Int, String>? = null
        for (i in 0 until runs.length()) {
            val r = runs.optJSONObject(i) ?: continue
            if (r.optString("head_branch") != "main" || r.optString("event") != "push") continue
            if (r.optString("conclusion") != "success") continue
            val n = r.optInt("run_number", -1) + offset
            val sha = r.optString("head_sha").takeIf { it.length >= 7 } ?: continue
            if (n <= build && (best == null || n > best.first)) best = n to sha.lowercase()
        }
        return best?.second
    }

    /** The commits from the build last seen ([baseSha]) to the installed one, or null without both. */
    fun sinceRange(baseSha: String?, installed: UpdateVersion.BuildId): Range? {
        val base = baseSha?.trim().orEmpty()
        if (installed.isStable || installed.sha.isEmpty() || base.isEmpty()) return null
        if (base.startsWith(installed.sha, true) || installed.sha.startsWith(base, true)) return null
        return Range(base, installed.sha)
    }

    fun compareUrl(owner: String, repo: String, range: Range): String =
        "https://api.github.com/repos/$owner/$repo/compare/${range.base}...${range.head}"

    /** GitHub's commit page for a card's tap. */
    fun commitUrl(owner: String, repo: String, sha: String): String = "https://github.com/$owner/$repo/commit/$sha"

    /** A commit as the compare answer lists it. */
    private class RawCommit(val sha: String, val parents: List<String>, val message: String, val author: String, val date: String)

    private val MERGE_PR_RE = Regex("""^Merge pull request #(\d+) from (\S+)""")
    private val SQUASH_PR_RE = Regex("""\s*\(#(\d+)\)$""")
    private val RELEASE_BUMP_RE = Regex("""^Release v?\d+(\.\d+)+\b""", RegexOption.IGNORE_CASE)

    /**
     * The compare answer as cards, newest first, at most [MAX_COMMITS]: one per merged pull request
     * (titled with the pull request's title, the merge commit's first body line), one per commit
     * made straight on main (its first line). The pull requests' own branch commits are hidden (they
     * are off main's first-parent line), and so are release bumps ("Release 1.2.3"). Throws on JSON
     * that isn't a compare answer.
     */
    fun parseCompare(json: String): Result.Commits {
        val raw = rawCommits(json)
        val entries = mainLine(raw).mapNotNull(::entry)
        return Result.Commits(entries.take(MAX_COMMITS), entries.size)
    }

    /** How many commits the compare answer lists, before any are hidden (0: nothing to show). */
    fun rawCount(json: String): Int = rawCommits(json).size

    private fun rawCommits(json: String): List<RawCommit> {
        val list = JSONObject(json).getJSONArray("commits")
        val out = ArrayList<RawCommit>(list.length())
        for (i in 0 until list.length()) {
            val c = list.optJSONObject(i) ?: continue
            val detailObj = c.optJSONObject("commit") ?: continue
            val gitAuthor = detailObj.optJSONObject("author")
            val parents = c.optJSONArray("parents")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("sha") } }.orEmpty()
            out += RawCommit(
                sha = c.optString("sha"),
                parents = parents,
                message = detailObj.optString("message"),
                // Origami shows the git author's name; fall back to the GitHub login
                author = gitAuthor?.optString("name").orEmpty().ifEmpty { c.optJSONObject("author")?.optString("login").orEmpty() },
                date = gitAuthor?.optString("date").orEmpty(),
            )
        }
        return out
    }

    /**
     * Main's own commits, newest first: from the newest (GitHub lists oldest first) along first
     * parents while they are in the range. The commits a merge brought in (its second parent's line)
     * are left out. Without parent links (an old cached answer) every commit counts.
     */
    private fun mainLine(raw: List<RawCommit>): List<RawCommit> {
        if (raw.isEmpty()) return raw
        if (raw.all { it.parents.isEmpty() }) return raw.asReversed()
        val bySha = raw.associateBy { it.sha }
        val line = ArrayList<RawCommit>()
        val seen = HashSet<String>()
        var at: RawCommit? = raw.last()
        while (at != null && seen.add(at.sha)) {
            line += at
            at = at.parents.firstOrNull()?.let { bySha[it] }
        }
        return line
    }

    /** The card for a commit on main, or null for a release bump. */
    private fun entry(c: RawCommit): Commit? {
        val first = title(c.message)
        val merge = if (c.parents.size >= 2) MERGE_PR_RE.find(first) else null
        if (merge != null) {
            val number = merge.groupValues[1].toIntOrNull() ?: 0
            // GitHub's merge message: the PR title after the blank line; else the branch's name.
            val prTitle = detail(c.message).ifEmpty { merge.groupValues[2].substringAfter('/') }.take(100)
            if (RELEASE_BUMP_RE.containsMatchIn(prTitle)) return null
            return Commit(c.sha, prTitle, "", c.author, c.date, pr = number)
        }
        if (RELEASE_BUMP_RE.containsMatchIn(first)) return null
        val squash = SQUASH_PR_RE.find(first)
        return if (squash != null) {
            Commit(c.sha, first.removeRange(squash.range).trim(), "", c.author, c.date, pr = squash.groupValues[1].toIntOrNull() ?: 0)
        } else {
            Commit(c.sha, first, "", c.author, c.date)
        }
    }

    /** The first line of a commit message (Origami: up to 100 characters). */
    fun title(message: String): String = message.substringBefore('\n').trim().take(100)

    /** The first non-blank line after the title, or "". */
    fun detail(message: String): String =
        message.substringAfter('\n', "").lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(200)

    /** GitHub's page of pull request [number], for a card's tap. */
    fun pullUrl(owner: String, repo: String, number: Int): String = "https://github.com/$owner/$repo/pull/$number"

    /** The releases list (newest first), for a stable update's notes ([releasesBetween]). */
    fun releasesUrl(owner: String, repo: String): String = "https://api.github.com/repos/$owner/$repo/releases?per_page=30"

    /**
     * The stable releases after build [fromBuild] up to and including [toBuild], newest first, each
     * with its cleaned notes. A release's build comes from its hidden build marker; pre-releases
     * (the rolling nightly), drafts and releases without a marker are left out. Throws on JSON that
     * isn't a releases list.
     */
    fun releasesBetween(json: String, fromBuild: Int, toBuild: Int): List<Release> {
        val list = JSONArray(json)
        val out = ArrayList<Release>()
        for (i in 0 until list.length()) {
            val r = list.optJSONObject(i) ?: continue
            val tag = r.optString("tag_name")
            if (!UpdateVersion.isStableRelease(tag, r.optBoolean("prerelease"), r.optBoolean("draft"))) continue
            val body = r.optString("body")
            val build = BUILD_MARKER_RE.find(body)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (build <= fromBuild || build > toBuild) continue
            out += Release(tag.removePrefix("v"), build, r.optString("published_at"), noteBlocks(body))
        }
        return out.sortedByDescending { it.build }
    }

    private val BUILD_MARKER_RE = Regex("""<!--\s*build:\s*(\d+)""")
    private val HTML_COMMENT_RE = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val TITLE_LINE_RE = Regex("""^Enhanced Feed\s+v?\d+(\.\d+)*\.?$""")
    private val HEADING_RE = Regex("""^#{1,6}\s+(.*)$""")
    private val BULLET_RE = Regex("""^\s*[-*+]\s+(.*)$""")

    /**
     * Release notes (the CHANGELOG section CI puts in a release) as blocks: without the leading
     * "Enhanced Feed 1.2.3." line, the trailing `<!-- build: … -->` marker (any HTML comment) and
     * CI's "Build 212 from abc1234" line; headings, bullets (their wrapped lines joined) and
     * paragraphs. "No notes" bullets are dropped.
     */
    fun noteBlocks(body: String?): List<NoteBlock> {
        val lines = HTML_COMMENT_RE.replace(body.orEmpty(), "").lines()
        val out = ArrayList<NoteBlock>()
        var open: StringBuilder? = null
        var openBullet = false
        var first = true
        fun close() {
            val t = open?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && !t.equals("No notes", ignoreCase = true)) {
                out += if (openBullet) NoteBlock.Bullet(t) else NoteBlock.Paragraph(t)
            }
            open = null
        }
        for (line in lines) {
            val t = line.trim()
            if (t.isEmpty()) {
                close()
                continue
            }
            if (first) {
                first = false
                if (TITLE_LINE_RE.matches(t) || BUILD_LINE_RE.containsMatchIn(t)) continue
            }
            val heading = HEADING_RE.matchEntire(t)
            val bullet = BULLET_RE.matchEntire(line)
            when {
                heading != null -> {
                    close()
                    heading.groupValues[1].trim().trimEnd('#').trim().takeIf { it.isNotEmpty() }?.let { out += NoteBlock.Heading(it) }
                }
                bullet != null -> {
                    close()
                    open = StringBuilder(bullet.groupValues[1].trim())
                    openBullet = true
                }
                open != null -> open!!.append(' ').append(t)
                else -> {
                    open = StringBuilder(t)
                    openBullet = false
                }
            }
        }
        close()
        // A heading left with nothing under it (a section of only "No notes") is dropped too.
        return out.filterIndexed { i, b -> b !is NoteBlock.Heading || out.getOrNull(i + 1).let { it != null && it !is NoteBlock.Heading } }
    }

    /** A run of text with its style, for [spans]. */
    data class Span(val text: String, val bold: Boolean = false)

    private val LINK_RE = Regex("""\[([^\]]+)]\([^)]*\)""")

    /**
     * A note's inline markdown as styled runs: `**bold**` (and `__bold__`) bold; links read as their
     * text and `code` as plain text. An unpaired `**` is kept as written.
     */
    fun spans(text: String): List<Span> {
        val plain = LINK_RE.replace(text) { it.groupValues[1] }.replace("`", "")
        val out = ArrayList<Span>()
        var i = 0
        val normal = StringBuilder()
        while (i < plain.length) {
            val marker = when {
                plain.startsWith("**", i) -> "**"
                plain.startsWith("__", i) -> "__"
                else -> null
            }
            val end = marker?.let { plain.indexOf(it, i + 2) } ?: -1
            if (marker != null && end > i + 2) {
                if (normal.isNotEmpty()) {
                    out += Span(normal.toString())
                    normal.clear()
                }
                out += Span(plain.substring(i + 2, end), bold = true)
                i = end + 2
            } else {
                normal.append(plain[i])
                i++
            }
        }
        if (normal.isNotEmpty()) out += Span(normal.toString())
        return out
    }

    /** A note as plain text: [spans] without the styling. */
    fun plain(text: String): String = spans(text).joinToString("") { it.text }

    /** Why a failed compare falls back: 403/429 is GitHub's rate limit, no HTTP answer is offline. */
    fun whyFor(httpCode: Int?): Why = when (httpCode) {
        null -> Why.OFFLINE
        403, 429 -> Why.RATE_LIMITED
        else -> Why.UNAVAILABLE
    }

    /**
     * When to try GitHub again after a rate limit: its `x-ratelimit-reset` (Unix seconds), else
     * `retry-after` (seconds), else a minute from [nowMs].
     */
    fun retryAt(nowMs: Long, resetHeader: String?, retryAfterHeader: String?): Long {
        resetHeader?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let { return it * 1000 }
        retryAfterHeader?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let { return nowMs + it * 1000 }
        return nowMs + TimeUnit.MINUTES.toMillis(1)
    }

    /**
     * The release notes' bullets ("- Title (#12)", wrapped lines joined, **bold** kept for the sheet)
     * without the title line, the headings or the hidden build marker; the paragraphs when there
     * are no bullets. "No notes" is none.
     */
    fun releaseNotes(body: String?): List<String> {
        val blocks = noteBlocks(UpdateVersion.stripBuildMarker(body))
        val bullets = blocks.filterIsInstance<NoteBlock.Bullet>().map { it.text }
        return bullets.ifEmpty { blocks.filterIsInstance<NoteBlock.Paragraph>().map { it.text } }
    }

    private val BUILD_LINE_RE = Regex("""^Build \d+ from [0-9a-fA-F]{7,40}\b""")

    /** The sheet's line under "Updates": what is installed and what is offered. */
    data class Header(val versions: Boolean, val from: String, val to: String)

    /**
     * Both stable: versions ("1.0.0 → 1.1.0"). Otherwise build numbers ("Build #390 → #394"), the
     * offered stable release by its version; an empty [Header.from] is a local build.
     */
    fun header(installed: UpdateVersion.BuildId, latest: UpdateVersion.BuildId): Header = when {
        installed.isStable && latest.isStable -> Header(true, installed.version, latest.version)
        else -> Header(
            versions = false,
            from = if (installed.build > 0) "#${installed.build}" else "",
            to = if (latest.isStable) latest.version else "#${latest.build}",
        )
    }

    /** Units of a commit's age, as Origami's ChangesDialog counts them ("8m", "3h", "2d"). */
    enum class AgeUnit { JUST_NOW, MINUTES, HOURS, DAYS, WEEKS, MONTHS, YEARS }

    data class Age(val unit: AgeUnit, val count: Long)

    /** How long ago [iso] was at [nowMs]; null when it can't be read (the sheet then shows the date). */
    fun age(nowMs: Long, iso: String): Age? {
        val then = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull() ?: return null
        val diff = (nowMs - then).coerceAtLeast(0)
        val days = TimeUnit.MILLISECONDS.toDays(diff)
        return when {
            diff < TimeUnit.MINUTES.toMillis(1) -> Age(AgeUnit.JUST_NOW, 0)
            diff < TimeUnit.HOURS.toMillis(1) -> Age(AgeUnit.MINUTES, TimeUnit.MILLISECONDS.toMinutes(diff))
            diff < TimeUnit.DAYS.toMillis(1) -> Age(AgeUnit.HOURS, TimeUnit.MILLISECONDS.toHours(diff))
            days < 7 -> Age(AgeUnit.DAYS, days)
            days < 30 -> Age(AgeUnit.WEEKS, days / 7)
            days < 365 -> Age(AgeUnit.MONTHS, days / 30)
            else -> Age(AgeUnit.YEARS, days / 365)
        }
    }
}
