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

import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import java.net.URLEncoder
import java.text.Normalizer
import org.json.JSONObject

/**
 * Enhanced Feed: what kind of thing each topic you follow is (docs/SETTINGS.md, "Topics, people &
 * teams"; docs/LEARNING.md, "Follow kinds"). A topic is stored as free text (a Google News search),
 * so "Tottenham Hotspur" and "Electric cars" look the same to the app; this works out which are a
 * person or a sports team, so Your feed › Topics, people & teams can show them under People & teams,
 * and which are a company, a product or a place (those stay under Topics). What is fetched never
 * changes: every chip keeps its Google News search.
 *
 * How a chip is decided ([classify]), first answer wins:
 * 1. Your own choice ("Move to Topics" / "Move to People & teams", [Group]), always.
 * 2. A search written as a query ("Jaguar I-Pace OR electric cars", quotes, site:) is a topic.
 * 3. Wikidata's answer ([Lookup], looked up once and kept for good): the best match for the name,
 *    and its "instance of" (P31) classes, followed up "subclass of" (P279) to a kind we know. A
 *    name Wikidata also knows as a general concept ("gaming", "space", "football": Wikidata writes
 *    those in lower case) is that topic, unless the leading proper noun of that name is a person, a
 *    team or a company ("Jaguar" the marque, "Tesla"): an Austrian town called Gaming or a 2014
 *    game called Space is never what a followed word means ([Lookup.readings]). Answers kept by an
 *    older [LOOKUP_VERSION] are asked again, people and teams aside.
 * 4. The learning: a name it has read in stories as a name is a [Kind.NAME] (it knows it's a name,
 *    not what kind, so it stays under Topics).
 * 5. Otherwise a topic.
 *
 * Only [Kind.PERSON] and [Kind.TEAM] (clubs, national teams, F1 and Formula E teams) go under
 * People & teams. People, teams and companies are also followed as entities in the learning
 * ([followsEntity]), so the ranker and the match-report filter know them by name.
 * Pure Kotlin (org.json only), no network of its own: [Lookup] is handed a fetcher. Unit tested
 * with recorded Wikidata answers (FollowKindsTest).
 */
object FollowKinds {

    /** What a followed name is. Stored by [key]. */
    enum class Kind(val key: String) {
        PERSON("person"),
        TEAM("team"),
        COMPANY("company"),
        PRODUCT("product"),
        PLACE("place"),

        /** The learning has read it in stories as a name, but doesn't know what kind. */
        NAME("name"),
        TOPIC("topic"),
        ;

        companion object {
            fun of(key: String?): Kind? = entries.firstOrNull { it.key == key }
        }
    }

    /** Where a chip's kind came from (Developer options › Follow kinds). */
    enum class Source(val key: String) {
        OVERRIDE("your choice"),
        QUERY("search query"),
        WIKIDATA("wikidata"),
        LEARNING("learning"),

        /** Wikidata was asked and had nothing that matches the name. */
        NOT_FOUND("wikidata: no match"),

        /** Not looked up yet (waiting for Wi-Fi, or the next refresh). */
        PENDING("not looked up yet"),
    }

    /** The section of Topics, people & teams a chip is in. */
    enum class Group(val key: String) {
        TOPICS("topics"),
        PEOPLE_TEAMS("people"),
        ;

        companion object {
            fun of(key: String?): Group? = entries.firstOrNull { it.key == key }
        }
    }

    /** Wikidata's answer for one name: the kind, the item it matched (null when none did), when. */
    data class Verdict(val kind: Kind, val id: String?, val at: Long = 0L)

    /**
     * The version of the lookup's rules the kept answers were made with. Raised when the rules
     * change what a name is: answers from before (people and teams aside, which the change can't
     * move) are dropped when read, so the next run asks again. 2: general concepts ([Lookup.readings]).
     */
    const val LOOKUP_VERSION = 2

    /** What is kept for good: each name's [Verdict] (by [key]) and each Wikidata class's kind. */
    data class Cache(val names: Map<String, Verdict> = emptyMap(), val classes: Map<String, Kind> = emptyMap()) {
        fun encode(): String {
            val o = JSONObject()
            o.put("v", 1)
            o.put("lookup", LOOKUP_VERSION)
            val n = JSONObject()
            names.forEach { (k, v) ->
                n.put(k, JSONObject().put("k", v.kind.key).put("at", v.at).also { if (v.id != null) it.put("q", v.id) })
            }
            o.put("names", n)
            val c = JSONObject()
            classes.forEach { (k, v) -> c.put(k, v.key) }
            o.put("classes", c)
            return o.toString()
        }

        companion object {
            fun decode(s: String?): Cache {
                if (s.isNullOrBlank()) return Cache()
                return try {
                    val o = JSONObject(s)
                    val names = LinkedHashMap<String, Verdict>()
                    o.optJSONObject("names")?.let { n ->
                        n.keys().forEach { k ->
                            val v = n.optJSONObject(k) ?: return@forEach
                            val kind = Kind.of(v.optString("k")) ?: return@forEach
                            names[k] = Verdict(kind, v.optString("q").takeIf { it.isNotBlank() }, v.optLong("at"))
                        }
                    }
                    val classes = LinkedHashMap<String, Kind>()
                    o.optJSONObject("classes")?.let { c -> c.keys().forEach { k -> Kind.of(c.optString(k))?.let { classes[k] = it } } }
                    // Kept by older rules: only people and teams stay; the rest are asked again.
                    val kept = if (o.optInt("lookup", 1) >= LOOKUP_VERSION) names else names.filterValues { it.kind == Kind.PERSON || it.kind == Kind.TEAM }
                    Cache(kept, classes)
                } catch (e: Exception) {
                    Cache()
                }
            }
        }
    }

    /** Your corrections, by [key]: which section a chip goes in. */
    fun encodeOverrides(overrides: Map<String, Group>): String =
        JSONObject().also { o -> overrides.forEach { (k, g) -> o.put(k, g.key) } }.toString()

    fun decodeOverrides(s: String?): Map<String, Group> {
        if (s.isNullOrBlank()) return emptyMap()
        return try {
            val o = JSONObject(s)
            val out = LinkedHashMap<String, Group>()
            o.keys().forEach { k -> Group.of(o.optString(k))?.let { out[k] = it } }
            out
        } catch (e: Exception) {
            emptyMap()
        }
    }

    /** One chip's answer. */
    data class Classification(
        val name: String,
        val kind: Kind,
        val source: Source,
        val wikidataId: String? = null,
        val override: Group? = null,
    ) {
        /** The section it shows in: your choice, else People & teams for a person or a team only. */
        val group: Group get() = override ?: if (kind == Kind.PERSON || kind == Kind.TEAM) Group.PEOPLE_TEAMS else Group.TOPICS

        /**
         * Whether the learning follows it as an entity too (its name's keys pinned): a person, a
         * team, anything you moved to People & teams, and a company (it stays under Topics).
         */
        val followsEntity: Boolean get() = group == Group.PEOPLE_TEAMS || (override == null && kind == Kind.COMPANY)

        /** "team · wikidata Q18741", for Developer options › Follow kinds. */
        fun describe(): String = buildString {
            append(kind.key)
            append(" · ")
            append(source.key)
            if (wikidataId != null) append(" ").append(wikidataId)
            if (override != null) append(" · shown in ").append(if (override == Group.PEOPLE_TEAMS) "People & teams" else "Topics")
        }
    }

    /** The key a name is kept under: case, accents, spacing and punctuation don't count. */
    fun key(name: String): String = fold(name)

    private val NOT_WORD = Regex("[^\\p{L}\\p{Nd}]+")
    private val MARKS = Regex("\\p{M}+")

    private fun fold(s: String): String =
        MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase().replace(NOT_WORD, " ").trim()

    private val QUERY_WORD = Regex("(^|\\s)(OR|AND|NOT)(\\s|$)")
    private val OPERATOR = Regex("(?i)(^|\\s)(-\\S|[a-z]+:\\S)")

    /**
     * Whether [name] is written as a Google News query rather than a name: OR / AND / NOT in
     * capitals, quotes, brackets, a | or an operator (site:, when:, intitle:, -word).
     */
    fun isQuery(name: String): Boolean {
        val t = name.trim()
        return QUERY_WORD.containsMatchIn(t) || t.any { it == '"' || it == '(' || it == ')' || it == '|' || it == '“' || it == '”' } ||
            OPERATOR.containsMatchIn(t)
    }

    /** The learning keys a name is followed by as an entity: its significant words, as stories' entities are keyed. */
    fun entityKeys(name: String): List<String> = StoryClusterer.tokens(name).sorted().map { InterestKeys.entity(it) }

    /** Whether the learning has read [name] in stories as a name: every word of it is an entity it knows. */
    fun learnedName(name: String, model: InterestModel): Boolean {
        val keys = entityKeys(name)
        return keys.isNotEmpty() && keys.all { model.interests.containsKey(it) }
    }

    /** The answer for one chip, in the order the class comment gives. */
    fun classify(name: String, cache: Cache, overrides: Map<String, Group>, learnedName: Boolean): Classification {
        val k = key(name)
        val verdict = cache.names[k]
        val override = overrides[k]
        if (override != null) {
            val kind = when {
                verdict != null && (override == Group.PEOPLE_TEAMS) == (verdict.kind == Kind.PERSON || verdict.kind == Kind.TEAM) -> verdict.kind
                override == Group.PEOPLE_TEAMS -> Kind.NAME
                verdict != null && verdict.kind != Kind.PERSON && verdict.kind != Kind.TEAM -> verdict.kind
                else -> Kind.TOPIC
            }
            return Classification(name, kind, Source.OVERRIDE, verdict?.id, override)
        }
        if (isQuery(name)) return Classification(name, Kind.TOPIC, Source.QUERY)
        if (verdict != null && verdict.id != null) return Classification(name, verdict.kind, Source.WIKIDATA, verdict.id)
        if (learnedName) return Classification(name, Kind.NAME, Source.LEARNING)
        return Classification(name, Kind.TOPIC, if (verdict != null) Source.NOT_FOUND else Source.PENDING)
    }

    /**
     * One line for Copy feed diagnostics and the debug logs: counts only, never the names
     * ("follow kinds: 14 topics, 3 in People & teams; wikidata 9, learning 1, ...").
     */
    fun summary(kinds: List<Classification>): String {
        val people = kinds.count { it.group == Group.PEOPLE_TEAMS }
        val bySource = Source.entries.mapNotNull { src -> kinds.count { it.source == src }.takeIf { it > 0 }?.let { "${src.key} $it" } }
        val byKind = Kind.entries.mapNotNull { k -> kinds.count { it.kind == k }.takeIf { it > 0 }?.let { "${k.key} $it" } }
        return "follow kinds: ${kinds.size} topics, $people in People & teams; by source: " +
            bySource.joinToString(", ").ifEmpty { "-" } + "; by kind: " + byKind.joinToString(", ").ifEmpty { "-" }
    }

    /** Whether [name] still needs a Wikidata lookup. */
    fun needsLookup(name: String, cache: Cache): Boolean = !isQuery(name) && key(name).isNotEmpty() && key(name) !in cache.names

    // ---- Ahead of time, never on page open (FollowKindsRunner, FollowKindsJob) ----

    /**
     * Why a lookup runs: [INSTALL] is the one-off background job after an update or the first
     * launch, [REFRESH] the run after a feed refresh, [ADDED] a topic you just followed.
     */
    enum class Trigger { INSTALL, REFRESH, ADDED }

    /** The network a run has. */
    enum class Network { NONE, METERED, UNMETERED }

    /** Names one batch run looks up at most (the one-off job after an update; a run on Wi-Fi). */
    const val BATCH_NAMES = 40

    /** Names a refresh looks up on mobile data (the rest wait for Wi-Fi, in [jobsFor]'s job). */
    const val REFRESH_METERED_NAMES = 1

    /** How long the Add field waits for a new topic's lookup before adding its chip (then placed by the local guess). */
    const val ADD_WAIT_MS = 1_500L

    /** How long the one-off job after an update waits for Wi-Fi before it may use mobile data. */
    const val MOBILE_FALLBACK_DELAY_MS = 15 * 60_000L

    /**
     * How many names a run of [trigger] may look up on [network]: none offline; one for a topic
     * you just followed (any network, a single small lookup); a batch on Wi-Fi; with Lighter feed
     * on, nothing more on mobile data; otherwise a batch for the one-off job and one for a refresh.
     */
    fun namesAllowed(trigger: Trigger, network: Network, lighterFeed: Boolean): Int = when {
        network == Network.NONE -> 0
        trigger == Trigger.ADDED -> 1
        network == Network.UNMETERED -> BATCH_NAMES
        lighterFeed -> 0
        trigger == Trigger.INSTALL -> BATCH_NAMES
        else -> REFRESH_METERED_NAMES
    }

    /** One background job: whether it waits for an unmetered network, and how long it waits first. */
    data class JobPlan(val unmeteredOnly: Boolean, val delayMs: Long)

    /**
     * The jobs to schedule. After an update or the first launch ([Trigger.INSTALL]): one on Wi-Fi
     * straight away and, in case there's no Wi-Fi, one on any network [MOBILE_FALLBACK_DELAY_MS]
     * later (whichever runs first does the work; the other finds nothing left). Names a refresh
     * left waiting: Wi-Fi only.
     */
    fun jobsFor(trigger: Trigger): List<JobPlan> = when (trigger) {
        Trigger.INSTALL -> listOf(JobPlan(unmeteredOnly = true, delayMs = 0L), JobPlan(unmeteredOnly = false, delayMs = MOBILE_FALLBACK_DELAY_MS))
        Trigger.REFRESH, Trigger.ADDED -> listOf(JobPlan(unmeteredOnly = true, delayMs = 0L))
    }

    /** Whether you follow [name] as a name already (every word's entity key pinned, say from a card's "Follow <name>"). */
    fun followedAsName(name: String, model: InterestModel): Boolean {
        val keys = entityKeys(name)
        return keys.isNotEmpty() && keys.all { model.interests[it]?.pinned == true }
    }

    /**
     * The section [c] shows in on Topics, people & teams. Your choice, a query and anything
     * Wikidata has answered: its [Classification.group]. A name still waiting for Wikidata
     * ([awaitingLookup], looked up or not right now) is placed straight away, silently, by the best
     * local guess: a name ending in a sport ([sportHint]) or one you follow as a name already
     * ([followedName]) in People & teams, otherwise where the learning puts it (a name it has read,
     * or a topic: Topics). There is no "being looked up" state on screen; if Wikidata's answer
     * differs, the chip moves to its section (animated while the page is open).
     */
    fun placement(c: Classification, awaitingLookup: Boolean, followedName: Boolean = false): Group = when {
        c.source == Source.OVERRIDE || c.source == Source.QUERY || !awaitingLookup -> c.group
        followedName || sportHint(c.name) != null -> Group.PEOPLE_TEAMS
        else -> c.group
    }

    // ---- Wikidata ----

    /** Wikidata classes whose kind we know without asking (their subclasses are found by [Lookup]). */
    val KNOWN_CLASSES: Map<String, Kind> = buildMap {
        put("Q5", Kind.PERSON) // human
        listOf(
            "Q12973014", // sports team
            "Q847017", // sports club
            "Q476028", // association football club
            "Q15944511", // association football team
            "Q28083137", // football team
            "Q6979593", // national association football team
            "Q1194951", // national sports team
            "Q10497835", // Formula One team
            "Q13393265", // basketball team
            "Q17156793", // American football team
            "Q4498974", // ice hockey team
        ).forEach { put(it, Kind.TEAM) }
        listOf(
            "Q4830453", // business
            "Q783794", // company
            "Q6881511", // enterprise
            "Q891723", // public company
            "Q786820", // automobile manufacturer
            "Q431289", // brand
            "Q10429667", // car brand
            "Q167270", // trademark
            "Q658255", // subsidiary company
            "Q1589009", // privately held company
        ).forEach { put(it, Kind.COMPANY) }
        listOf(
            "Q2424752", // product
            "Q3231690", // car model
            "Q59773381", // car model series
            "Q811701", // model series
            "Q98924064", // electronic device model series
        ).forEach { put(it, Kind.PRODUCT) }
        listOf(
            "Q515", // city
            "Q6256", // country
            "Q3624078", // sovereign state
            "Q486972", // human settlement
            "Q3957", // town
            "Q532", // village
            "Q1549591", // big city
            "Q1637706", // million city
            "Q5119", // capital city
            "Q1115575", // civil parish
            "Q56061", // administrative territorial entity
            "Q2221906", // geographic location
            "Q82794", // region
        ).forEach { put(it, Kind.PLACE) }
        listOf(
            "Q349", // sport
            "Q623109", // sports league
            "Q15991290", // professional sports league
            "Q13406554", // sports competition
            "Q16521", // taxon
            "Q13442814", // scholarly article
            "Q60147807", // automobile racing series
            "Q4438121", // sports organization (a federation; a team is found first, as a sports team)
        ).forEach { put(it, Kind.TOPIC) }
    }

    /** Requests one name's lookup may make (searches, P31 and P279 claims). */
    const val MAX_FETCHES = 30

    /** Classes followed up per level of "subclass of". */
    const val MAX_LEVEL_WIDTH = 6

    /** Wikimedia disambiguation page: never a match. */
    const val DISAMBIGUATION = "Q4167410"

    private val PRIORITY = listOf(Kind.PERSON, Kind.TEAM, Kind.COMPANY, Kind.PLACE, Kind.PRODUCT, Kind.TOPIC)

    private fun best(kinds: Collection<Kind>): Kind? = PRIORITY.firstOrNull { it in kinds }

    /** One search result: the item, its label, the label or alias the search matched, and its description. */
    data class Candidate(val id: String, val label: String, val matchText: String, val description: String = "")

    fun searchUrl(text: String, language: String): String =
        "https://www.wikidata.org/w/api.php?action=wbsearchentities&format=json&type=item&limit=7" +
            "&language=" + enc(language) + "&uselang=" + enc(language) + "&search=" + enc(text)

    fun claimsUrl(id: String, property: String): String =
        "https://www.wikidata.org/w/api.php?action=wbgetclaims&format=json&entity=" + enc(id) + "&property=" + enc(property)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun parseSearch(json: String): List<Candidate> = try {
        val arr = JSONObject(json).optJSONArray("search")
        (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val o = arr!!.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.startsWith("Q") } ?: return@mapNotNull null
            val label = o.optString("label")
            Candidate(
                id,
                label,
                o.optJSONObject("match")?.optString("text")?.takeIf { it.isNotBlank() } ?: label,
                o.optString("description"),
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun parseClaims(json: String, property: String): List<String> = try {
        val arr = JSONObject(json).optJSONObject("claims")?.optJSONArray(property)
        (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            arr!!.optJSONObject(i)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value")?.optString("id")?.takeIf { it.startsWith("Q") }
        }.distinct()
    } catch (e: Exception) {
        emptyList()
    }

    /**
     * The search results that are [query] (by label or the alias the search matched), best first:
     * the same case ("Jaguar", not "jaguar" the cat), then any case, then ones that start with it
     * ("Tottenham Hotspur" → "Tottenham Hotspur F.C."). Within each, Wikidata's own order. For a
     * headline's names ([Lookup.team]) and a name ending in a sport; a followed name with no sport
     * word is read with [readings].
     */
    fun ranked(query: String, candidates: List<Candidate>): List<Candidate> {
        val q = fold(query)
        if (q.isEmpty()) return emptyList()
        val exact = query.trim()
        fun rank(c: Candidate): Int? {
            val texts = listOf(c.label, c.matchText)
            return when {
                texts.any { it.trim() == exact } -> 0
                texts.any { fold(it) == q } -> 1
                texts.any { fold(it).startsWith("$q ") } -> 2
                else -> null
            }
        }
        return candidates.mapNotNull { c -> rank(c)?.let { c to it } }.sortedBy { it.second }.map { it.first }
    }

    /**
     * How the search results name [query] ([Lookup.classify]): [concepts] match it exactly as a
     * general concept (the matching label or alias starts in lower case, as Wikidata writes common
     * nouns: "gaming" for gambling and video gaming, "space" for the universe, "football" for
     * association football), [names] exactly as a proper noun ("Gaming" the Austrian town, "Space"
     * the 2014 game, "Jaguar" the marque), [longer] start with it ("Tottenham Hotspur F.C."). Each
     * in Wikidata's own order. The case the query is typed in says nothing: a chip is capitalised.
     */
    data class Readings(val concepts: List<Candidate>, val names: List<Candidate>, val longer: List<Candidate>)

    fun readings(query: String, candidates: List<Candidate>): Readings {
        val q = fold(query)
        val concepts = ArrayList<Candidate>()
        val names = ArrayList<Candidate>()
        val longer = ArrayList<Candidate>()
        if (q.isEmpty()) return Readings(concepts, names, longer)
        for (c in candidates) {
            val exact = listOf(c.matchText, c.label).firstOrNull { fold(it) == q }
            when {
                exact != null -> if (exact.firstOrNull { it.isLetter() }?.isLowerCase() == true) concepts += c else names += c
                fold(c.label).startsWith("$q ") || fold(c.matchText).startsWith("$q ") -> longer += c
            }
        }
        return Readings(concepts, names, longer)
    }

    /** The kinds a proper noun must be to win over a general concept of the same name. */
    private val ENTITY_KINDS = setOf(Kind.PERSON, Kind.TEAM, Kind.COMPANY)

    private val TEAM_WORDS = Regex("(^|\\s)(club|team|f c|a f c|fc|afc|racing)(\\s|$)")
    private val NATIONAL_WORD = Regex("(^|\\s)national(\\s|$)")

    /** National team classes (national association football team, national sports team). */
    private val NATIONAL_TEAM_CLASSES = setOf("Q6979593", "Q1194951")

    /** Whether a search result reads like a team by its label or description ("Chelsea F.C.", "Italian Formula One team"). */
    fun teamLike(c: Candidate): Boolean = TEAM_WORDS.containsMatchIn(fold(c.label + " " + c.matchText + " " + c.description))

    /** A name ending in a sport ("McLaren F1", "England football"): [base] before it, the [sport] words. */
    data class SportHint(val base: String, val sport: String, val national: Boolean, val motorsport: Boolean)

    private val NATIONAL_SPORTS = listOf("football", "soccer", "rugby", "cricket", "hockey", "basketball")
    private val MOTORSPORTS = listOf("formula one", "formula 1", "formula e", "f1", "racing", "motorsport")
    private val CLUB_WORDS = listOf("fc", "afc", "cf", "team", "nfl", "nba")

    fun sportHint(name: String): SportHint? {
        val words = name.trim().split(Regex("\\s+"))
        val lower = words.map { it.lowercase() }
        for (n in listOf(2, 1)) {
            if (lower.size <= n) continue
            val tail = lower.takeLast(n).joinToString(" ")
            val national = tail in NATIONAL_SPORTS
            val motor = tail in MOTORSPORTS
            if (national || motor || tail in CLUB_WORDS) {
                return SportHint(words.dropLast(n).joinToString(" "), words.takeLast(n).joinToString(" "), national, motor)
            }
        }
        return null
    }

    /** The other names a team with [hint] may go by on Wikidata: "<name> team", "<base> national <sport> team", "<base> Racing". */
    fun teamRewrites(name: String, hint: SportHint): List<String> {
        val out = ArrayList<String>()
        if (!name.trim().lowercase().endsWith(" team")) out += "${name.trim()} team"
        if (hint.national) out += "${hint.base} national ${hint.sport.lowercase()} team"
        if (hint.motorsport) out += "${hint.base} Racing"
        return out.distinctBy { fold(it) }.filter { fold(it) != fold(name) }
    }

    /**
     * Asks Wikidata what a name is. [fetch] GETs a URL as text (the runner rate-limits and checks
     * the network; tests hand it recorded answers). [classes] is the class cache, added to as
     * classes are worked out. At most [maxFetches] requests per name: past that the answer is
     * [Result.complete] false and isn't kept, so the next run finishes it.
     */
    class Lookup(
        private val fetch: suspend (String) -> String,
        classes: Map<String, Kind> = emptyMap(),
        private val maxFetches: Int = MAX_FETCHES,
    ) {
        /** The class cache as it is now ([classes] plus what this lookup worked out). */
        val classes: MutableMap<String, Kind> = LinkedHashMap(classes)
        private var fetches = 0
        private var exhausted = false

        data class Result(val verdict: Verdict, val complete: Boolean)

        private suspend fun get(url: String, soft: Boolean = false): String? {
            if (fetches >= maxFetches) {
                if (!soft) exhausted = true
                return null
            }
            fetches++
            return fetch(url)
        }

        private fun known(q: String): Kind? = KNOWN_CLASSES[q] ?: classes[q]

        /** One class's kind, following "subclass of" up to [depth] levels; null when it can't be worked out now. */
        private suspend fun classKind(q: String, soft: Boolean = false, depth: Int = 3): Kind? {
            known(q)?.let { return it }
            var level = listOf(q)
            val seen = hashSetOf(q)
            repeat(depth) {
                val next = ArrayList<String>()
                for (c in level) {
                    val json = get(claimsUrl(c, "P279"), soft) ?: return null
                    next += parseClaims(json, "P279").filter { seen.add(it) }
                }
                best(next.mapNotNull { known(it) })?.let { found ->
                    classes[q] = found
                    return found
                }
                level = next.take(MAX_LEVEL_WIDTH)
                if (level.isEmpty()) {
                    classes[q] = Kind.TOPIC
                    return Kind.TOPIC
                }
            }
            classes[q] = Kind.TOPIC
            return Kind.TOPIC
        }

        /** An item's kind from its P31 classes; null for a disambiguation page or an item with none. */
        private suspend fun itemKind(id: String): Kind? {
            val json = get(claimsUrl(id, "P31")) ?: return null
            val p31 = parseClaims(json, "P31")
            lastP31 = p31
            if (p31.isEmpty() || DISAMBIGUATION in p31) return null
            val direct = p31.mapNotNull { known(it) }
            val knownNow = best(direct)
            if (knownNow == Kind.PERSON || knownNow == Kind.TEAM) return knownNow
            // With a kind already known, the other classes are only worked out while the budget lasts.
            val kinds = direct + p31.filter { known(it) == null }.mapNotNull { classKind(it, soft = knownNow != null) }
            val kind = best(kinds) ?: return null
            // A league that is also a limited company ("Premier League") is a topic, not a company.
            return if ((kind == Kind.COMPANY || kind == Kind.PRODUCT) && Kind.TOPIC in direct) Kind.TOPIC else kind
        }

        /** A headline name's answer for [SportTeams]: the team it is (null when none), and whether that is a national team. */
        data class TeamAnswer(val team: Candidate?, val national: Boolean, val complete: Boolean)

        /**
         * Whether [name], read in a sport topic's headline, is a sports team ([SportTeams]). In a
         * sport topic a name is a team before it is a place ("Liverpool", "Chelsea"), so the search
         * results whose label or description reads like a team ([teamLike]: "Chelsea F.C.",
         * "association football club", "Formula One team") are tried first, at most two; with none,
         * only the best match is checked. A team is decided by its P31 classes as [classify] does;
         * [TeamAnswer.national] when its label or description says "national" or its class is a
         * national team. English first, then the edition's language when English has no match.
         */
        suspend fun team(name: String, languages: List<String>): TeamAnswer {
            for (language in languages.distinct()) {
                val matches = search(name, language)
                if (matches.isEmpty()) continue
                val looking = matches.filter { teamLike(it) }
                for (c in if (looking.isNotEmpty()) looking.take(2) else matches.take(1)) {
                    if (itemKind(c.id) == Kind.TEAM) return TeamAnswer(c, national(c), !exhausted)
                }
                return TeamAnswer(null, false, !exhausted)
            }
            return TeamAnswer(null, false, !exhausted)
        }

        private fun national(c: Candidate): Boolean =
            NATIONAL_WORD.containsMatchIn(fold(c.label + " " + c.description)) || lastP31.any { it in NATIONAL_TEAM_CLASSES }

        /** The P31 classes [itemKind] read last. */
        private var lastP31: List<String> = emptyList()

        private suspend fun search(text: String, language: String): List<Candidate> = ranked(text, fetchSearch(text, language))

        private suspend fun fetchSearch(text: String, language: String): List<Candidate> {
            val json = get(searchUrl(text, language)) ?: return emptyList()
            return parseSearch(json)
        }

        /**
         * The kind of [name]: the best-matching search result in each of [languages] in turn
         * (English, then the edition's language). A name ending in a sport prefers a team among the
         * top three matches, then tries [teamRewrites] ("England football" → England national
         * football team). Otherwise, when Wikidata knows the name as a general concept
         * ([readings]), it is that topic unless the leading proper noun of the name (the first of
         * two with a kind) is a person, a team or a company; with no such concept, the first match
         * with a kind wins.
         */
        suspend fun classify(name: String, languages: List<String>, now: Long = 0L): Result {
            val hint = sportHint(name)
            for (language in languages.distinct()) {
                if (hint == null) {
                    val found = fetchSearch(name, language)
                    val r = readings(name, found)
                    if (r.concepts.isNotEmpty()) {
                        for (c in r.names.take(2)) {
                            val kind = itemKind(c.id) ?: continue
                            if (kind in ENTITY_KINDS) return Result(Verdict(kind, c.id, now), !exhausted)
                            break
                        }
                        return Result(Verdict(Kind.TOPIC, r.concepts.first().id, now), !exhausted)
                    }
                    var first: Pair<Candidate, Kind>? = null
                    for (c in (r.names + r.longer).take(3)) {
                        first = c to (itemKind(c.id) ?: continue)
                        break
                    }
                    first?.let { (c, kind) -> return Result(Verdict(kind, c.id, now), !exhausted) }
                    continue
                }
                val matches = search(name, language)
                var first: Pair<Candidate, Kind>? = null
                for (c in matches.take(3)) {
                    val kind = itemKind(c.id) ?: continue
                    if (first == null) first = c to kind
                    if (hint == null) break
                    if (kind == Kind.TEAM) return Result(Verdict(Kind.TEAM, c.id, now), true)
                }
                if (hint != null) {
                    for (rewrite in teamRewrites(name, hint)) {
                        for (c in search(rewrite, language).take(2)) {
                            if (itemKind(c.id) == Kind.TEAM) return Result(Verdict(Kind.TEAM, c.id, now), true)
                        }
                    }
                }
                first?.let { (c, kind) -> return Result(Verdict(kind, c.id, now), !exhausted) }
            }
            return Result(Verdict(Kind.TOPIC, null, now), !exhausted)
        }
    }
}
