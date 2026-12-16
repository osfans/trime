/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.handwriting

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View

/**
 * 手写画板：一边把笔迹画出来，一边把点序列（含时间戳）记下来交给识别器。
 *
 * 只存位图会丢掉笔顺和速度信息，ML Kit 这类时序模型正是靠这些数据认字的。
 */
class HandwritingPad(context: Context) : View(context) {
    private val strokes = mutableListOf<MutableList<InkPoint>>()
    private val paths = mutableListOf<Path>()

    private var currentStroke: MutableList<InkPoint>? = null
    private var currentPath: Path? = null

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
        val now = System.currentTimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val stroke = mutableListOf(InkPoint(event.x, event.y, now))
                strokes.add(stroke)
                currentStroke = stroke
                val path = Path().apply { moveTo(event.x, event.y) }
                paths.add(path)
                currentPath = path
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                currentStroke?.add(InkPoint(event.x, event.y, now))
                currentPath?.lineTo(event.x, event.y)
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                currentStroke = null
                currentPath = null
                invalidate()
                onStrokeFinished?.invoke()
            }
        }
        return true
    }

    fun clear() {
        strokes.clear()
        paths.clear()
        currentStroke = null
        currentPath = null
        invalidate()
    }

    fun isEmpty(): Boolean = strokes.isEmpty()

    /** 导出笔迹点序列，供识别引擎使用。 */
    fun exportStrokes(): List<List<InkPoint>> = strokes.map { it.toList() }
}
