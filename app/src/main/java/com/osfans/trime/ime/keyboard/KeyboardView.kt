/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.children
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.ime.broadcast.EnterKeyDisplayDelegate
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.popup.PopupDelegate
import kotlin.math.pow

@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    private val theme: Theme,
    private val keyboard: Keyboard,
    override val popup: PopupDelegate,
    override val service: TrimeInputMethodService,
    private val keyboardActionListener: KeyboardActionListener,
    private val enterKeyDisplay: EnterKeyDisplayDelegate,
) : FrameLayout(context),
    KeyViewHost {
    private val layoutResult = keyboard.computeLayout()

    private val keyContainer =
        ConstraintLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

    private val keys get() = keyboard.keys

    override val labelEnter: String
        get() = enterKeyDisplay.keyLabel
    override val keyTextSize = theme.style.keyTextSize
    override val keyLongTextSize = theme.style.keyLongTextSize.takeIf { it > 0 } ?: keyTextSize
    override val symbolTextSize = theme.style.symbolTextSize.takeIf { it > 0 } ?: keyTextSize
    override val popupOnKeyPress by AppPrefs.defaultInstance().keyboard.popupOnKeyPress
    override val hookShiftArrow: Boolean by AppPrefs.defaultInstance().keyboard.hookShiftArrow
    override val hideKeySymbol: Boolean by AppPrefs.defaultInstance().keyboard.hideKeySymbol
    override val hideKeyHint: Boolean by AppPrefs.defaultInstance().keyboard.hideKeyHint

    private var mCellWidth = 0
    private var mCellHeight = 0
    private var gridNeighbors: Array<IntArray?>? = null

    init {
        setWillNotDraw(false)
        addView(keyContainer)
        buildKeyViews()
    }

    private fun buildKeyViews() {
        keyContainer.removeAllViews()
        layoutResult.keys.forEach { geometry ->
            val key = keys[geometry.index]
            key.index = geometry.index
            key.row = geometry.row
            key.column = geometry.column
            key.x = geometry.x
            key.y = geometry.y
            key.width = geometry.width
            key.height = geometry.height
            key.extraWidthLeft = geometry.extraWidthLeft
            key.extraWidthRight = geometry.extraWidthRight
            key.edgeFlags = geometry.edgeFlags
            keyContainer.addView(createKeyView(key))
        }
    }

    private fun createKeyView(key: Key): KeyView = KeyView(context, theme, key, keyboard, this, keyboardActionListener).apply {
        // Never use the key index as a view id: index 0 aliases
        // ConstraintLayout.LayoutParams.PARENT_ID. The index is carried by
        // Key.index instead (set in buildKeyViews).
        id = View.generateViewId()

        val totalWidth = key.width + key.extraWidthLeft + key.extraWidthRight
        layoutParams =
            ConstraintLayout.LayoutParams(totalWidth, key.height).apply {
                startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                leftMargin = key.x - key.extraWidthLeft
                topMargin = key.y
            }

        setPadding(
            keyboard.horizontalGap / 2 + key.extraWidthLeft,
            keyboard.verticalGap / 2,
            keyboard.horizontalGap / 2 + key.extraWidthRight,
            keyboard.verticalGap / 2,
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fullWidth = layoutResult.minWidth + paddingLeft + paddingRight
        val fullHeight = layoutResult.height + paddingTop + paddingBottom

        val measuredWidth = minOf(MeasureSpec.getSize(widthMeasureSpec), fullWidth)
        val childWidthSpec = MeasureSpec.makeMeasureSpec(measuredWidth - paddingLeft - paddingRight, MeasureSpec.EXACTLY)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(fullHeight - paddingTop - paddingBottom, MeasureSpec.EXACTLY)
        measureChildren(childWidthSpec, childHeightSpec)
        setMeasuredDimension(measuredWidth, fullHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
    }

    override fun invalidateAllKeys() {
        keyContainer.children.forEach { it.invalidate() }
    }

    fun invalidateKeyByIndex(index: Int) {
        keyContainer.getChildAt(index)?.invalidate()
    }

    val isCapsOn: Boolean
        get() = keyboard.mShiftKey?.isOn == true

    /** Returns key indices close enough to the touch point for correction. */
    fun getNearestKeys(
        x: Int,
        y: Int,
    ): IntArray? {
        ensureNeighborGrid()
        if (x in 0 until layoutResult.minWidth && y in 0 until layoutResult.height) {
            val index = y / mCellHeight * GRID_WIDTH + x / mCellWidth
            if (index < GRID_SIZE) {
                return gridNeighbors!![index]
            }
        }
        return IntArray(0)
    }

    private fun ensureNeighborGrid() {
        if (gridNeighbors != null) return
        // Round up so no pixels fall outside the grid.
        mCellWidth = (layoutResult.minWidth + GRID_WIDTH - 1) / GRID_WIDTH
        mCellHeight = (layoutResult.height + GRID_HEIGHT - 1) / GRID_HEIGHT
        gridNeighbors = arrayOfNulls(GRID_SIZE)
        val baseKeyWidth = (keyboard.allowedWidth * theme.style.keyWidth / 100).toInt()
        val proximityThreshold = (baseKeyWidth * Keyboard.SEARCH_DISTANCE).pow(2).toInt()
        val indices = IntArray(keys.size)
        var x = 0
        while (x < GRID_WIDTH * mCellWidth) {
            var y = 0
            while (y < GRID_HEIGHT * mCellHeight) {
                var count = 0
                for (i in keys.indices) {
                    val key = keys[i]
                    if (key.squaredDistanceFrom(x, y) < proximityThreshold ||
                        key.squaredDistanceFrom(x + mCellWidth - 1, y) < proximityThreshold ||
                        key.squaredDistanceFrom(x + mCellWidth - 1, y + mCellHeight - 1) < proximityThreshold ||
                        key.squaredDistanceFrom(x, y + mCellHeight - 1) < proximityThreshold ||
                        key.isInside(x, y) ||
                        key.isInside(x + mCellWidth - 1, y) ||
                        key.isInside(x + mCellWidth - 1, y + mCellHeight - 1) ||
                        key.isInside(x, y + mCellHeight - 1)
                    ) {
                        indices[count++] = i
                    }
                }
                val cell = IntArray(count)
                System.arraycopy(indices, 0, cell, 0, count)
                gridNeighbors!![y / mCellHeight * GRID_WIDTH + x / mCellWidth] = cell
                y += mCellHeight
            }
            x += mCellWidth
        }
    }

    fun onDetach() {
        popup.dismissAll()
    }

    private companion object {
        const val GRID_WIDTH = 10
        const val GRID_HEIGHT = 5
        const val GRID_SIZE = GRID_WIDTH * GRID_HEIGHT
    }
}
