/*
 * Copyright (C) 2026 dawnofwar911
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

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import dev.dawnofwar911.enhancedfeed.R
import dev.dawnofwar911.enhancedfeed.feed.Edition
import dev.dawnofwar911.enhancedfeed.feed.FeedStore
import java.util.Locale

/** "United Kingdom · English", in the app's language. */
@Composable
internal fun editionName(edition: Edition, withLanguage: Boolean = true): String {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val country = Locale.Builder().setRegion(edition.country).build().getDisplayCountry(locale)
    if (!withLanguage) return country
    val language = Locale.forLanguageTag(edition.hl).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    return stringResource(R.string.edition_entry, country, language)
}

/**
 * Your feed › Edition ([Edition]): a list of editions; picking another asks first, then switches
 * (Google News topics move, the region's built-ins are replaced, your own publications stay).
 */
@Composable
internal fun EditionGroup(store: FeedStore) {
    val edition by store.edition.collectAsState()
    var pending by remember { mutableStateOf<Edition?>(null) }
    val names = Edition.entries.associateWith { editionName(it) }
    PreferenceGroup(heading = stringResource(R.string.edition_heading), description = stringResource(R.string.edition_note)) {
        ListPreference(
            entries = Edition.entries.map { ListPreferenceEntry(it, names.getValue(it)) },
            value = edition,
            onValueChange = { if (it != edition) pending = it },
            label = stringResource(R.string.edition_label),
            icon = Icons.Rounded.Public,
            modifier = Modifier.searchTarget(SettingsOption.EDITION),
        )
    }
    pending?.let { next ->
        val country = editionName(next, withLanguage = false)
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.edition_confirm_title, country)) },
            text = { Text(stringResource(R.string.edition_confirm_body, country)) },
            confirmButton = {
                TextButton(onClick = {
                    store.setEdition(next)
                    pending = null
                }) { Text(stringResource(R.string.edition_confirm_switch)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}
