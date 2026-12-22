/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.bar.ui

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.osfans.trime.R
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.keyboard.FloatingKeyboardGeometry
import splitties.views.dsl.core.Ui
import kotlin.math.abs

class FloatingBarControls(
    override val ctx: Context,
    private val scope: ThemeScope,
    private val buttonSize: Int,
    private val onDockClick: () -> Unit,
    private val onToggleCollapse: (Boolean) -> Unit,
    private val onResizeStart: (Float) -> Boolean,
    private val onResizeMove: (Float) -> Unit,
    private val onResizeEnd: () -> Unit,
    private val onResizeCancel: () -> Unit,
) : Ui {
    private val scaleButton =
        ScaleToolButton(ctx, scope, onResizeStart, onResizeMove, onResizeEnd, onResizeCancel).apply {
            contentDescription = ctx.getString(R.string.floating_keyboard_resize)
            isVisible = false
        }

    private val collapseExpandButton =
        ToolButton(ctx, R.drawable.ic_sym_expand_less_24, scope).apply {
            contentDescription = ctx.getString(R.string.floating_keyboard_collapse)
            isVisible = false
            setOnClickListener { onToggleCollapse(!collapsed) }
        }

    private val dockButton =
        ToolButton(ctx, R.drawable.ic_sym_picture_in_picture_alt_24, scope).apply {
            contentDescription = ctx.getString(R.string.floating_keyboard_float)
            setOnClickListener { onDockClick() }
        }

    override val root =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            listOf(scaleButton, collapseExpandButton, dockButton).forEach { button ->
                addView(button, LinearLayout.LayoutParams(buttonSize, buttonSize))
            }
        }

    private var currentScale = 100
    private var collapsed = false

    fun setScale(scalePercent: Int) {
        if (scalePercent == currentScale) return
        currentScale = scalePercent
        val size = FloatingKeyboardGeometry.scaledDimension(buttonSize, scalePercent)
        listOf(scaleButton, collapseExpandButton, dockButton).forEach { button ->
            button.updateLayoutParams<LinearLayout.LayoutParams> {
                width = size
                height = size
            }
            button.setIconScale(scalePercent)
        }
    }

    fun setFloatingState(
        floating: Boolean,
        collapsed: Boolean,
    ) {
        this.collapsed = collapsed
        scaleButton.isVisible = floating && !collapsed
        collapseExpandButton.isVisible = floating
        collapseExpandButton.setIcon(
            if (collapsed) R.drawable.ic_sym_expand_more_24 else R.drawable.ic_sym_expand_less_24,
        )
        collapseExpandButton.contentDescription =
            ctx.getString(
                if (collapsed) R.string.floating_keyboard_expand else R.string.floating_keyboard_collapse,
            )
        dockButton.setIcon(
            if (floating) R.drawable.ic_sym_dock_to_bottom_24 else R.drawable.ic_sym_picture_in_picture_alt_24,
        )
        dockButton.contentDescription =
            ctx.getString(
                if (floating) R.string.floating_keyboard_dock else R.string.floating_keyboard_float,
            )
    }

    fun refreshColors() {
        scaleButton.refreshColors()
        collapseExpandButton.refreshColors()
        dockButton.refreshColors()
    }
}

private class ScaleToolButton(
    context: Context,
    scope: ThemeScope,
    private val onResizeStart: (Float) -> Boolean,
    private val onResizeMove: (Float) -> Unit,
    private val onResizeEnd: () -> Unit,
    private val onResizeCancel: () -> Unit,
) : ToolButton(context, R.drawable.ic_sym_open_in_full_24, scope) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var dragging = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                dragging = false
                isPressed = true
                // Keep the floating card's bar drag from taking over this resize gesture.
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    if (abs(event.rawX - downRawX) <= touchSlop) return true
                    dragging = onResizeStart(event.rawX)
                    if (dragging) parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                onResizeMove(event.rawX)
                return true
            }

            MotionEvent.ACTION_UP -> {
                isPressed = false
                if (dragging) {
                    onResizeEnd()
                } else {
                    performClick()
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                dragging = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                if (dragging) {
                    onResizeCancel()
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
