/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import com.osfans.trime.data.theme.model.TextKeyboard
import com.osfans.trime.data.theme.model.orAbsent
import kotlin.math.abs

/** Geometry of a single clickable key, relative to the keyboard's top-left corner. */
internal data class KeyGeometry(
    var index: Int = -1,
    var row: Int = 0,
    var column: Int = 0,
    var x: Int = 0,
    var y: Int = 0,
    var width: Int = 0,
    var height: Int = 0,
    var extraWidthLeft: Int = 0,
    var extraWidthRight: Int = 0,
    var edgeFlags: Int = 0,
)

internal data class KeyboardLayoutResult(
    val keys: List<KeyGeometry>,
    val minWidth: Int,
    val height: Int,
)

internal object KeyboardLayout {
    fun compute(
        keyDefs: List<TextKeyboard.TextKey>,
        allowedWidth: Int,
        keyHeight: Int,
        keyboardHeight: Int,
        keyboardKeyWidth: Float,
        maxColumns: Int,
        split: Boolean,
        splitRatio: Float,
        expandKeypressArea: Boolean,
    ): KeyboardLayoutResult {
        val rowWidthTotalWeight = mutableListOf<Float>()
        val rowRawHeight = mutableListOf<Int>()
        var x = 0
        var column = 0
        var rowHeight = keyHeight
        var totalKeyWidth = 0f
        for (key in keyDefs) {
            val weight = if (key.width == 0f && key.click.orAbsent != null) keyboardKeyWidth else key.width
            val widthPx = (weight * allowedWidth / MAX_TOTAL_WEIGHT).toInt()
            if (column >= maxColumns || x + widthPx > allowedWidth) {
                rowWidthTotalWeight.add(totalKeyWidth)
                rowRawHeight.add(rowHeight)
                x = 0
                column = 0
                totalKeyWidth = 0f
            }
            if (column == 0) rowHeight = if (key.height > 0) key.height.toInt() else keyHeight
            totalKeyWidth += weight
            if (key.click.orAbsent != null) column++
            x += widthPx
        }
        rowWidthTotalWeight.add(totalKeyWidth)
        rowRawHeight.add(rowHeight)

        val rows = rowRawHeight.size
        val rowHeightScaled = MutableList(rows) { 0 }
        var remainHeight = keyboardHeight
        val scale = keyboardHeight.toFloat() / rowRawHeight.sum()
        for (i in 0 until rows - 1) {
            val h = (rowRawHeight[i] * scale).toInt()
            rowHeightScaled[i] = h
            remainHeight -= h
        }
        rowHeightScaled[rows - 1] = remainHeight

        val oneWeightWidthPx = allowedWidth.toFloat() / (MAX_TOTAL_WEIGHT * (1 + splitRatio))
        val geometries = mutableListOf<KeyGeometry>()
        val spacers = mutableListOf<Triple<Int, Int, Int>>()
        var xPos = 0
        var yPos = 0
        var row = 0
        column = 0
        var rowWeightAccumulo = 0f
        var currentRowHeight = rowHeightScaled[0]
        var splitInserted = false
        var minWidth = 0

        for (keyDef in keyDefs) {
            val weight = if (keyDef.width == 0f && keyDef.click.orAbsent != null) keyboardKeyWidth else keyDef.width
            var widthPx = (weight * oneWeightWidthPx).toInt()
            if (column >= maxColumns || xPos + widthPx > allowedWidth) {
                xPos = 0
                yPos += currentRowHeight
                row++
                column = 0
                rowWeightAccumulo = 0f
                splitInserted = false
                currentRowHeight = rowHeightScaled[row]
            }
            rowWeightAccumulo += weight
            val totalWeight = rowWidthTotalWeight[row]
            if (split && !splitInserted && rowWeightAccumulo > totalWeight * 0.5f) {
                splitInserted = true
                val gap = (totalWeight * splitRatio * oneWeightWidthPx).toInt()
                if (weight > 20f) {
                    widthPx += gap
                } else {
                    if (expandKeypressArea) spacers.add(Triple(xPos, gap, row))
                    xPos += gap
                }
            }
            if (keyDef.click.orAbsent == null) {
                if (expandKeypressArea) spacers.add(Triple(xPos, widthPx, row))
                xPos += widthPx
                continue
            }
            val rightGap = abs(allowedWidth - xPos - widthPx)
            val keyWidth = if (rightGap <= allowedWidth / 100) allowedWidth - xPos else widthPx
            geometries.add(
                KeyGeometry(
                    row = row,
                    column = column,
                    x = xPos,
                    y = yPos,
                    width = keyWidth,
                    height = currentRowHeight,
                ),
            )
            column++
            xPos += keyWidth
            if (xPos > minWidth) minWidth = xPos
        }

        if (expandKeypressArea && spacers.isNotEmpty()) {
            for ((spacerX, spacerWidth, spacerRow) in spacers) {
                val (leftKeys, rightKeys) = geometries.filter { it.row == spacerRow }.partition { it.x + it.width <= spacerX }
                val leftKey = leftKeys.maxByOrNull { it.x }
                val rightKey = rightKeys.minByOrNull { it.x }
                when {
                    leftKey != null && rightKey != null -> {
                        leftKey.extraWidthRight += spacerWidth / 2
                        rightKey.extraWidthLeft += spacerWidth - spacerWidth / 2
                    }

                    leftKey != null -> leftKey.extraWidthRight += spacerWidth

                    rightKey != null -> rightKey.extraWidthLeft += spacerWidth
                }
            }
        }

        geometries.lastOrNull()?.edgeFlags = geometries.lastOrNull()?.edgeFlags?.or(Keyboard.EDGE_RIGHT) ?: 0
        val height = yPos + currentRowHeight
        geometries.forEachIndexed { index, geometry ->
            geometry.index = index
            if (geometry.column == 0) geometry.edgeFlags = geometry.edgeFlags or Keyboard.EDGE_LEFT
            if (geometry.row == 0) geometry.edgeFlags = geometry.edgeFlags or Keyboard.EDGE_TOP
            if (geometry.row == row) geometry.edgeFlags = geometry.edgeFlags or Keyboard.EDGE_BOTTOM
        }
        return KeyboardLayoutResult(geometries, minWidth, height)
    }

    private const val MAX_TOTAL_WEIGHT = 100
}
