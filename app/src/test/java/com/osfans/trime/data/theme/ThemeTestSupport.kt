/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.theme

import android.util.Log
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.osfans.trime.util.mapping
import timber.log.Timber
import java.io.File

/**
 * Decodes a theme from its source file, expanding the librime DSL subset the same way
 * [ThemeLoader] does but skipping the librime deploy step, which needs rime_jni and is
 * unavailable in JVM unit tests. Cross-file references cannot be resolved here; the
 * built-in themes only use same-file ones. Paths are relative to the app module directory
 * (the unit-test working directory).
 */
object ThemeTestSupport {
    /** The parser themes are read with in production, so fixtures see the same configuration. */
    val yaml = ThemeYaml.parser

    fun decodeThemeFile(relativePath: String): Theme = themeAndNode(relativePath).first

    /** Decodes [relativePath] and also returns the expanded node it came from. */
    fun themeAndNode(relativePath: String): Pair<Theme, YamlMap> {
        val file = File(relativePath)
        check(file.isFile) { "Theme fixture not found: $relativePath (cwd=${File(".").absolutePath})" }
        val node = yaml.parseToYamlNode(file.readText())
        val expanded = ThemeDslExpander.expand(file.nameWithoutExtension, node) { null }
        val mapping = expanded.mapping
            ?: error("$relativePath: YAML root is not a mapping")
        return yaml.decodeFromYamlNode<Theme>(mapping) to mapping
    }

    /** Decodes a built-in theme source file (app/src/main/assets/shared/). */
    fun decodeBuiltinTheme(fileName: String): Theme = decodeThemeFile("src/main/assets/shared/$fileName")

    /**
     * Expands the librime DSL subset in [node] and decodes the result, without
     * touching files: the source-file lookup is replaced by [loadResource].
     */
    fun decodeSource(
        themeId: String,
        node: YamlNode,
        loadResource: (String) -> YamlNode?,
    ): Theme {
        val expanded = ThemeDslExpander.expand(themeId, node, loadResource)
        val mapping = expanded.mapping ?: error("$themeId: YAML root is not a mapping")
        return yaml.decodeFromYamlNode(mapping)
    }

    /**
     * Stand-in for `ColorUtils.parseColor`, which needs `android.graphics` and
     * does not run on the JVM: `#`/`0x` hex, six-digit values opaque and
     * eight-digit values wrapping to the signed Int representation.
     */
    fun parseHexColor(value: String): Int? {
        val digits = when {
            value.startsWith("#") -> value.substring(1)
            value.startsWith("0x", ignoreCase = true) -> value.substring(2)
            else -> return null
        }
        if (digits.length !in 1..8) return null
        val number = digits.toLongOrNull(16) ?: return null
        return when (digits.length) {
            1, 2 -> (number shl 24).toInt()
            in 3..6 -> (0xff000000L or number).toInt()
            else -> number.toInt()
        }
    }
}

/** Collects the lines a [Timber] tree receives, as `"I message"` / `"W message"`. */
class CollectingTree(private val lines: MutableList<String>) : Timber.Tree() {
    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        val level =
            when (priority) {
                Log.INFO -> "I"
                Log.WARN -> "W"
                else -> "?"
            }
        lines += "$level $message"
    }
}

/** Runs [block] and returns what it logged through a [CollectingTree]. */
fun captureLogs(block: () -> Unit): List<String> {
    val lines = mutableListOf<String>()
    val tree = CollectingTree(lines)
    Timber.plant(tree)
    try {
        block()
    } finally {
        Timber.uproot(tree)
    }
    return lines
}
