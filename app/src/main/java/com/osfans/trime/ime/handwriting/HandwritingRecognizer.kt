/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.handwriting

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 识别结果：候选字列表，第一个是首选。 */
data class HandwritingResult(
    val candidates: List<String>,
)

/**
 * 手写识别器。目前只有百度手写 OCR 的实现。
 *
 * 之所以走云端而不是塞一个离线模型：Rime 本身没有笔迹识别能力，而能做中文
 * 手写的开源离线模型体积都在几十 MB 且精度参差；先用云端保证「能用」，
 * 需要离线时再替换这个实现即可。
 */
interface HandwritingRecognizer {
    suspend fun recognize(bitmap: Bitmap): HandwritingResult
}

/**
 * 百度手写文字识别。
 *
 * 流程：AK/SK 换 access_token（有效期 30 天，这里每次识别都取一次，量为每月
 * 上千次完全够用）→ 把笔迹位图 base64 后 POST 到 handwriting 接口。
 * 免费额度：每月 1000 次左右，个人用足够。
 */
class BaiduHandwritingRecognizer(
    private val ak: String,
    private val sk: String,
) : HandwritingRecognizer {
    private var cachedToken: String? = null
    private var tokenExpireAt: Long = 0

    override suspend fun recognize(bitmap: Bitmap): HandwritingResult = withContext(Dispatchers.IO) {
        val token = accessToken()
        val jpeg = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            out.toByteArray()
        }
        val form = "image=" + URLEncoder.encode(Base64.encodeToString(jpeg, Base64.NO_WRAP), "UTF-8") +
            "&recognize_granularity=big"
        val response = post(
            "https://aip.baidubce.com/rest/2.0/ocr/v1/handwriting?access_token=$token",
            form,
            "application/x-www-form-urlencoded",
        )
        parse(response)
    }

    private fun accessToken(): String {
        val now = System.currentTimeMillis()
        cachedToken?.let { if (now < tokenExpireAt) return it }
        val body = "grant_type=client_credentials&client_id=$ak&client_secret=$sk"
        val json = post(
            "https://aip.baidubce.com/oauth/2.0/token",
            body,
            "application/x-www-form-urlencoded",
        )
        val obj = JSONObject(json)
        val token = obj.optString("access_token")
        require(token.isNotEmpty()) {
            obj.optString("error_description").ifEmpty { "获取 access_token 失败" }
        }
        cachedToken = token
        tokenExpireAt = now + (obj.optLong("expires_in", 2592000L) - 60L) * 1000L
        return token
    }

    private fun parse(json: String): HandwritingResult {
        val obj = JSONObject(json)
        if (obj.has("error_code")) {
            error("识别失败：${obj.optString("error_msg")}（${obj.optInt("error_code")}）")
        }
        val words = mutableListOf<String>()
        val arr = obj.optJSONArray("words_result")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val w = item.optString("words")
                if (w.isNotEmpty()) words.add(w)
            }
        }
        return HandwritingResult(words)
    }

    private fun post(url: String, body: String, contentType: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", contentType)
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("HTTP $code：$text")
            return text
        } finally {
            conn.disconnect()
        }
    }
}
