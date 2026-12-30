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

package dev.dawnofwar911.enhancedfeed.feed

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.util.Log
import androidx.core.content.edit
import dev.dawnofwar911.enhancedfeed.glance.GlanceF1
import dev.dawnofwar911.enhancedfeed.glance.FootballStripLive
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootball
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballClock
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.glance.GlanceNet
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.json.JSONObject

/**
 * Fold Launcher: the compact cards at the top of the feed. Reuses the Glance data code:
 * football from ESPN for the teams picked in Top strip settings (none until one is picked), F1
 * from Jolpica, weather from Open-Meteo at the phone's last known coarse location (no new permission
 * asked; without it there is no weather card). Every source fails on its own without breaking
 * the others.
 */
object FeedStrip {
    private const val TAG = "FeedStrip"
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
    private const val MAX_TEAMS = 4
    private const val FOOTBALL_STATE_FILE = "strip_football"
    private const val KEY_SEEN = "seen"
    private const val FIX_TIMEOUT_MS = 4_000L

    /**
     * Loads every switched-on card. [previousWeather]: the weather card on screen now, kept
     * ([WeatherRules.keepShown]) when this load can't get the weather, so it doesn't vanish.
     */
    suspend fun load(
        context: Context,
        settings: FeedStore.StripSettings,
        now: Long = System.currentTimeMillis(),
        previousWeather: StripItem.Weather? = null,
    ): List<StripItem> =
        coroutineScope {
            val football = async { if (settings.football) safe { football(context, now) } ?: emptyList() else emptyList() }
            val f1 = async { if (settings.f1) safe { listOfNotNull(f1(context, now)) } ?: emptyList() else emptyList() }
            val weather = async {
                if (!settings.weather) {
                    weatherLive = false
                    FeedDiagnostics.weather = "weather: switched off"
                    return@async emptyList()
                }
                val fresh = safe { weather(context, now) }
                if (fresh == null && weatherStatus.startsWith("ok")) weatherStatus = "failed (network or Open-Meteo)"
                weatherLive = fresh != null
                val shown = fresh ?: previousWeather?.takeIf { WeatherRules.keepShown(it.fetchedAt, now) }
                if (fresh == null && shown != null) weatherStatus += "; showing the card from ${clock(shown.fetchedAt)}"
                FeedDiagnostics.weather = "weather: $weatherStatus"
                listOfNotNull(shown)
            }
            // Live first; then the user's order (Settings > Top strip), else whatever starts soonest.
            StripOrder.sort(
                items = football.await() + f1.await() + weather.await(),
                order = settings.order,
                kindOf = StripKind::of,
                live = { (it as? StripItem.Football)?.live == true || (it as? StripItem.F1)?.live == true },
                distance = { sortTime(it, now) },
            )
        }

    private fun sortTime(item: StripItem, now: Long): Long = when (item) {
        is StripItem.Football -> kotlin.math.abs(item.kickOff - now)
        is StripItem.F1 -> item.startsAt?.let { kotlin.math.abs(it - now) } ?: (30 * DAY)
        is StripItem.Weather -> Long.MAX_VALUE
    }

    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.d(TAG, "strip source failed: ${e.javaClass.simpleName} ${e.message}")
        null
    }

    // ---- Football ----

    /**
     * A followed match is in its live window (5 min before kick-off to 5 min after full time), as
     * of the last load: the feed then refreshes the strip every [GlanceFootball.LIVE_POLL_MS] while
     * it is on screen, and at once when it opens. Nothing runs off screen.
     */
    @Volatile var liveWindow = false
        private set

    /** When the next followed match's live window opens, as of the last load, or null. */
    @Volatile var nextLiveWindowAt: Long? = null
        private set

    /** When each live match's shown minute started, for the pill's local ticker (Enhanced Glance's anchors). */
    private val anchors = ConcurrentHashMap<String, GlanceFootballClock.Anchor>()

    /**
     * Enhanced Feed, ported from Enhanced Glance (PR #5): the team page alone misses a match in
     * progress (its nextEvent is already the next fixture, edge-cached for minutes), so each team's
     * matches come from its fixtures list, team page, results when a match may have just been
     * played, and what was seen before ([FootballStripLive]); a match in its live window is read
     * from the league scoreboard, then the summary.
     */
    private suspend fun football(context: Context, now: Long): List<StripItem> {
        val prefs = FeedPrefs.get(context)
        val teams = GlanceFootballTeams.decode(
            prefs.smartspaceFootballTeams.get(),
            prefs.smartspaceFootballTeamId.get(),
            prefs.smartspaceFootballLeague.get(),
        ).take(MAX_TEAMS)
        if (teams.isEmpty()) {
            liveWindow = false
            nextLiveWindowAt = null
            return emptyList()
        }
        val state = context.getSharedPreferences(FOOTBALL_STATE_FILE, Context.MODE_PRIVATE)
        val book = FootballStripLive(FootballStripLive.decode(state.getString(KEY_SEEN, null)), now)
        val logos = HashMap<String, String>()

        // Fixtures (3 h) and the team page (1 h, crests and the next match), every team at once.
        val pages = coroutineScope {
            teams.map { team ->
                async {
                    val fixtures = safe {
                        GlanceFootball.parseSchedule(
                            GlanceNet.get(context, GlanceFootball.fixturesUrl(team.espnId, team.league), GlanceFootball.FIXTURES_MAX_AGE_MS),
                        )
                    }.orEmpty()
                    val page = safe { GlanceNet.get(context, GlanceFootball.teamUrl(team.espnId, team.league), HOUR) }
                    Triple(fixtures, page?.let { runCatching { GlanceFootball.parseTeam(it) }.getOrNull() }, page)
                }
            }.awaitAll()
        }
        pages.forEach { (fixtures, next, page) ->
            fixtures.forEach { book.merge(it) }
            next?.let { book.merge(it) }
            page?.let { logos.putAll(logos(it)) }
        }

        // A schedule that only shows the next fixture: was the previous one just played? (results, 30 min)
        coroutineScope {
            teams.filter { book.needsResultsCheck(it.espnId) }.map { team ->
                async {
                    safe {
                        GlanceFootball.parseSchedule(
                            GlanceNet.get(context, GlanceFootball.resultsUrl(team.espnId, team.league), GlanceFootball.RESULTS_MAX_AGE_MS),
                        ).filter { now - it.kickOff in 0L until FootballStripLive.PREVIOUS_FIXTURE_MS }
                    }.orEmpty()
                }
            }.awaitAll()
        }.flatten().forEach { book.merge(it) }

        // Live: the scoreboard (else the summary), once per match even when two followed teams meet.
        val live = teams.flatMap { book.liveCandidates(it.espnId) }.distinctBy { it.id }
        coroutineScope {
            live.map { m -> async { safe { liveFetch(context, m) } } }.awaitAll()
        }.filterNotNull().forEach { (fresh, seenAt) ->
            book.merge(fresh)
            val merged = book.match(fresh.id) ?: return@forEach
            val anchor = GlanceFootballClock.anchor(merged, seenAt)
            if (anchor == null) {
                anchors.remove(merged.id)
            } else {
                anchors[merged.id] = GlanceFootballClock.refine(anchors[merged.id], anchor, seenAt)
            }
        }
        anchors.keys.retainAll(book.all.filter { it.state == GlanceFootball.State.LIVE }.mapTo(HashSet()) { it.id })

        state.edit { putString(KEY_SEEN, FootballStripLive.encode(book.toSeen())) }
        val teamIds = teams.map { it.espnId }
        liveWindow = book.liveWindow(teamIds)
        nextLiveWindowAt = book.nextWindowAt(teamIds)

        // One pill per match, in team order.
        val seenIds = HashSet<String>()
        return teams.mapNotNull { team ->
            val phase = book.phaseFor(team.espnId) ?: return@mapNotNull null
            if (!seenIds.add(phase.match.id)) return@mapNotNull null
            pill(phase, teams, logos)
        }
    }

    /**
     * Enhanced Glance's liveFetch: the scoreboard, then the summary, each reused for
     * [GlanceFootball.LIVE_MAX_AGE_MS]. With when it was fetched, for the minute ticker.
     */
    private suspend fun liveFetch(context: Context, match: GlanceFootball.Match): Pair<GlanceFootball.Match, Long>? {
        val slug = match.leagueSlug ?: return null
        val sources: List<Pair<String, (String) -> GlanceFootball.Match?>> = listOf(
            GlanceFootball.scoreboardUrl(slug, match.kickOff) to { json: String -> GlanceFootball.parseScoreboard(json, match.id) },
            GlanceFootball.summaryUrl(slug, match.id) to { json: String -> GlanceFootball.parseSummary(json) },
        )
        for ((url, parse) in sources) {
            val parsed = safe {
                parse(GlanceNet.get(context, url, GlanceFootball.LIVE_MAX_AGE_MS, staleOk = false))?.takeIf { it.id == match.id }
            } ?: continue
            return parsed to (GlanceNet.fetchedAt(context, url) ?: System.currentTimeMillis())
        }
        return null
    }

    private fun pill(phase: GlanceFootball.Phase, teams: List<GlanceFootballTeams.Team>, logos: Map<String, String>): StripItem.Football {
        val match = phase.match
        val live = phase is GlanceFootball.Phase.Live
        val scored = phase !is GlanceFootball.Phase.Upcoming
        return StripItem.Football(
            key = "football:${match.id}",
            competition = match.competition,
            homeName = label(match.home, teams),
            awayName = label(match.away, teams),
            homeLogo = crest(match.home, teams, logos),
            awayLogo = crest(match.away, teams, logos),
            // Glance's wording: a live or finished match always shows a score ("0–0" until a goal).
            homeScore = if (scored) match.home.score ?: "0" else null,
            awayScore = if (scored) match.away.score ?: "0" else null,
            kickOff = match.kickOff,
            status = when (phase) {
                is GlanceFootball.Phase.Live -> match.clock
                is GlanceFootball.Phase.FullTime -> "FT"
                is GlanceFootball.Phase.Upcoming -> null
            },
            live = live,
            url = "https://www.espn.co.uk/football/match/_/gameId/${match.id}",
            clock = if (live && GlanceFootballClock.ticks(match)) anchors[match.id] else null,
        )
    }

    /** The user's name for a followed team ("Spurs"), else ESPN's. */
    private fun label(side: GlanceFootball.Side, teams: List<GlanceFootballTeams.Team>): String =
        teams.firstOrNull { it.espnId == side.teamId }?.label ?: side.name

    /** A followed team's own crest, the team page's, else ESPN's crest for that team id (as Glance). */
    private fun crest(side: GlanceFootball.Side, teams: List<GlanceFootballTeams.Team>, logos: Map<String, String>): String? =
        teams.firstOrNull { it.espnId == side.teamId }?.logoUrl
            ?: logos[side.teamId]
            ?: side.teamId.takeIf { id -> id.isNotEmpty() && id.all { it.isDigit() } }
                ?.let { "https://a.espncdn.com/i/teamlogos/soccer/500/$it.png" }

    /** Crest URLs by team id from the team page's nextEvent. */
    private fun logos(json: String): Map<String, String> = runCatching {
        val competitors = JSONObject(json).optJSONObject("team")
            ?.optJSONArray("nextEvent")?.optJSONObject(0)
            ?.optJSONArray("competitions")?.optJSONObject(0)
            ?.optJSONArray("competitors") ?: return emptyMap()
        (0 until competitors.length()).mapNotNull { i ->
            val team = competitors.optJSONObject(i)?.optJSONObject("team") ?: return@mapNotNull null
            val logo = team.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.takeIf { it.isNotBlank() }
                ?: team.optString("logo").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            team.optString("id") to logo
        }.toMap()
    }.getOrDefault(emptyMap())

    // ---- F1 ----

    private suspend fun f1(context: Context, now: Long): StripItem.F1? {
        val weekend = GlanceF1.parse(GlanceNet.get(context, GlanceF1.SCHEDULE_URL, maxAgeMs = 3 * HOUR))
        val session = weekend?.sessions?.firstOrNull { it.end > now }
        if (weekend != null && session != null) {
            val live = now >= session.start
            return StripItem.F1(
                key = "f1:${weekend.season}:${weekend.round}:${session.kind}",
                headline = weekend.shortName,
                detail = sessionName(session.kind),
                startsAt = session.start,
                live = live,
                url = "https://www.formula1.com/en/racing/${weekend.season}",
            )
        }
        // Between seasons: the last result.
        val year = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).year
        for (season in listOf(year, year - 1)) {
            val json = GlanceNet.get(context, "https://api.jolpi.ca/ergast/f1/$season/last/results.json?limit=3", maxAgeMs = 12 * HOUR)
            val race = JSONObject(json).optJSONObject("MRData")?.optJSONObject("RaceTable")
                ?.optJSONArray("Races")?.optJSONObject(0) ?: continue
            val results = race.optJSONArray("Results") ?: continue
            val podium = (0 until minOf(3, results.length())).mapNotNull { i ->
                results.optJSONObject(i)?.optJSONObject("Driver")?.let { d ->
                    d.optString("code").ifBlank { d.optString("familyName") }
                }
            }
            return StripItem.F1(
                key = "f1:result:$season:${race.optString("round")}",
                headline = race.optString("raceName").replace("Grand Prix", "GP"),
                detail = "Result · " + podium.joinToString(" · "),
                startsAt = null,
                live = false,
                url = "https://www.formula1.com/en/results/$season/races",
            )
        }
        return null
    }

    fun sessionName(kind: GlanceF1.Kind): String = when (kind) {
        GlanceF1.Kind.PRACTICE_1 -> "Practice 1"
        GlanceF1.Kind.PRACTICE_2 -> "Practice 2"
        GlanceF1.Kind.PRACTICE_3 -> "Practice 3"
        GlanceF1.Kind.SPRINT_QUALIFYING -> "Sprint qualifying"
        GlanceF1.Kind.SPRINT -> "Sprint"
        GlanceF1.Kind.QUALIFYING -> "Qualifying"
        GlanceF1.Kind.RACE -> "Race"
    }

    // ---- Weather ----

    /**
     * The last load got the weather fresh (not a kept card): [WeatherRules.stripStale] tries again
     * soon when it didn't.
     */
    @Volatile var weatherLive = false
        private set

    /** What the last weather load did, for the debug report (never the place itself). */
    @Volatile private var weatherStatus = "not loaded yet"

    private fun clock(at: Long): String =
        if (at <= 0L) "earlier" else java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

    private suspend fun weather(context: Context, now: Long): StripItem.Weather? {
        val place = weatherPlace(context, now) ?: return null
        val lat = String.format(Locale.US, "%.2f", place.first)
        val lon = String.format(Locale.US, "%.2f", place.second)
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,is_day&hourly=precipitation_probability" +
            "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=2"
        val o = JSONObject(GlanceNet.get(context, url, maxAgeMs = 20 * MINUTE))
        val current = o.optJSONObject("current") ?: return null
        val daily = o.optJSONObject("daily")
        return StripItem.Weather(
            key = "weather",
            temperatureC = current.optDouble("temperature_2m").roundToInt(),
            highC = daily?.optJSONArray("temperature_2m_max")?.optDouble(0)?.takeIf { !it.isNaN() }?.roundToInt(),
            lowC = daily?.optJSONArray("temperature_2m_min")?.optDouble(0)?.takeIf { !it.isNaN() }?.roundToInt(),
            code = current.optInt("weather_code"),
            isDay = current.optInt("is_day", 1) == 1,
            place = null,
            rainAt = rainAt(o),
            url = "https://www.google.com/search?q=weather",
            fetchedAt = GlanceNet.fetchedAt(context, url) ?: now,
        )
    }

    /**
     * Where to read the weather for, rounded to two decimals: Android's last fix; else a place
     * remembered in the last 6 hours; else a fresh fix (only answered while the app counts as in
     * the foreground, so it is short); else a place remembered in the last week. The -1 page and a
     * process the launcher has just bound (after an install or update) usually get no fix from
     * Android, which is what the remembered place is for. Without the permission nothing is used
     * and the remembered place is forgotten.
     */
    private suspend fun weatherPlace(context: Context, now: Long): Pair<Double, Double>? {
        if (!hasLocationPermission(context)) {
            WeatherPlace.forget(context)
            weatherStatus = "none (approximate location not allowed)"
            return null
        }
        lastLocation(context)?.let { return remember(context, it, now, "ok (last known location)") }
        WeatherPlace.read(context, now, WeatherRules.SAVED_PLACE_FRESH_MS)?.let {
            weatherStatus = "ok (remembered place, Android gave no location here)"
            return it
        }
        currentLocation(context)?.let { return remember(context, it, now, "ok (new location fix)") }
        WeatherPlace.read(context, now, WeatherRules.SAVED_PLACE_MAX_MS)?.let {
            weatherStatus = "ok (remembered place, older than 6 h)"
            return it
        }
        weatherStatus = "none (no location from Android yet; it retries when the feed opens)"
        return null
    }

    private fun remember(context: Context, location: Location, now: Long, status: String): Pair<Double, Double> {
        val place = WeatherRules.coarse(location.latitude) to WeatherRules.coarse(location.longitude)
        WeatherPlace.save(context, place, now)
        weatherStatus = status
        return place
    }

    private fun hasLocationPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** One quick fix from the network provider; null when Android doesn't answer in [FIX_TIMEOUT_MS]. */
    private suspend fun currentLocation(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = LocationManager.NETWORK_PROVIDER
        if (runCatching { !lm.isProviderEnabled(provider) }.getOrDefault(true)) return null
        return withTimeoutOrNull(FIX_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val cancel = android.os.CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                try {
                    lm.getCurrentLocation(provider, cancel, context.mainExecutor) { loc -> if (cont.isActive) cont.resume(loc) }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    /** Open-Meteo hourly times are local without an offset; utc_offset_seconds says which. */
    private fun rainAt(o: JSONObject): Long? {
        val hourly = o.optJSONObject("hourly") ?: return null
        val times = hourly.optJSONArray("time") ?: return null
        val chances = hourly.optJSONArray("precipitation_probability") ?: return null
        val offset = java.time.ZoneOffset.ofTotalSeconds(o.optInt("utc_offset_seconds"))
        val now = System.currentTimeMillis()
        for (i in 0 until minOf(times.length(), chances.length())) {
            val at = GlanceNet.parseInstant(times.optString(i), offset) ?: continue
            if (at + HOUR <= now) continue
            if (at - now > 12 * HOUR) break
            if (chances.optInt(i, 0) >= 50) return maxOf(at, now)
        }
        return null
    }

    private fun lastLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return try {
            listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
        } catch (e: SecurityException) {
            null
        }
    }

    /** WMO weather code to a short English description. */
    fun describe(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mainly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 66 -> "Rain"
        65, 67 -> "Heavy rain"
        71, 73, 75, 77 -> "Snow"
        80, 81 -> "Showers"
        82 -> "Heavy showers"
        85, 86 -> "Snow showers"
        95, 96, 99 -> "Thunderstorms"
        else -> "Weather"
    }
}
