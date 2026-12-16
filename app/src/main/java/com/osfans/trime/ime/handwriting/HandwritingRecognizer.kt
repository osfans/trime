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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 一个笔迹点：坐标 + 时间（毫秒）。 */
data class InkPoint(val x: Float, val y: Float, val time: Long)

/**
 * 手写识别器接口。输入是一笔一笔的点序列（不是位图），
 * 这样时序信息能保留下来，ML Kit 的模型正是按这个思路训练的。
 */
interface HandwritingRecognizer {
    /** 确认模型就绪；返回 null 表示可以识别，否则是给用户看的错误。 */
    suspend fun prepare(): String?

    /** 返回候选字列表，第一个是首选。 */
    suspend fun recognize(strokes: List<List<InkPoint>>): List<String>
}

/**
 * Google ML Kit Digital Ink 实现。
 *
 * 免费且模型可离线跑；模型本身由 Play 服务下载（中文约 20 MB），
 * 所以首次使用需要联网一次，之后断网也能识别。
 */
class MlKitHandwritingRecognizer(
    private val languageTag: String,
) : HandwritingRecognizer {
    private val model: DigitalInkRecognitionModel? by lazy {
        val identifier = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag)
        identifier?.let { DigitalInkRecognitionModel.builder(it).build() }
    }

    private val recognizer: DigitalInkRecognizer? by lazy {
        model?.let { DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(it).build()) }
    }

    override suspend fun prepare(): String? {
        val model = model ?: return "ML Kit 不支持的语言：$languageTag"
        // 先快速查本地：查得到就直接用，查不到也不再死等网络。
        // 模型文件一般在 files/mlkit_digital_ink_recognition 下，离线可用。
        val ready = withTimeoutOrNull(6_000) {
            suspendCancellableCoroutine { cont ->
                RemoteModelManager.getInstance().isModelDownloaded(model)
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resume(false) }
            }
        } ?: false
        if (ready) return null
        // 本地没有：给一次下载机会，但失败不阻塞后续识别
        return withTimeoutOrNull(15_000) { doPrepare(model) } ?: null
    }

    private suspend fun doPrepare(model: DigitalInkRecognitionModel): String? {
        val manager = RemoteModelManager.getInstance()
        val downloaded = suspendCancellableCoroutine { cont ->
            manager.isModelDownloaded(model)
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }
        if (downloaded) return null
        return runCatching {
            suspendCancellableCoroutine { cont ->
                manager.download(model, DownloadConditions.Builder().build())
                    .addOnSuccessListener { cont.resume(Unit) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        }.fold(
            onSuccess = { null },
            onFailure = { error ->
                "模型下载失败（需要能访问 Google 服务）：${error.message ?: error.javaClass.simpleName}"
            },
        )
    }

    override suspend fun recognize(strokes: List<List<InkPoint>>): List<String> {
        val client = recognizer ?: return emptyList()
        val inkBuilder = Ink.builder()
        for (stroke in strokes) {
            if (stroke.isEmpty()) continue
            val strokeBuilder = Ink.Stroke.builder()
            for (point in stroke) {
                strokeBuilder.addPoint(Ink.Point.create(point.x, point.y, point.time))
            }
            inkBuilder.addStroke(strokeBuilder.build())
        }
        val ink = inkBuilder.build()
        return withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { cont ->
                client.recognize(ink)
                    .addOnSuccessListener { result -> cont.resume(result.candidates.map { it.text }) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        } ?: emptyList()
    }
}
