/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.handwriting

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View

/**
 * 手写画板：只负责采笔迹和把笔迹画成位图。
 *
 * 一笔抬起时回调 [onStrokeFinished]，由上层决定何时去识别。
 */
class HandwritingPad(context: Context) : View(context) {
    private val paths = mutableListOf<Path>()
    private var current: Path? = null

    private val background = Paint().apply { color = Color.WHITE }

    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A1A1A")
        style = Paint.Style.STROKE
        strokeWidth = 9f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** 一笔画完（手指抬起）时触发。 */
    var onStrokeFinished: (() -> Unit)? = null

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), background)
        for (path in paths) {
            canvas.drawPath(path, ink)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val path = Path().apply { moveTo(event.x, event.y) }
                paths.add(path)
                current = path
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                current?.lineTo(event.x, event.y)
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                current = null
                invalidate()
                onStrokeFinished?.invoke()
            }
        }
        return true
    }

    fun clear() {
        paths.clear()
        current = null
        invalidate()
    }

    fun isEmpty(): Boolean = paths.isEmpty()

    /** 把当前笔迹渲染成白底位图，供识别引擎使用。 */
    fun exportBitmap(): Bitmap? {
        if (width <= 0 || height <= 0 || paths.isEmpty()) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        for (path in paths) {
            canvas.drawPath(path, ink)
        }
        return bitmap
    }
}
