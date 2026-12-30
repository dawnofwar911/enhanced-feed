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

package dev.dawnofwar911.enhancedfeed.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import coil.compose.SubcomposeAsyncImage
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefs
import dev.dawnofwar911.enhancedfeed.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedfeed.glance.GlanceNet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The teams the football pill follows and what changes them (ported from Origami's At a Glance
 * picker; the same parts as Enhanced Glance's Football › Your teams / Add a team). [save] writes
 * straight away so quick taps build on each other; [backfill] fills in ESPN's short name ("Spurs")
 * and crest for a team added from search or migrated from the old single-team setting.
 */
internal class FootballTeamsModel(
    val teams: List<GlanceFootballTeams.Team>,
    val save: (List<GlanceFootballTeams.Team>) -> Unit,
    val current: () -> List<GlanceFootballTeams.Team>,
    val backfill: (String) -> Unit,
)

@Composable
internal fun rememberFootballTeams(): FootballTeamsModel {
    val context = LocalContext.current
    val prefs = remember { FeedPrefs.get(context) }
    val legacyId by prefs.smartspaceFootballTeamId.flow.collectAsState(initial = remember { prefs.smartspaceFootballTeamId.getBlocking() })
    val legacyLeague by prefs.smartspaceFootballLeague.flow.collectAsState(initial = prefs.smartspaceFootballLeague.default)
    // Read once before the first frame so the list doesn't flash empty before the saved teams.
    val initialJson = remember { prefs.smartspaceFootballTeams.getBlocking() }
    val json by prefs.smartspaceFootballTeams.flow.collectAsState(initial = initialJson)
    // The latest list, written straight away so quick taps build on each other (like the adapter did).
    val latest = remember { mutableStateOf(initialJson) }
    LaunchedEffect(json) { latest.value = json }
    val teams = remember(json, legacyId, legacyLeague) { GlanceFootballTeams.decode(json, legacyId, legacyLeague) }
    val scope = rememberCoroutineScope()

    fun save(list: List<GlanceFootballTeams.Team>) {
        val encoded = GlanceFootballTeams.encode(list)
        latest.value = encoded
        scope.launch { prefs.smartspaceFootballTeams.set(encoded) }
    }

    fun current() = GlanceFootballTeams.decode(latest.value, legacyId, legacyLeague)

    fun backfill(espnId: String) {
        scope.launch {
            val info = try {
                GlanceFootballTeams.parseTeamInfo(GlanceNet.get(context, GlanceFootballTeams.teamUrl(espnId), DAY_MS))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return@launch
            val list = current()
            if (list.none { it.espnId == espnId }) return@launch
            save(
                list.map { t ->
                    if (t.espnId != espnId) {
                        t
                    } else {
                        t.copy(
                            name = if (t.name.startsWith("ESPN team ")) info.name else t.name,
                            shortName = t.shortName.ifBlank { info.shortName },
                            logoUrl = t.logoUrl ?: info.logoUrl,
                            national = t.national || info.national,
                        )
                    }
                },
            )
        }
    }

    // A team migrated from the old id setting has no name yet.
    LaunchedEffect(teams.map { it.espnId }) {
        teams.filter { it.name.startsWith("ESPN team ") || it.logoUrl == null }.forEach { backfill(it.espnId) }
    }
    return FootballTeamsModel(teams = teams, save = ::save, current = ::current, backfill = ::backfill)
}

/** What the team search and league browsing show: debounced ESPN search, or a league's teams. */
internal class TeamPickerState(queryState: MutableState<String>, leagueState: MutableState<String?>) {
    var query by queryState
    var league by leagueState
    var retry by mutableIntStateOf(0)
    var result by mutableStateOf<PickerResult>(PickerResult.Idle)
}

@Composable
internal fun rememberTeamPicker(): TeamPickerState {
    val context = LocalContext.current
    // The typed search and the picked league survive a fold or unfold, as before.
    val query = rememberSaveable { mutableStateOf("") }
    val league = rememberSaveable { mutableStateOf<String?>(null) }
    val picker = remember { TeamPickerState(query, league) }
    LaunchedEffect(picker.query, picker.league, picker.retry) {
        val q = picker.query.trim()
        val picked = picker.league
        if (q.length < 2 && picked == null) {
            picker.result = PickerResult.Idle
            return@LaunchedEffect
        }
        if (q.length >= 2) delay(SEARCH_DEBOUNCE_MS)
        picker.result = PickerResult.Loading
        picker.result = try {
            PickerResult.Done(if (q.length >= 2) search(context, q) else browse(context, picked!!))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PickerResult.Failed
        }
    }
    return picker
}

/**
 * The first-run setup's football teams page: your teams at the top (order is priority; move with
 * the arrows, rename the card's short name, remove), then the search over ESPN (debounced) and,
 * when the search is empty or ESPN's search is down, browsing by league. Settings split these into
 * Top strip › Football ([FootballSettings]) and its Add a team page ([AddTeamSettings]).
 * Every network call is caught: failures show a retry, never a crash.
 */
@Composable
fun GlanceFootballTeamsPreferences(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = rememberFootballTeams()
    val picker = rememberTeamPicker()
    var editing by remember { mutableStateOf<GlanceFootballTeams.Team?>(null) }

    PreferenceScaffold(
        label = stringResource(id = R.string.glance_football_teams),
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        PreferenceLazyColumn(padding) {
            trackedTeamItems(model, onEdit = { editing = it })
            addTeamItems(model, picker, searchTop = 16.dp)
        }
    }
    editing?.let { team -> ShortNameDialog(team = team, onDismiss = { editing = null }, onSave = { saveShortName(model, team, it); editing = null }) }
}

/**
 * Top strip › Football: the football pill's main switch, the teams it follows (order is priority:
 * move with the arrows, rename the card's short name, remove) and Add a team.
 */
@Composable
fun FootballSettings(navigator: SettingsNavigator) {
    val context = LocalContext.current
    val store = remember { FeedStore.get(context.applicationContext) }
    val strip by store.strip.collectAsState()
    val model = rememberFootballTeams()
    val teams = model.teams
    var editing by remember { mutableStateOf<GlanceFootballTeams.Team?>(null) }
    val full = teams.size >= GlanceFootballTeams.MAX_TEAMS

    PreferenceLayout(label = stringResource(R.string.settings_strip_football), onBack = navigator.back) {
        MainSwitchPreference(
            checked = strip.football,
            onCheckedChange = { store.saveStrip(store.strip.value.copy(football = it)) },
            label = stringResource(R.string.settings_football_pill),
        )
        PreferenceGroup(
            heading = stringResource(R.string.settings_football_your_teams),
            description = stringResource(R.string.settings_football_teams_note),
            modifier = Modifier.searchTarget(SettingsOption.FOOTBALL_TEAMS),
        ) {
            if (teams.isEmpty()) {
                PreferenceTemplate(title = { Text(stringResource(id = R.string.glance_football_no_teams)) })
            }
            teams.forEachIndexed { index, team ->
                key(team.espnId) {
                    TrackedTeamRow(
                        team = team,
                        canMoveUp = index > 0,
                        canMoveDown = index < teams.lastIndex,
                        onMove = { delta -> moveTeam(model, index, delta) },
                        onEdit = { editing = team },
                        onRemove = { model.save(model.current().filterNot { it.espnId == team.espnId }) },
                    )
                }
            }
            PreferenceTemplate(
                title = { Text(stringResource(R.string.settings_football_add_team)) },
                description = if (full) {
                    { Text(stringResource(R.string.settings_football_full, GlanceFootballTeams.MAX_TEAMS)) }
                } else {
                    null
                },
                startWidget = { PreferenceIcon(Icons.Rounded.Add) },
                enabled = !full,
                onClick = { navigator.open(SettingsRoute.ADD_TEAM) },
            )
        }
    }
    editing?.let { team -> ShortNameDialog(team = team, onDismiss = { editing = null }, onSave = { saveShortName(model, team, it); editing = null }) }
}

/** Top strip › Football › Add a team: search ESPN, or browse a league; tap a team to add it. */
@Composable
fun AddTeamSettings(navigator: SettingsNavigator) {
    val model = rememberFootballTeams()
    val picker = rememberTeamPicker()
    // Built here: the list's content isn't composable, its items are.
    val searchModifier = Modifier.searchTarget(SettingsOption.ADD_TEAM)
    PreferenceScaffold(label = stringResource(R.string.settings_football_add_team), onBack = navigator.back) { padding ->
        PreferenceLazyColumn(padding) {
            addTeamItems(model, picker, searchTop = 8.dp, searchModifier = searchModifier)
        }
    }
}

private fun moveTeam(model: FootballTeamsModel, index: Int, delta: Int) {
    val list = model.teams.toMutableList()
    if (index !in list.indices) return
    val to = (index + delta).coerceIn(0, list.lastIndex)
    list.add(to, list.removeAt(index))
    model.save(list)
}

private fun saveShortName(model: FootballTeamsModel, team: GlanceFootballTeams.Team, name: String) {
    model.save(model.current().map { if (it.espnId == team.espnId) it.copy(shortName = name.trim().take(24)) else it })
}

/** Your teams as a group (the setup's page). */
private fun LazyListScope.trackedTeamItems(model: FootballTeamsModel, onEdit: (GlanceFootballTeams.Team) -> Unit) {
    val teams = model.teams
    if (teams.isEmpty()) {
        item {
            PreferenceGroupItem {
                PreferenceTemplate(title = { Text(stringResource(id = R.string.glance_football_no_teams)) })
            }
        }
    } else {
        preferenceGroupItems(
            items = teams,
            isFirstChild = true,
            heading = { stringResource(id = R.string.glance_football_your_teams) },
            key = { _, team -> "tracked-${team.espnId}" },
        ) { index, team ->
            TrackedTeamRow(
                team = team,
                canMoveUp = index > 0,
                canMoveDown = index < teams.lastIndex,
                onMove = { delta -> moveTeam(model, index, delta) },
                onEdit = { onEdit(team) },
                onRemove = { model.save(teams.filterNot { it.espnId == team.espnId }) },
            )
        }
    }
}

/** The search field, the league chips and the results (tap a result to add it). */
private fun LazyListScope.addTeamItems(
    model: FootballTeamsModel,
    picker: TeamPickerState,
    searchTop: androidx.compose.ui.unit.Dp,
    searchModifier: Modifier = Modifier,
) {
    val teams = model.teams
    item {
        PreferenceGroupItem(modifier = searchModifier.padding(top = searchTop)) {
            OutlinedTextField(
                value = picker.query,
                onValueChange = { picker.query = it.take(60) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                singleLine = true,
                label = { Text(stringResource(id = R.string.glance_football_search)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (picker.query.isNotEmpty()) {
                        IconButton(onClick = { picker.query = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = stringResource(id = R.string.glance_football_clear))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { picker.retry++ }),
            )
        }
    }

    if (picker.query.trim().length < 2) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = stringResource(id = R.string.glance_football_browse),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 4.dp).semantics { heading() },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlanceFootballTeams.BROWSE_LEAGUES.forEach { (slug, label) ->
                        FilterChip(
                            selected = picker.league == slug,
                            onClick = { picker.league = if (picker.league == slug) null else slug },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
    }

    when (val r = picker.result) {
        PickerResult.Idle -> Unit
        PickerResult.Loading -> item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }
        PickerResult.Failed -> item {
            PreferenceGroupItem(modifier = Modifier.padding(top = 8.dp)) {
                PreferenceTemplate(
                    title = { Text(stringResource(id = R.string.glance_football_error)) },
                    endWidget = {
                        TextButton(onClick = { picker.retry++ }) {
                            Text(stringResource(id = R.string.glance_football_retry))
                        }
                    },
                )
            }
        }
        is PickerResult.Done -> if (r.teams.isEmpty()) {
            item {
                PreferenceGroupItem(modifier = Modifier.padding(top = 8.dp)) {
                    PreferenceTemplate(title = { Text(stringResource(id = R.string.glance_football_no_results)) })
                }
            }
        } else {
            preferenceGroupItems(
                items = r.teams,
                isFirstChild = false,
                key = { _, team -> "result-${team.espnId}" },
            ) { _, team ->
                val tracked = teams.any { it.espnId == team.espnId }
                val full = teams.size >= GlanceFootballTeams.MAX_TEAMS
                PreferenceTemplate(
                    title = { Text(team.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    description = subtitleOf(team)?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                    startWidget = { Crest(team.logoUrl) },
                    endWidget = {
                        Icon(
                            if (tracked) Icons.Rounded.Check else Icons.Rounded.Add,
                            contentDescription = stringResource(
                                id = if (tracked) R.string.glance_football_added else R.string.glance_football_add,
                            ),
                        )
                    },
                    enabled = tracked || !full,
                    onClick = {
                        if (!tracked && !full) {
                            model.save(model.current() + team.copy(subtitle = null))
                            if (team.shortName.isBlank()) model.backfill(team.espnId)
                        }
                    },
                )
            }
        }
    }
}

internal sealed interface PickerResult {
    data object Idle : PickerResult
    data object Loading : PickerResult
    data object Failed : PickerResult
    data class Done(val teams: List<GlanceFootballTeams.Team>) : PickerResult
}

/** ESPN's web search first, then its common search; both fail = error (the league chips still work). */
private suspend fun search(context: android.content.Context, query: String): List<GlanceFootballTeams.Team> {
    val first = try {
        GlanceFootballTeams.parseSearchV2(GlanceNet.get(context, GlanceFootballTeams.searchUrlV2(query), SEARCH_MAX_AGE_MS))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    if (!first.isNullOrEmpty()) return first
    return GlanceFootballTeams.parseSearchV3(GlanceNet.get(context, GlanceFootballTeams.searchUrlV3(query), SEARCH_MAX_AGE_MS))
}

private suspend fun browse(context: android.content.Context, slug: String): List<GlanceFootballTeams.Team> =
    GlanceFootballTeams.parseLeagueTeams(GlanceNet.get(context, GlanceFootballTeams.leagueTeamsUrl(slug), DAY_MS), slug)

@Composable
private fun subtitleOf(team: GlanceFootballTeams.Team): String? {
    val national = stringResource(id = R.string.glance_football_national)
    return when {
        team.subtitle != null && team.national && !team.subtitle.contains("team", ignoreCase = true) -> "$national · ${team.subtitle}"
        team.subtitle != null -> team.subtitle
        team.national -> national
        else -> null
    }
}

@Composable
private fun TrackedTeamRow(
    team: GlanceFootballTeams.Team,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val type = stringResource(id = if (team.national) R.string.glance_football_national else R.string.glance_football_club)
    PreferenceTemplate(
        title = { Text(team.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = {
            Text(
                stringResource(id = R.string.glance_football_card_name, team.shortName.ifBlank { team.name }, type),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        startWidget = { Crest(team.logoUrl) },
        endWidget = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onMove(-1) }, enabled = canMoveUp) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(id = R.string.glance_football_move_up))
                }
                IconButton(onClick = { onMove(1) }, enabled = canMoveDown) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(id = R.string.glance_football_move_down))
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = stringResource(id = R.string.glance_football_edit_short_name))
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(id = R.string.glance_football_remove))
                }
            }
        },
    )
}

@Composable
private fun Crest(url: String?) {
    val placeholder = @Composable {
        Icon(
            Icons.Rounded.SportsSoccer,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (url == null) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { placeholder() }
        return
    }
    SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        loading = { Box(contentAlignment = Alignment.Center) { placeholder() } },
        error = { Box(contentAlignment = Alignment.Center) { placeholder() } },
    )
}

@Composable
private fun ShortNameDialog(
    team: GlanceFootballTeams.Team,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable(team.espnId) { mutableStateOf(team.shortName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(team.name) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(24) },
                singleLine = true,
                label = { Text(stringResource(id = R.string.glance_football_short_name)) },
                placeholder = { Text(team.name) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }) { Text(stringResource(id = android.R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(id = android.R.string.cancel)) }
        },
    )
}

private const val SEARCH_DEBOUNCE_MS = 400L
private const val SEARCH_MAX_AGE_MS = 10 * 60_000L
private const val DAY_MS = 24 * 60 * 60_000L
