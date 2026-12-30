/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.ime.candidates.popup.PopupCandidatesLayout
import com.osfans.trime.ime.candidates.popup.PopupCandidatesMode
import com.osfans.trime.ime.composition.PopupPosition
import com.osfans.trime.ui.preference.ListPreference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceScreen
import com.osfans.trime.ui.preference.PreferenceSection

@Composable
fun CandidatesSettingsScreen(modifier: Modifier = Modifier) {
    val prefs = remember { AppPrefs.defaultInstance().candidates }
    val modes = remember { PopupCandidatesMode.entries }
    val modeLabels = modes.map { stringResource(it.stringRes) }
    val layouts = remember { PopupCandidatesLayout.entries }
    val layoutLabels = layouts.map { stringResource(it.stringRes) }
    val positions = remember { PopupPosition.entries }
    val positionLabels = positions.map { stringResource(it.stringRes) }

    PreferenceScreen {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        ) {
            item(key = "candidates-display", contentType = "settings-section") {
                PreferenceSection(title = stringResource(R.string.section_display)) {
                    ListPreference(
                        delegate = prefs.mode,
                        title = stringResource(R.string.show_candidates_window),
                        values = modes,
                        labels = modeLabels,
                        icon = R.drawable.ic_sym_view_agenda_24,
                    )
                    PreferenceDivider()
                    ListPreference(
                        delegate = prefs.layout,
                        title = stringResource(R.string.candidates_layout),
                        values = layouts,
                        labels = layoutLabels,
                        icon = R.drawable.ic_sym_dashboard_24,
                    )
                }
            }
            item(key = "candidates-position", contentType = "settings-section") {
                PreferenceSection(title = stringResource(R.string.section_position)) {
                    ListPreference(
                        delegate = prefs.position,
                        title = stringResource(R.string.candidates_window_position),
                        values = positions,
                        labels = positionLabels,
                        icon = R.drawable.ic_sym_pin_drop_24,
                    )
                }
            }
        }
    }
}
