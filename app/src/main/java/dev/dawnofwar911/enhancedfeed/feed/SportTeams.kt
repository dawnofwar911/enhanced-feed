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

import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Network
import java.text.Normalizer
import org.json.JSONObject

/**
 * Enhanced Feed: a general sport topic gives general news, not every club's (docs/SETTINGS.md,
 * "Team stories in sport topics"). Following "Football", "F1" or "Cricket" fetches a Google News
 * search that is mostly individual clubs' stories; those of a team you don't follow are kept out of
 * that topic's stories, while league-wide stories, tournaments and national teams stay. A team you
 * follow (People & teams, the football pill, Follow on a card, a strong liking) keeps its stories.
 *
 * - **A sport topic** ([isSportTopic]): a followed Google News topic that is not a person or a team
 *   (FollowKinds) and whose every word, news words aside, is sport vocabulary ("Football",
 *   "Premier League", "Formula 1", "Rugby union", "Women's football"). "Tottenham Hotspur" or
 *   "England cricket" are not. No sport is hard-coded beyond the vocabulary.
 * - **A team in a headline**: the names in its headline ([runs]: runs of capitalised words) are
 *   matched against the clubs known ([withSeed], longest first): the football clubs built in
 *   ([SportTeamsSeed], known from the first ranking, offline) and the names already looked up
 *   ([Cache]). A built-in name counts only where it ends its run of capitals ("Monaco" in "Monaco
 *   Grand Prix" is the race, "Newcastle" in "Newcastle Falcons" the rugby club). A name is looked up
 *   once on Wikidata ([FollowKinds.Lookup.team], in [FollowKindsRunner] after every refresh, the
 *   background refresh included, which waits for it: rate-limited with the follow kinds, at most
 *   [namesAllowed] per refresh) and kept ([MAX_NAMES] at most): a club, a national team, or neither.
 *   Nothing is looked up while ranking; a name not known yet counts as not a team, so a story shows
 *   until its team is known.
 * - **The rule** ([Filter.hides]): a story from a sport topic whose headline names a club (not a
 *   national team) is left out unless it names a team you follow, or names [ROUNDUP_CLUBS] clubs or
 *   more (a league-wide round-up). Applied before ranking, so a left-out story is never seen, skipped
 *   or learned from, and the same story from another source (a publication, Top stories) still shows.
 *
 * Pure Kotlin (org.json only), unit tested (SportTeamsTest).
 */
object SportTeams {

    /** What a headline name turned out to be. */
    enum class Verdict(val key: String) {
        CLUB("club"),
        NATIONAL("national"),
        NONE("none"),
        ;

        companion object {
            fun of(key: String?): Verdict? = entries.firstOrNull { it.key == key }
        }
    }

    /**
     * One name's answer: the verdict, the Wikidata item and sport ([sportOf] its description) for a
     * team, when; [builtIn] for a club from [SportTeamsSeed] (never stored).
     */
    data class Entry(val verdict: Verdict, val id: String? = null, val at: Long = 0L, val sport: String? = null, val builtIn: Boolean = false)

    /** Names kept at most; past that the oldest answers go (and are looked up again if they come back). */
    const val MAX_NAMES = 3_000

    /** A headline naming this many different clubs is a round-up, not one club's story. */
    const val ROUNDUP_CLUBS = 3

    /** Names one refresh may look up on Wi-Fi, and on mobile data (none with Lighter feed on there). */
    const val UNMETERED_NAMES = 25
    const val METERED_NAMES = 4

    /** Requests one name's lookup may make (a search and a few claims). */
    const val MAX_FETCHES = 12

    /** The longest name, in words, looked up or matched. */
    const val MAX_WORDS = 4

    /** The names looked up so far, by [key]. */
    data class Cache(val names: Map<String, Entry> = emptyMap()) {
        val clubs: Int get() = names.values.count { it.verdict == Verdict.CLUB }

        /** This cache with [added], the oldest dropped past [max]. */
        fun plus(added: Map<String, Entry>, max: Int = MAX_NAMES): Cache {
            if (added.isEmpty()) return this
            val all = LinkedHashMap(names)
            all.putAll(added)
            if (all.size <= max) return Cache(all)
            val kept = all.entries.sortedByDescending { it.value.at }.take(max).associateTo(LinkedHashMap()) { it.key to it.value }
            return Cache(kept)
        }

        fun encode(): String {
            val n = JSONObject()
            names.forEach { (k, e) ->
                n.put(
                    k,
                    JSONObject().put("v", e.verdict.key).put("at", e.at).also {
                        if (e.id != null) it.put("q", e.id)
                        if (e.sport != null) it.put("s", e.sport)
                    },
                )
            }
            return JSONObject().put("v", 1).put("names", n).toString()
        }

        companion object {
            fun decode(s: String?): Cache {
                if (s.isNullOrBlank()) return Cache()
                return try {
                    val n = JSONObject(s).optJSONObject("names") ?: return Cache()
                    val out = LinkedHashMap<String, Entry>()
                    n.keys().forEach { k ->
                        val o = n.optJSONObject(k) ?: return@forEach
                        val v = Verdict.of(o.optString("v")) ?: return@forEach
                        out[k] = Entry(v, o.optString("q").takeIf { it.isNotBlank() }, o.optLong("at"), o.optString("s").takeIf { it.isNotBlank() })
                    }
                    Cache(out)
                } catch (e: Exception) {
                    Cache()
                }
            }
        }
    }

    /** The built-in clubs ([SportTeamsSeed]) by [key]. */
    val SEED: Cache by lazy {
        val names = LinkedHashMap<String, Entry>()
        for ((id, all) in SportTeamsSeed.CLUBS) {
            for (name in all) names[key(name)] = Entry(Verdict.CLUB, id, 0L, SportTeamsSeed.SPORT, builtIn = true)
        }
        Cache(names)
    }

    /** The clubs built in: how many ([SportTeamsSeed]). */
    val seedClubs: Int get() = SportTeamsSeed.CLUBS.size

    /** The names known for matching: the built-in clubs, then [looked] up (a looked-up answer wins). */
    fun withSeed(looked: Cache): Cache = Cache(SEED.names + looked.names)

    /** The answer kept for a lookup. */
    fun entry(answer: FollowKinds.Lookup.TeamAnswer, now: Long): Entry = when {
        answer.team == null -> Entry(Verdict.NONE, null, now)
        answer.national -> Entry(Verdict.NATIONAL, answer.team.id, now, sportOf(answer.team.description))
        else -> Entry(Verdict.CLUB, answer.team.id, now, sportOf(answer.team.description))
    }

    /** How many names a refresh may look up on [network]. */
    fun namesAllowed(network: Network, lighterFeed: Boolean): Int = when {
        network == Network.NONE -> 0
        network == Network.UNMETERED -> UNMETERED_NAMES
        lighterFeed -> 0
        else -> METERED_NAMES
    }

    // ---- Sport topics ----

    /** Words that make a topic a sport (every word of its name, [FILLER] aside, must be one). */
    private val SPORT_WORDS = setOf(
        "sport", "sports", "football", "soccer", "futbol", "premier", "league", "leagues", "championship", "champions",
        "europa", "conference", "cup", "fa", "efl", "carabao", "world", "euro", "euros", "la", "liga", "laliga", "serie", "a",
        "bundesliga", "ligue", "1", "mls", "wsl", "spfl", "premiership", "division", "national", "super", "f1", "formula",
        "one", "e", "motorsport", "motorsports", "motor", "racing", "grand", "prix", "motogp", "indycar", "nascar", "wec",
        "cricket", "test", "ipl", "t20", "odi", "county", "ashes", "rugby", "union", "six", "nations", "tennis", "atp", "wta",
        "wimbledon", "golf", "pga", "lpga", "ryder", "nfl", "american", "nba", "basketball", "nhl", "ice", "hockey", "mlb",
        "baseball", "cycling", "tour", "de", "france", "boxing", "ufc", "mma", "darts", "snooker", "athletics", "olympics",
        "olympic", "paralympics", "netball", "gaa", "afl", "english", "scottish", "welsh", "irish", "european",
        "international", "domestic",
    )

    /** Words a sport topic can carry that say nothing about what it covers. */
    private val FILLER = setOf(
        "news", "latest", "results", "result", "scores", "score", "live", "fixtures", "transfer", "transfers", "rumours",
        "rumors", "highlights", "the", "and", "or", "men", "mens", "women", "womens", "s",
    )

    /**
     * Whether [name] (a followed topic, classified as [c]) is a general sport topic: not in People &
     * teams and not a person or team, and every word of it, [FILLER] aside, sport vocabulary.
     */
    fun isSportTopic(name: String, c: FollowKinds.Classification?): Boolean {
        if (c != null && (c.group == FollowKinds.Group.PEOPLE_TEAMS || c.kind == FollowKinds.Kind.PERSON || c.kind == FollowKinds.Kind.TEAM)) return false
        val words = fold(name).split(' ').filter { it.isNotEmpty() && it !in FILLER }
        return words.isNotEmpty() && words.all { it in SPORT_WORDS }
    }

    /** Sports by the words that name them, most specific first ("American football" before "football"). */
    private val SPORTS: List<Pair<String, Regex>> = listOf(
        "american football" to "american football|nfl|gridiron",
        "australian football" to "australian rules|afl",
        "gaelic games" to "gaelic|gaa|hurling",
        "rugby" to "rugby|six nations",
        "cricket" to "cricket|ipl|t20|odi|ashes",
        "ice hockey" to "ice hockey|nhl",
        "basketball" to "basketball|nba|wnba",
        "baseball" to "baseball|mlb",
        "motorsport" to "formula|f1|motorsport|motor racing|racing team|motogp|indycar|nascar|rally|wec|grand prix",
        "cycling" to "cycling|tour de france",
        "tennis" to "tennis|wimbledon|atp|wta",
        "golf" to "golf|pga|lpga|ryder",
        "football" to "football|soccer|premier league|la liga|laliga|champions league|europa league|fa cup|efl|carabao|" +
            "serie a|bundesliga|ligue 1|mls|wsl|spfl|world cup|euros",
    ).map { (sport, words) -> sport to Regex("(^|\\s)($words)(\\s|$)") }

    /**
     * The sport [text] names (a topic, or a team's Wikidata description such as "association
     * football club in London"), or null when it names none or several ("Sport").
     */
    fun sportOf(text: String): String? {
        val t = fold(text)
        return SPORTS.firstOrNull { it.second.containsMatchIn(t) }?.first
    }

    /**
     * The sources that are general sport topics (your Google News topics switched on, classified
     * with [cache] and [overrides]), each with its sport ([sportOf]; null for any sport).
     */
    fun lanes(sources: List<FeedSource>, cache: FollowKinds.Cache, overrides: Map<String, FollowKinds.Group>): Map<String, String?> =
        sources.asSequence()
            .filter { it.enabled && it.kind == FeedSource.Kind.GOOGLE_NEWS }
            .map { it to (it.query ?: it.title) }
            .filter { (_, name) -> isSportTopic(name, FollowKinds.classify(name, cache, overrides, learnedName = false)) }
            .associate { (s, name) -> s.id to sportOf(name) }

    /** The Wikidata items of the teams you follow as topics (People & teams). */
    fun followedTeamIds(kinds: List<FollowKinds.Classification>): Set<String> =
        kinds.filter { it.kind == FollowKinds.Kind.TEAM && it.group == FollowKinds.Group.PEOPLE_TEAMS }.mapNotNullTo(HashSet()) { it.wikidataId }

    // ---- Names in a headline ----

    /** The key a name is kept under (as [FollowKinds.key]). */
    fun key(name: String): String = FollowKinds.key(name)

    private val MARKS = Regex("\\p{M}+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{Nd}]+")

    private fun fold(s: String): String =
        MARKS.replace(Normalizer.normalize(s.replace("'s ", " ").replace("\u2019s ", " "), Normalizer.Form.NFD), "").lowercase().replace(NOT_WORD, " ").trim()

    private val SEGMENT_BREAK = Regex("[:;!?|\"\u201C\u201D\u2018]+|\\.\\s+|\\s[-\u2013\u2014]\\s")
    private val SPACES = Regex("\\s+")
    private val EDGE_PUNCT = Regex("^[^\\p{L}\\p{Nd}&]+|[^\\p{L}\\p{Nd}.]+$")

    /** Small words a club's name can have inside it ("Brighton & Hove Albion", "Queen of the South"). */
    private val CONNECTORS = setOf("&", "de", "of", "the", "upon", "la", "del", "da", "do", "di", "am")

    /** A headline's first word that is never part of a name ("Watch: …", "How Arsenal …"). */
    private val STARTERS = setOf(
        "the", "a", "an", "watch", "live", "how", "why", "what", "who", "when", "where", "which", "new", "report", "exclusive",
        "breaking", "opinion", "analysis", "revealed", "confirmed", "official", "is", "are", "can", "will", "should", "could",
        "would", "does", "do", "did", "after", "before", "as", "in", "on", "at", "for", "from", "with", "without", "to",
        "this", "that", "these", "those", "every", "all", "five", "ten", "three", "two", "four", "six", "top", "transfer",
        "transfers", "video", "pictures", "photos", "quiz", "podcast", "ratings", "player", "predicted", "confirmed", "team",
        "news", "latest", "update", "updates", "rumours", "gossip", "done", "deal", "here", "there", "we", "i", "you", "it",
        "he", "she", "they", "his", "her", "their", "our", "my", "if", "but", "and", "or", "so", "no", "not", "why", "more",
    )

    /** One headline word, its punctuation gone, and whether it was possessive ("Arsenal's", "Spurs'"), which ends a name. */
    private data class Word(val text: String, val possessive: Boolean)

    private fun clean(word: String): Word {
        var w = EDGE_PUNCT.replace(word, "")
        var possessive = false
        if (w.endsWith("'s") || w.endsWith("\u2019s")) {
            w = w.dropLast(2)
            possessive = true
        }
        if (w.endsWith("'") || w.endsWith("\u2019")) {
            w = w.dropLast(1)
            possessive = true
        }
        return Word(w, possessive)
    }

    private fun capitalised(w: String) = w.isNotEmpty() && w[0].isUpperCase()

    /** One run of capitalised words and whether it starts its segment (where sentence case capitalises any word). */
    data class Run(val words: List<String>, val atStart: Boolean)

    private fun words(title: String): List<List<Word>> =
        StoryClusterer.stripOutlet(title).split(SEGMENT_BREAK).map { seg -> seg.trim().split(SPACES).map(::clean).filter { it.text.isNotEmpty() } }
            .filter { it.isNotEmpty() }

    private fun segments(title: String): List<List<String>> = words(title).map { seg -> seg.map { it.text } }

    private fun shouting(title: String) = title.any { it.isLetter() } && title.uppercase() == title

    /** Most words capitalised: a Title Case headline, where capitals say nothing about names. */
    fun titleCase(title: String): Boolean {
        val words = segments(title).flatten().filter { it[0].isLetter() && it.lowercase() !in CONNECTORS }
        if (words.size < 4) return false
        return words.count(::capitalised).toDouble() / words.size > 0.6
    }

    /**
     * The runs of capitalised words in [title] (connectors inside a run kept), its outlet left out.
     * A possessive word ends its run ("Arsenal's Saka" is Arsenal, then Saka).
     */
    fun runs(title: String): List<Run> {
        if (shouting(title)) return emptyList()
        val out = ArrayList<Run>()
        for (words in words(title)) {
            val seg = words.map { it.text }
            var i = 0
            while (i < seg.size) {
                if (!capitalised(seg[i])) {
                    i++
                    continue
                }
                val start = i
                val run = arrayListOf(seg[i])
                i++
                while (i < seg.size && !words[i - 1].possessive) {
                    val w = seg[i]
                    if (capitalised(w)) {
                        run += w
                        i++
                    } else if (w.lowercase() in CONNECTORS && i + 1 < seg.size && capitalised(seg[i + 1])) {
                        run += w
                        run += seg[i + 1]
                        i += 2
                    } else {
                        break
                    }
                }
                out += Run(run, atStart = start == 0)
            }
        }
        return out
    }

    /**
     * The names in [items]' headlines worth looking up, most mentioned first, those already in
     * [cache] left out: runs of at most [MAX_WORDS] words from sentence-case headlines (in Title
     * Case every word has a capital), a headline's first word dropped when it is a [STARTERS] word,
     * names made only of sport words ("Premier League") never. A single word that only ever starts a
     * headline ("Defeat", "Arsenal") is looked up only once it shows mid-headline somewhere too.
     */
    fun candidates(items: List<FeedItem>, cache: Cache): List<String> {
        val count = LinkedHashMap<String, Int>()
        val text = HashMap<String, String>()
        val midHeadline = HashSet<String>()
        for (item in items) {
            if (titleCase(item.title)) continue
            for (run in runs(item.title)) {
                var words = run.words
                if (run.atStart && words.first().lowercase() in STARTERS) words = words.drop(1)
                while (words.isNotEmpty() && words.first().lowercase() in CONNECTORS) words = words.drop(1)
                while (words.isNotEmpty() && words.last().lowercase() in CONNECTORS) words = words.dropLast(1)
                if (words.isEmpty() || words.size > MAX_WORDS) continue
                val name = words.joinToString(" ")
                val k = key(name)
                if (k.length < 3 || k in cache.names || k in GENERIC || isSportTopic(name, null)) continue
                count[k] = (count[k] ?: 0) + 1
                text.putIfAbsent(k, name)
                if (!(run.atStart && words.size == run.words.size) || words.size > 1) midHeadline += k
            }
        }
        return count.entries.filter { it.key in midHeadline }
            .sortedByDescending { it.value }
            .map { text.getValue(it.key) }
    }

    /** Words that on their own name no team ("City", "United"): never looked up alone. */
    private val GENERIC = setOf(
        "city", "united", "town", "county", "athletic", "albion", "rovers", "wanderers", "real", "sporting", "rangers",
        "fc", "afc", "club", "team", "sport", "sports", "boss", "manager", "coach", "fans", "star", "captain",
    )

    /** One name found in a headline: how the headline writes it and its answer. */
    data class Found(val text: String, val entry: Entry)

    /** Words that may follow a built-in club's name in its run ("Liverpool FC"). */
    private val CLUB_SUFFIXES = setOf("fc", "afc", "cf")

    /**
     * The names in [title] that [cache] knows, longest first at each place (so "Manchester City"
     * isn't also "Manchester"). A built-in club ([Entry.builtIn]) only where its name ends its run
     * (a club suffix aside): "Monaco Grand Prix" and "Newcastle Falcons" name no football club.
     */
    fun known(title: String, cache: Cache): List<Found> {
        if (cache.names.isEmpty()) return emptyList()
        val out = ArrayList<Found>()
        for (run in runs(title)) {
            val words = run.words
            var i = 0
            while (i < words.size) {
                var len = minOf(MAX_WORDS, words.size - i)
                var found = false
                while (len >= 1) {
                    val text = words.subList(i, i + len).joinToString(" ")
                    val entry = cache.names[key(text)]?.takeIf { e ->
                        !e.builtIn || words.subList(i + len, words.size).all { it.lowercase() in CLUB_SUFFIXES }
                    }
                    if (entry != null) {
                        out += Found(text, entry)
                        found = true
                        break
                    }
                    len--
                }
                i += if (found) len else 1
            }
        }
        return out
    }

    // ---- The rule ----

    /**
     * Leaves a club's stories out of the sport topics [lanes] (source id to its sport) unless it is a
     * team you follow ([follows] by name, [followedIds] by Wikidata item). A club of another sport
     * than the topic's ("Hamilton" the football club in F1) doesn't count. Built once per ranking.
     */
    class Filter(
        private val lanes: Map<String, String?>,
        private val cache: Cache,
        private val follows: MatchReports.Follows,
        private val followedIds: Set<String>,
    ) {
        /** Whether the filter can leave anything out. */
        val active: Boolean = lanes.isNotEmpty() && cache.clubs > 0

        /** Whether [item] is a club's story in a sport topic, of no team you follow. */
        fun hides(item: FeedItem): Boolean {
            if (!active || item.sourceId !in lanes) return false
            val sport = lanes[item.sourceId]
            val clubs = known(item.title, cache).filter {
                it.entry.verdict == Verdict.CLUB && (sport == null || it.entry.sport == null || it.entry.sport == sport)
            }
            if (clubs.isEmpty()) return false
            if (clubs.any { (it.entry.id != null && it.entry.id in followedIds) || follows.follows(it.text) }) return false
            if (follows.mentioned(StoryClusterer.stripOutlet(item.title))) return false
            return clubs.distinctBy { it.entry.id ?: key(it.text) }.size < ROUNDUP_CLUBS
        }
    }

    /**
     * One line for Copy feed diagnostics: counts only, never the names. [looked] is what lookups
     * found (not the built-in clubs), so "clubs known" says where the filter's clubs came from.
     */
    fun summary(hidden: Int, lanes: Int, looked: Cache): String =
        if (lanes == 0) {
            "team stories in sport topics: no sport topics followed"
        } else {
            "team stories left out of sport topics (last ranking): $hidden from $lanes topics; " +
                "clubs known: $seedClubs built in, ${looked.clubs} looked up (${looked.names.size} names looked up)"
        }
}
