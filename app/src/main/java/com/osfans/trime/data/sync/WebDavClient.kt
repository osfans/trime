/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.sync

import android.util.Base64
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 极简 WebDAV 客户端。
 *
 * 只用 GET / PUT 两个标准方法（Android 的 HttpURLConnection 不接受 PROPFIND/MKCOL），
 * 正好对得上坚果云的「帐号 + 应用密码」：服务器地址 https://dav.jianguoyun.com/dav/ 。
 * 所有方法返回 null 表示成功，非 null 是给用户看的一行错误。
 */
class WebDavClient(
    baseUrl: String,
    private val username: String,
    private val password: String,
) {
    private val root = baseUrl.trimEnd('/')

    private fun open(path: String, method: String): HttpURLConnection {
        val url = URL(if (path.isEmpty()) "$root/" else "$root/${path.trim('/')}")
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            val token = Base64.encodeToString(
                "$username:$password".toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP,
            )
            setRequestProperty("Authorization", "Basic $token")
            setRequestProperty("User-Agent", "Trime-CloudBackup")
        }
    }

    /**
     * 探测根目录，null 表示帐号可用。
     *
     * 只能用 GET：Android 的 HttpURLConnection 会校验方法名，PROPFIND / MKCOL 这类
     * WebDAV 扩展方法在 setRequestMethod 阶段就抛 ProtocolException，所以这里改用
     * 对根目录发一次 GET —— 401/403 照样能区分是密码错还是没权限。
     */
    fun test(): String? = runCatching {
        val conn = open("", "GET")
        val code = conn.responseCode
        conn.disconnect()
        // 2xx 正常；403/404 表示认证已通过、只是不接受对目录的 GET，
        // 坚果云对目录 GET 一律回 403，这里按「连接成功」处理。
        if (code in 200..299 || code == 207 || code == 403 || code == 404) null else describe(code, "GET")
    }.getOrElse { it.message ?: it.javaClass.simpleName }

    fun put(path: String, stream: InputStream, length: Int): String? = runCatching {
        val conn = open(path, "PUT")
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/zip")
        if (length > 0) conn.setFixedLengthStreamingMode(length)
        conn.outputStream.use { out -> stream.use { it.copyTo(out) } }
        val code = conn.responseCode
        conn.disconnect()
        if (code in 200..299) null else describe(code, "PUT")
    }.getOrElse { it.message ?: it.javaClass.simpleName }

    /** 取文件流；不存在或失败返回 null。 */
    fun get(path: String): InputStream? = runCatching {
        val conn = open(path, "GET")
        if (conn.responseCode in 200..299) {
            conn.inputStream
        } else {
            conn.disconnect()
            null
        }
    }.getOrNull()

    private fun describe(code: Int, action: String): String = when (code) {
        401 -> "$action 401：帐号或应用密码不对"
        403 -> "$action 403：没有权限"
        404 -> "$action 404：路径不存在"
        507 -> "$action 507：网盘空间不足"
        else -> "$action HTTP $code"
    }
}
