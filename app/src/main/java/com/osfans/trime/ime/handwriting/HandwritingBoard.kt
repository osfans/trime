/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.handwriting

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.page.InputNavigator
import com.osfans.trime.ime.page.InputRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance

/**
 * 手写键盘面板：上面一行识别候选，中间写字，下面是清除/空格/退格/返回键盘。
 *
 * 抬手后等 [HandwritingPrefs.recognizeDelay] 毫秒（留出连笔的间隔），再把笔迹
 * 交给识别器；识别出来的候选点一下就上屏，开了自动上屏则首选直接进输入框。
 */
class HandwritingBoard(
    context: Context,
    override val di: DI,
) : LinearLayout(context),
    DIAware {
    private val service: TrimeInputMethodService by instance()
    private val navigator: InputNavigator by instance()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pad = HandwritingPad(context)
    private val candidateRow = LinearLayout(context)
    private var pending: Job? = null

    private val density = resources.displayMetrics.density

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#EFF1F4"))

        candidateRow.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            minimumHeight = dp(46)
        }
        addView(candidateRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        pad.onStrokeFinished = { scheduleRecognize() }
        addView(pad, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        addView(buildBottomBar(), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        showHint("在这里写字")
    }

    private fun buildBottomBar(): View {
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        bar.addView(makeButton("清除") { pad.clear(); showHint("在这里写字") }, weight())
        bar.addView(makeButton("空格") { service.commitText(" ") }, weight())
        bar.addView(makeButton("退格") { service.currentInputConnection?.deleteSurroundingText(1, 0) }, weight())
        bar.addView(
            makeButton("键盘") {
                navigator.replace(InputRoute.Keyboard)
            },
            weight(),
        )
        bar.addView(makeButton("设置") { showConfigDialog() }, weight())
        return bar
    }

    private fun weight() = LayoutParams(0, dp(46), 1f).apply {
        marginStart = dp(4)
        marginEnd = dp(4)
    }

    private fun makeButton(label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(Color.parseColor("#1A1A1A"))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.WHITE)
            }
            setOnClickListener { onClick() }
        }

    private fun showHint(text: String) {
        candidateRow.removeAllViews()
        candidateRow.addView(
            TextView(context).apply {
                this.text = text
                textSize = 15f
                setTextColor(Color.parseColor("#8A9099"))
            },
        )
    }

    private fun showCandidates(words: List<String>) {
        candidateRow.removeAllViews()
        if (words.isEmpty()) {
            showHint("没认出来，再写一遍")
            return
        }
        for ((index, word) in words.take(8).withIndex()) {
            candidateRow.addView(
                TextView(context).apply {
                    text = word
                    textSize = 20f
                    gravity = Gravity.CENTER
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                    setTextColor(if (index == 0) Color.parseColor("#1A5CE5") else Color.parseColor("#333333"))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(if (index == 0) Color.parseColor("#E8EEFA") else Color.TRANSPARENT)
                    }
                    setOnClickListener { commit(word) }
                },
            )
        }
    }

    private fun commit(word: String) {
        service.commitText(word)
        pad.clear()
        showHint("在这里写字")
    }

    private fun scheduleRecognize() {
        pending?.cancel()
        pending = scope.launch {
            delay(HandwritingPrefs.recognizeDelay(context))
            if (pad.isEmpty()) return@launch
            val bitmap = pad.exportBitmap() ?: return@launch
            if (!HandwritingPrefs.isConfigured(context)) {
                showHint("未配置识别引擎：设置 → 高级 → 手写 AK/SK")
                return@launch
            }
            showHint("识别中…")
            val recognizer = BaiduHandwritingRecognizer(
                HandwritingPrefs.ak(context),
                HandwritingPrefs.sk(context),
            )
            runCatching { recognizer.recognize(bitmap) }
                .onSuccess { result ->
                    showCandidates(result.candidates)
                    if (HandwritingPrefs.autoCommit(context)) {
                        result.candidates.firstOrNull()?.let {
                            service.commitText(it)
                            pad.clear()
                            showHint("在这里写字")
                        }
                    }
                }
                .onFailure { error ->
                    showHint(error.message ?: "识别失败")
                }
        }
    }

    /** 手写识别引擎的配置：百度 AK/SK 与是否自动上屏。 */
    private fun showConfigDialog() {
        val ctx = context
        val container = LinearLayout(ctx).apply {
            orientation = VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val akInput = EditText(ctx).apply {
            hint = "百度智能云 AK"
            setText(HandwritingPrefs.ak(ctx))
            setSingleLine()
        }
        val skInput = EditText(ctx).apply {
            hint = "百度智能云 SK"
            setText(HandwritingPrefs.sk(ctx))
            setSingleLine()
        }
        val autoCommit = CheckBox(ctx).apply {
            text = "识别后自动上屏第一候选"
            isChecked = HandwritingPrefs.autoCommit(ctx)
        }
        val tip = TextView(ctx).apply {
            text = "在百度智能云 → 文字识别 → 应用列表 创建应用后可得 AK/SK"
            textSize = 12f
            setTextColor(Color.parseColor("#8A9099"))
            setPadding(0, dp(8), 0, 0)
        }
        container.addView(akInput)
        container.addView(skInput)
        container.addView(autoCommit)
        container.addView(tip)
        AlertDialog.Builder(ctx)
            .setTitle("手写识别设置")
            .setView(container)
            .setPositiveButton("保存") { _, _ ->
                HandwritingPrefs.save(ctx, akInput.text.toString(), skInput.text.toString(), autoCommit.isChecked)
                showHint("已保存，写个字试试")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onDetachedFromWindow() {
        pending?.cancel()
        scope.cancel()
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
