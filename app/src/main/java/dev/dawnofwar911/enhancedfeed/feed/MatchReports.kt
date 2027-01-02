/*
 * Copyright (C) 2027 dawnofwar911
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

package dev.dawnofwar911.enhancedfeed.feed

import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import java.text.Normalizer
import java.util.Locale

/**
 * Enhanced Feed: Settings › Your feed › "Match reports: only teams you follow" (on by default).
 * A football match report ("Blackpool 2-2 Doncaster", "Blackpool 2 Doncaster 2", "LIVE: Blackpool
 * vs Doncaster", "Arsenal player ratings vs Chelsea") is hidden unless one of its teams is one you
 * follow: a team in the top strip's football pill, a topic you follow, an interest you follow
 * (Follow on a card, Your interests) or one the learning has a strong liking for ([Follows]).
 * "Less like this" would cool all football, your own team included; this only takes away the
 * scores of teams you don't care about. Pure Kotlin, on the phone, unit tested (MatchReportsTest).
 *
 * A story only counts as a match report in a football setting ([setting]): a football topic
 * ("Football", "Premier League"), a football link (/football/, /soccer/) or a football outlet, or
 * a general sport one (Top stories › Sport, Sky Sports) when nothing names another sport. So an
 * election "3-2", a "24-7" service, a cricket, rugby or tennis score never counts.
 *
 * The ranker's cards are filtered ([filter]) after ranking, in the app and on the -1 page alike
 * (both use FeedRepository): a card goes only when every one of its stories is a hidden match
 * report. Hidden stories are never on screen, so they are never seen, skipped or learned from.
 */
object MatchReports {
    /** The most goals one side scores in a football headline we believe. */
    const val MAX_GOALS = 15

    /** Under a general sport topic, both sides' goals together at most (rugby and basketball score more). */
    const val MAX_SPORT_TOTAL = 12

    /** How strong a learned interest must be (log multiplier, about ×1.6) to count as following a team. */
    const val STRONG_INTEREST_LOG = 0.47

    /** A match report, with its teams as the headline writes them when it names them. */
    data class Report(val home: String? = null, val away: String? = null)

    /** How sure we are a story is about football. */
    enum class Setting { FOOTBALL, SPORT, NONE }

    // ---- Detecting a match report ----

    private const val LETTER_WORD = "\\p{Lu}[\\p{L}\\p{M}\\d'\u2019.\\-]*"
    private const val CONNECTOR = "(?:&|and|de|del|da|do|di|of|upon|on|am|la|le)"
    private const val TEAM = "$LETTER_WORD(?:\\s+(?:$CONNECTOR\\s+)?$LETTER_WORD){0,3}"

    /** "Blackpool 2-2 Doncaster", "Bayern 2:1 Dortmund", "Man Utd 1 – 0 Arsenal". */
    private val SCORELINE = Regex("(?<![\\p{L}\\d])($TEAM)\\s+(\\d{1,2})\\s*[-\u2013\u2014:]\\s*(\\d{1,2})\\s+($TEAM)")

    /** "Blackpool 2 Doncaster 2" (the tabloids' form), at the start of the headline. */
    private val SPACED = Regex("^($TEAM)\\s+(\\d{1,2}),?\\s+($TEAM)\\s+(\\d{1,2})(?![\\p{L}\\d.,%])")

    /** "Blackpool v Doncaster", "Blackpool vs. Doncaster", "Blackpool versus Doncaster". */
    private val VERSUS = Regex("(?<![\\p{L}\\d])($TEAM)\\s+(?:v|vs|vs\\.|versus)\\s+($TEAM)")

    /** "Arsenal player ratings vs Chelsea", "Tottenham ratings against Chelsea". */
    private val RATINGS = Regex("(?<![\\p{L}\\d])($TEAM)\\s+(?:[Pp]layer\\s+)?[Rr]atings\\s+(?:v|vs|vs\\.|versus|against|in|at|from)\\s+($TEAM)")

    /** A score on its own ("beat Chelsea 2-1"): not a formation (4-4-2), a range (3-6 weeks), money or a season (2025-26). */
    private val BARE_SCORE = Regex(
        "(?<![\\p{L}\\d\\-\u2013.:/£$€])(\\d{1,2})\\s?[-\u2013]\\s?(\\d{1,2})(?![\\d\\-\u2013:/.,%]|\\s?(?:weeks?|months?|days?|years?|yrs?|hours?|hrs?|mins?|minutes?|seconds?|games?|matches|match|fixtures?|million|m|bn|k|goals?|points?|pts|players?|times?|per|more|extra|new|signings?|additions?|changes?|of)\\b)",
    )

    /** Two tennis sets in a row ("6-4 6-3"), not football. */
    private val TENNIS_SETS = Regex("\\b([0-7])-([0-7])[,;]?\\s+([0-7])-([0-7])\\b")

    /** Words before a scoreline that are part of the headline, not a team ("LIVE: …", "Player ratings: …"). */
    private val LEADING = Regex(
        "^(?:(?:live|report|match report|ft|full[- ]time|half[- ]time|ht|result|results|reaction|highlights|player ratings|ratings|verdict|recap|watch)\\s*[:|\\-\u2013\u2014]\\s*)+",
        RegexOption.IGNORE_CASE,
    )

    /** Headline words after a team name that aren't part of it (Title Case headlines run them on). */
    private val TRAILING_WORDS = setOf(
        "live", "report", "match", "player", "players", "ratings", "rating", "highlights", "reaction", "score", "scores",
        "result", "results", "updates", "update", "recap", "as", "it", "happened", "verdict", "talking", "points",
        "preview", "prediction", "stream", "blog", "commentary", "analysis", "at", "in", "after", "with",
    )

    /** First words that make a number headline, not a team ("Top 10 …", "Gameweek 12-14 …"). */
    private val NOT_A_TEAM_START = setOf(
        "top", "best", "worst", "the", "week", "gameweek", "matchday", "round", "part", "day", "chapter", "episode",
        "season", "under", "over", "aged", "iphone", "galaxy", "pixel", "windows", "ios", "android", "covid",
    )

    /** A v/vs headline is a match report with one of these ("live", "ratings", "as it happened"). */
    private val REPORT_WORDS = Regex(
        "\\b(?:live|report|ratings|highlights|reaction|result|results|recap|as it happened|talking points|what we learned|things we learned|verdict|full[- ]time|half[- ]time|score|scores|updates|goals)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** A v/vs headline about watching or betting on a match, not reporting it. */
    private val NOT_A_REPORT = Regex(
        "\\b(?:live stream|stream|streaming|how to watch|where to watch|tv channel|what channel|prediction|predictions|preview|odds|betting|tips|tickets|kick-off time|kick off time)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Phrases that make a match report on their own, teams or not, in a football setting. */
    private val REPORT_PHRASES = Regex(
        "\\b(?:match report|player ratings|full-time report|full time report|five things we learned|talking points from)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Words that put a general sport story in football ("goal", "penalty", "striker"). */
    private val FOOTBALL_WORDS = Regex(
        "\\b(?:football|soccer|goal|goals|penalty|penalties|striker|midfielder|defender|goalkeeper|keeper|stoppage time|injury time|equaliser|equalizer|hat-trick|hat trick|own goal|premier league|championship|league one|league two|fa cup|efl|carabao|champions league|europa league|conference league|la liga|serie a|bundesliga|ligue 1|scottish premiership|wsl)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Another sport named in the headline or link: its scores aren't football's. */
    private val OTHER_SPORT = Regex(
        "\\b(?:cricket|wickets?|innings|ashes|t20|odi|test match|test series|(?:first|second|third|fourth|fifth) test|century|bowler|batting|rugby|six nations|super rugby|tennis|atp|wta|wimbledon|grand slam|golf|pga|ryder cup|nfl|touchdown|quarterback|nba|basketball|nhl|ice hockey|hockey|puck|power play|overtime|mlb|baseball|home run|pitcher|darts|snooker|netball|boxing|ufc|mma|formula 1|formula one|f1|grand prix|motogp|cycling|tour de france|afl|gaa|hurling|handball|volleyball|american football|rugby league|rugby union|bowls|badminton|squash)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val OTHER_SPORT_PATH = listOf(
        "/cricket", "/rugby", "/tennis", "/golf", "/nfl", "/nba", "/nhl", "/mlb", "/boxing", "/darts", "/snooker",
        "/formula1", "/formula-1", "/f1/", "/motorsport", "/cycling", "/american-football", "/basketball", "/ice-hockey",
        "/netball", "/mma", "/ufc",
    )

    /** Topics that are football ("Football", "Premier League", "Champions League"…). */
    private val FOOTBALL_TOPIC = Regex(
        "\\b(?:football|soccer|premier league|championship|league one|league two|efl|fa cup|carabao|champions league|europa league|conference league|la liga|laliga|serie a|bundesliga|ligue 1|eredivisie|mls|scottish premiership|spfl|wsl|women's super league|world cup|euro \\d{4}|euros)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val FOOTBALL_PATH = listOf("/football/", "/football-", "/soccer/", "/soccer-", "/sport/football")
    private val FOOTBALL_HOSTS = listOf("football", "soccer", "goal.com", "90min.com", "fourfourtwo.com", "onefootball", "transfermarkt", "whoscored")
    private val FOOTBALL_PUBLISHER = Regex("\\b(?:football|soccer|goal|90min|fourfourtwo|onefootball)\\b")
    private val SPORT_TOPIC = Regex("\\bsports?\\b")
    private val OUTLET_SUFFIX = Regex("\\s+[-|\u2013\u2014]\\s+([^-|\u2013\u2014]{2,60})$")
    private val SPACES = Regex("\\s+")

    /** Whether [item] is a football match report, and its teams when the headline names them. */
    fun detect(item: FeedItem): Report? = detect(item.title, item.summary, item.link, item.topic, item.publisher)

    fun detect(title: String, summary: String? = null, link: String = "", topic: String = "", publisher: String = ""): Report? {
        val setting = setting(topic, link, publisher)
        if (setting == Setting.NONE) return null
        val full = stripOutlet(title.trim(), publisher)
        val head = LEADING.replace(full, "").trim()
        if (head.isEmpty()) return null
        // Another sport named in the headline (or, under a general sport topic, in the summary too) or its link.
        val path = link.lowercase(Locale.ROOT)
        if (OTHER_SPORT.containsMatchIn(head) || OTHER_SPORT_PATH.any { path.contains(it) }) return null
        if (setting == Setting.SPORT && summary != null && OTHER_SPORT.containsMatchIn(summary)) return null
        if (TENNIS_SETS.findAll(head).any { m -> m.groupValues.drop(1).any { it == "6" || it == "7" } }) return null
        val maxGoals = MAX_GOALS

        fun goalsOk(a: String, b: String): Boolean {
            val x = a.toIntOrNull() ?: return false
            val y = b.toIntOrNull() ?: return false
            if (x > maxGoals || y > maxGoals) return false
            return setting == Setting.FOOTBALL || x + y <= MAX_SPORT_TOTAL
        }

        SCORELINE.findAll(head).forEach { m ->
            val (home, a, b, away) = m.destructured
            if (goalsOk(a, b) && teamLike(home) && teamLike(away)) return Report(trimTeam(home), trimTeam(away))
        }
        SPACED.find(head)?.let { m ->
            val (home, a, away, b) = m.destructured
            if (goalsOk(a, b) && teamLike(home) && teamLike(away)) return Report(trimTeam(home), trimTeam(away))
        }
        RATINGS.find(head)?.let { m ->
            val (team, other) = m.destructured
            if (teamLike(team) && teamLike(other)) return Report(trimTeam(team), trimTeam(other))
        }
        VERSUS.find(head)?.let { m ->
            val (home, away) = m.destructured
            val reporting = REPORT_WORDS.containsMatchIn(full) && !NOT_A_REPORT.containsMatchIn(full)
            if (reporting && teamLike(home) && teamLike(away)) return Report(trimTeam(home), trimTeam(away))
        }
        // A score or a report phrase without the teams around it ("Spurs beat Chelsea 2-1").
        val footballish = setting == Setting.FOOTBALL ||
            FOOTBALL_WORDS.containsMatchIn(head) || (summary != null && FOOTBALL_WORDS.containsMatchIn(summary))
        if (!footballish) return null
        if (BARE_SCORE.findAll(head).any { m -> goalsOk(m.groupValues[1], m.groupValues[2]) }) return Report()
        if (REPORT_PHRASES.containsMatchIn(head)) return Report()
        return null
    }

    /** How sure we are that a story from [topic], [link] and [publisher] is about football. */
    fun setting(topic: String, link: String, publisher: String): Setting {
        val t = topic.lowercase(Locale.ROOT)
        val l = link.lowercase(Locale.ROOT)
        val p = publisher.lowercase(Locale.ROOT)
        val host = l.substringAfter("://", l).substringBefore('/')
        val path = l.substringAfter("://", l).let { rest -> if ('/' in rest) rest.substring(rest.indexOf('/')) else "" }
        if (t.contains("american football") || t.contains("fantasy football") || path.contains("/american-football")) return Setting.NONE
        if (FOOTBALL_TOPIC.containsMatchIn(t) && !OTHER_SPORT.containsMatchIn(t)) return Setting.FOOTBALL
        if (FOOTBALL_PATH.any { path.contains(it) }) return Setting.FOOTBALL
        if (FOOTBALL_HOSTS.any { host.contains(it) }) return Setting.FOOTBALL
        if (FOOTBALL_PUBLISHER.containsMatchIn(p)) return Setting.FOOTBALL
        if (SPORT_TOPIC.containsMatchIn(t)) return Setting.SPORT
        if (path.contains("/sport/") || path.contains("/sports/") || path.contains("/sport-")) return Setting.SPORT
        if (p.contains("sport") || p.startsWith("espn")) return Setting.SPORT
        return Setting.NONE
    }

    /** The headline without a trailing " - Outlet" naming [publisher] (Google News adds one). */
    private fun stripOutlet(title: String, publisher: String): String {
        if (publisher.isBlank()) return title
        val m = OUTLET_SUFFIX.find(title) ?: return title
        val suffix = m.groupValues[1].trim()
        return if (suffix.equals(publisher.trim(), ignoreCase = true) || publisher.contains(suffix, ignoreCase = true) || suffix.contains(publisher.trim(), ignoreCase = true)) {
            title.substring(0, m.range.first).trim()
        } else {
            title
        }
    }

    private fun teamLike(name: String): Boolean {
        val first = name.trim().split(SPACES).firstOrNull()?.let(::fold) ?: return false
        return first.isNotEmpty() && first !in NOT_A_TEAM_START
    }

    /** The team without the headline words Title Case runs into it ("Chelsea Player Ratings"). */
    private fun trimTeam(name: String): String {
        val words = name.trim().split(SPACES).toMutableList()
        while (words.size > 1 && fold(words.last()) in TRAILING_WORDS) words.removeAt(words.size - 1)
        while (words.size > 1 && fold(words.first()) in TRAILING_WORDS) words.removeAt(0)
        return words.joinToString(" ")
    }

    // ---- The teams you follow ----

    /** Nicknames and short forms to the name they stand for (both sides folded, see [tokens]). */
    private val ALIASES: Map<String, String> = mapOf(
        "spurs" to "tottenham hotspur",
        "man united" to "manchester united", "man u" to "manchester united", "united" to "manchester united",
        "man city" to "manchester city", "city" to "manchester city",
        "wolves" to "wolverhampton wanderers",
        "boro" to "middlesbrough",
        "west brom" to "west bromwich albion", "baggies" to "west bromwich albion",
        "qpr" to "queens park rangers",
        "nottm forest" to "nottingham forest", "notts forest" to "nottingham forest", "forest" to "nottingham forest",
        "sheff united" to "sheffield united", "sheff wed" to "sheffield wednesday", "wednesday" to "sheffield wednesday",
        "hammers" to "west ham united", "gunners" to "arsenal", "toffees" to "everton", "saints" to "southampton",
        "magpies" to "newcastle united", "blades" to "sheffield united", "owls" to "sheffield wednesday",
        "foxes" to "leicester city", "cherries" to "bournemouth", "seagulls" to "brighton hove albion",
        "canaries" to "norwich city", "hornets" to "watford", "potters" to "stoke city", "bees" to "brentford",
        "villans" to "aston villa", "eagles" to "crystal palace", "palace" to "crystal palace",
        "psg" to "paris saint germain", "paris sg" to "paris saint germain",
        "barca" to "barcelona", "atletico" to "atletico madrid", "atleti" to "atletico madrid",
        "real" to "real madrid", "inter" to "inter milan", "internazionale" to "inter milan", "juve" to "juventus",
        "bayern munchen" to "bayern munich", "bvb" to "borussia dortmund", "dortmund" to "borussia dortmund",
        "gladbach" to "borussia monchengladbach", "leverkusen" to "bayer leverkusen", "koln" to "cologne",
    )

    /** Dropped from every name: they don't tell one team from another. */
    private val DROPPED = setOf("fc", "afc", "cf", "sc", "ac", "the", "and", "of")

    /** On their own these don't name a team ("City", "United", "West"). */
    private val GENERIC = setOf(
        "united", "city", "town", "county", "athletic", "albion", "wanderers", "rovers", "club", "football", "real",
        "sporting", "west", "east", "north", "south", "new", "st", "saint", "de", "la", "park", "women", "womens",
        "ladies", "men", "mens", "u21", "u23", "u18", "academy", "reserves", "b", "ii", "hove", "queens", "borussia",
    )

    /** Words a followed topic or interest can carry that aren't a team ("Premier League", "Tottenham transfer news"). */
    private val NOT_TEAM_WORDS = setOf(
        "league", "cup", "football", "soccer", "sport", "sports", "premier", "premiership", "championship", "liga",
        "laliga", "serie", "bundesliga", "ligue", "eredivisie", "mls", "efl", "spfl", "wsl", "division", "national",
        "super", "news", "transfer", "transfers", "rumours", "rumors", "scores", "results", "fixtures", "live",
        "scottish", "english", "spanish", "italian", "german", "french", "european", "world", "international",
        "f1", "formula", "1", "one", "two",
    )

    /** Lowercase, accents and apostrophes gone ("Atlético" → "atletico", "Nott'm" → "nottm"). */
    private fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("['\u2019.]"), "")

    /** A name as words: folded, "&" and hyphens split, "Utd" as "united". */
    private fun tokens(s: String): List<String> =
        fold(s).replace("&", " and ").split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
            .map { if (it == "utd") "united" else it }

    /** Short forms that only stand for a club when they are the whole team name, not a word in a headline. */
    private val WHOLE_NAME_ONLY = setOf("city", "united", "real", "inter", "wednesday")

    /**
     * A team's words after nicknames ([ALIASES]) and [DROPPED] words; empty when nothing is left.
     * [wholeName]: [words] are a team's whole name (not a run of words from a headline).
     */
    private fun key(words: List<String>, wholeName: Boolean = true): Set<String> {
        val joined = words.joinToString(" ")
        val named = (if (wholeName || joined !in WHOLE_NAME_ONLY) ALIASES[joined] else null)?.split(' ') ?: words
        return named.filterTo(LinkedHashSet()) { it !in DROPPED }
    }

    private fun distinctive(key: Set<String>) = key.any { it !in GENERIC && it.length >= 2 }

    /**
     * The same team: the same words, or one name inside the other when the shorter one says which
     * team it is ("Tottenham" in "Tottenham Hotspur", not "City" in "Manchester City").
     */
    private fun same(a: Set<String>, b: Set<String>): Boolean = when {
        a.isEmpty() || b.isEmpty() -> false
        a == b -> distinctive(a)
        b.containsAll(a) -> distinctive(a)
        a.containsAll(b) -> distinctive(b)
        else -> false
    }

    /**
     * The teams you follow, from every place a team can be followed: the top strip's football
     * teams (name and short name), followed topics, and followed or strongly liked interests.
     * Competition and generic words are taken out of each name first ("Premier League" follows no
     * team; "Tottenham Hotspur transfer news" follows Tottenham Hotspur).
     */
    class Follows(names: Collection<String>) {
        private val keys: List<Set<String>> = names.asSequence()
            .map { tokens(it).filter { w -> w !in NOT_TEAM_WORDS } }
            .map { key(it, wholeName = false) }
            .filter { distinctive(it) }
            .distinct()
            .toList()

        val size: Int get() = keys.size

        fun isEmpty() = keys.isEmpty()

        /** Whether the team called [team] in a headline is one you follow. */
        fun follows(team: String): Boolean {
            val k = key(tokens(team))
            return keys.any { same(k, it) }
        }

        /** Whether [text] names a team you follow anywhere ("Spurs beat Chelsea 2-1"), in runs of up to four words. */
        fun mentioned(text: String): Boolean {
            if (keys.isEmpty()) return false
            val words = tokens(text)
            for (start in words.indices) {
                for (len in 1..minOf(4, words.size - start)) {
                    val k = key(words.subList(start, start + len), wholeName = false)
                    if (keys.any { same(k, it) }) return true
                }
            }
            return false
        }

        companion object {
            val NONE = Follows(emptyList())
        }
    }

    /** The names a football pill team goes by (its name and short name), placeholders left out. */
    fun teamNames(teams: List<GlanceFootballTeams.Team>): List<String> =
        teams.flatMap { listOf(it.name, it.shortName) }.filter { it.isNotBlank() && !it.startsWith("ESPN team ") }.distinct()

    /**
     * Every name a followed team can go by: the football pill's [teams] ([teamNames]), the topics
     * you follow (Google News searches switched on), and the people, teams and topics you follow in
     * Your interests (Follow on a card) or the learning likes strongly ([STRONG_INTEREST_LOG]).
     */
    fun followsOf(interests: InterestModel, sources: List<FeedSource>, teams: List<String>, now: Long): Follows {
        val names = ArrayList<String>(teams)
        sources.filter { it.enabled && it.kind == FeedSource.Kind.GOOGLE_NEWS }.mapTo(names) { it.query ?: it.topic }
        interests.overview(now, limit = 500)
            .filter { !it.muted && (it.kind == InterestKeys.Kind.ENTITY || it.kind == InterestKeys.Kind.TOPIC) }
            .filter { it.pinned || it.score >= STRONG_INTEREST_LOG }
            .mapTo(names) { it.label }
        return Follows(names)
    }

    /** Whether [report] (from the headline [title]) is about a team you follow. */
    fun followed(report: Report, title: String, follows: Follows): Boolean {
        if (follows.isEmpty()) return false
        if (listOfNotNull(report.home, report.away).any { follows.follows(it) }) return true
        return follows.mentioned(title)
    }

    /** Whether [item] is a match report none of whose teams you follow. */
    fun hides(item: FeedItem, follows: Follows): Boolean {
        val report = detect(item) ?: return false
        return !followed(report, item.title, follows)
    }

    /** The cards left, and how many cards and stories were hidden. */
    data class Filtered(val cards: List<FeedCluster>, val hiddenCards: Int, val hiddenStories: Int)

    /**
     * Drops each card whose stories are all match reports you don't follow (a card with one other
     * story, or a report of your team, stays whole). The Top stories card loses just those headlines,
     * and goes when fewer than [topStoriesMin] are left.
     */
    fun filter(cards: List<FeedCluster>, follows: Follows, topStoriesMin: Int = 3): Filtered {
        var hiddenCards = 0
        var hiddenStories = 0
        val out = ArrayList<FeedCluster>(cards.size)
        for (card in cards) {
            if (card.topStories) {
                val kept = card.items.filterNot { hides(it, follows) }
                hiddenStories += card.items.size - kept.size
                // Its spare headlines (FeedCluster.spares) never bring a hidden match report back.
                val spares = card.spares.filterNot { hides(it, follows) }
                if (kept.size == card.items.size) {
                    out += if (spares.size == card.spares.size) card else card.copy(spares = spares)
                } else if (kept.size >= topStoriesMin) {
                    out += card.copy(lead = kept.first(), others = kept.drop(1), spares = spares)
                } else {
                    hiddenCards++
                }
                continue
            }
            if (card.items.all { hides(it, follows) }) {
                hiddenCards++
                hiddenStories += card.items.size
            } else {
                out += card
            }
        }
        return Filtered(out, hiddenCards, hiddenStories)
    }
}
