/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.theme

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.util.defaultSharedPreferences

fun isDynamicColorEnabled(context: Context): Boolean = context.defaultSharedPreferences().getBoolean(AppPrefs.Advanced.DYNAMIC_COLOR, true)

/**
 * Keeps the platform (XML) theme in sync with the active Compose ColorScheme,
 * so dialogs, platform widgets and themed icons use the same palette.
 * Call before `super.onCreate()` so the window is inflated with the right theme.
 */
fun Activity.applyPlatformTheme(
    dynamicColor: Boolean = isDynamicColorEnabled(this),
    isDialog: Boolean = false,
) {
    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    setTheme(
        when {
            isDialog && useDynamic -> R.style.Theme_DialogTheme_Dynamic
            isDialog -> R.style.Theme_DialogTheme
            useDynamic -> R.style.Theme_TrimeAppTheme_Dynamic
            else -> R.style.Theme_TrimeAppTheme
        },
    )
}

@Composable
fun TrimeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = rememberDynamicColorEnabled(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> TrimeDarkColorScheme

        else -> TrimeLightColorScheme
    }

    val view = LocalView.current
    val activity = view.context as? Activity
    var appliedDynamicColor by remember { mutableStateOf(dynamicColor) }
    if (!view.isInEditMode) {
        SideEffect {
            if (activity == null) return@SideEffect
            if (appliedDynamicColor != dynamicColor) {
                appliedDynamicColor = dynamicColor
                activity.recreate()
            }
            WindowCompat.getInsetsController(activity.window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = TrimeTypography,
        shapes = TrimeShapes,
        content = content,
    )
}

@Composable
private fun rememberDynamicColorEnabled(): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) { context.defaultSharedPreferences() }
    var enabled by remember(prefs) { mutableStateOf(isDynamicColorEnabled(context)) }
    DisposableEffect(prefs) {
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == AppPrefs.Advanced.DYNAMIC_COLOR) {
                    enabled = isDynamicColorEnabled(context)
                }
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return enabled
}
