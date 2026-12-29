/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.osfans.trime.R

@Composable
internal fun disabledPreferenceContentColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = LocalPreferenceTheme.current.disabledContentAlpha)

@Composable
private fun LeadingIcon(
    @DrawableRes icon: Int,
    enabled: Boolean,
) {
    val theme = LocalPreferenceTheme.current
    Icon(
        painter = painterResource(icon),
        contentDescription = null,
        modifier = Modifier.size(theme.iconSize),
        tint =
        if (enabled) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            disabledPreferenceContentColor()
        },
    )
}

@Composable
private fun ChevronIcon(enabled: Boolean) {
    val theme = LocalPreferenceTheme.current
    Icon(
        painter = painterResource(R.drawable.ic_sym_chevron_right_24),
        contentDescription = null,
        modifier = Modifier.size(theme.iconSize),
        tint =
        if (enabled) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            disabledPreferenceContentColor()
        },
    )
}

@Composable
internal fun PreferenceRow(
    title: String,
    summary: String?,
    summaryMaxLines: Int,
    @DrawableRes icon: Int?,
    enabled: Boolean,
    modifier: Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val theme = LocalPreferenceTheme.current
    ListItem(
        supportingContent = summary?.takeIf { it.isNotBlank() }?.let {
            {
                Text(
                    text = it,
                    maxLines = summaryMaxLines,
                    overflow = TextOverflow.Ellipsis,
                    color = if (enabled) Color.Unspecified else disabledPreferenceContentColor(),
                )
            }
        },
        leadingContent = icon?.let { res -> { LeadingIcon(res, enabled) } },
        trailingContent = trailingContent,
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) {
        Text(
            text = title,
            maxLines = theme.titleMaxLines,
            overflow = TextOverflow.Ellipsis,
            color = if (enabled) Color.Unspecified else disabledPreferenceContentColor(),
        )
    }
}

@Composable
fun Preference(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    summaryMaxLines: Int = LocalPreferenceTheme.current.summaryMaxLines,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    PreferenceRow(
        title = title,
        summary = summary,
        summaryMaxLines = summaryMaxLines,
        icon = icon,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        trailingContent = if (showChevron) {
            { ChevronIcon(enabled) }
        } else {
            null
        },
    )
}
