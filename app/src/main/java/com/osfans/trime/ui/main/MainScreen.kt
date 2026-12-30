/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceSection

private data class MainEntry(
    @StringRes val title: Int,
    @DrawableRes val icon: Int,
    val route: NavigationRoute,
)

private val mainSections =
    listOf(
        R.string.section_input to
            listOf(
                MainEntry(R.string.general, R.drawable.ic_sym_tune_24, NavigationRoute.General),
                MainEntry(R.string.schemata, R.drawable.ic_sym_translate_24, NavigationRoute.SchemaList),
                MainEntry(R.string.user_dictionary, R.drawable.ic_sym_menu_book_24, NavigationRoute.UserDict),
            ),
        R.string.section_appearance to
            listOf(
                MainEntry(
                    R.string.virtual_keyboard,
                    R.drawable.ic_sym_keyboard_24,
                    NavigationRoute.VirtualKeyboard,
                ),
                MainEntry(
                    R.string.candidates_window,
                    R.drawable.ic_sym_view_agenda_24,
                    NavigationRoute.CandidatesWindow,
                ),
                MainEntry(R.string.theme, R.drawable.ic_sym_palette_24, NavigationRoute.Theme),
            ),
        R.string.section_data to
            listOf(
                MainEntry(R.string.profile, R.drawable.ic_sym_folder_managed_24, NavigationRoute.Profile),
                MainEntry(R.string.clipboard, R.drawable.ic_sym_content_paste_24, NavigationRoute.Clipboard),
            ),
        R.string.section_system to
            listOf(
                MainEntry(
                    R.string.advanced,
                    R.drawable.ic_sym_settings_applications_24,
                    NavigationRoute.Advanced,
                ),
                MainEntry(R.string.developer, R.drawable.ic_sym_code_24, NavigationRoute.Developer),
            ),
        R.string.section_about to
            listOf(
                MainEntry(R.string.about_trime, R.drawable.ic_sym_info_24, NavigationRoute.About),
            ),
    )

@Composable
fun MainScreen(
    onNavigate: (NavigationRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
    ) {
        items(
            items = mainSections,
            key = { it.first },
            contentType = { "main-section" },
        ) { (sectionTitle, entries) ->
            PreferenceSection(title = stringResource(sectionTitle)) {
                entries.forEachIndexed { index, entry ->
                    Preference(
                        title = stringResource(entry.title),
                        icon = entry.icon,
                        onClick = { onNavigate(entry.route) },
                    )
                    if (index != entries.lastIndex) PreferenceDivider()
                }
            }
        }
    }
}
