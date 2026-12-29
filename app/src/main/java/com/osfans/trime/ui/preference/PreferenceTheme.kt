/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.preference

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class PreferenceTheme(
    val sectionTitlePadding: PaddingValues = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
    val sectionHorizontalPadding: Dp = 12.dp,
    val dividerStartWithIcon: Dp = 56.dp,
    val dividerStartWithoutIcon: Dp = 16.dp,
    val dividerEnd: Dp = 16.dp,
    val iconSize: Dp = 24.dp,
    val titleMaxLines: Int = 2,
    val summaryMaxLines: Int = 3,
    val disabledContentAlpha: Float = 0.38f,
)

val LocalPreferenceTheme = staticCompositionLocalOf { PreferenceTheme() }

@Composable
fun ProvidePreferenceTheme(
    theme: PreferenceTheme = PreferenceTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalPreferenceTheme provides theme, content = content)
}
