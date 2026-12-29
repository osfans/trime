/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun PreferenceSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val theme = LocalPreferenceTheme.current
    Column(modifier = modifier.fillMaxWidth()) {
        if (title.isNotBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(theme.sectionTitlePadding),
            )
        }
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = theme.sectionHorizontalPadding),
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun PreferenceDivider(hasLeadingIcon: Boolean = true) {
    val theme = LocalPreferenceTheme.current
    HorizontalDivider(
        modifier = Modifier.padding(
            start = if (hasLeadingIcon) theme.dividerStartWithIcon else theme.dividerStartWithoutIcon,
            end = theme.dividerEnd,
        ),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}
