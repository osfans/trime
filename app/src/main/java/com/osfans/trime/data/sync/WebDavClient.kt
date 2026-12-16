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
 * 只实现云备份需要的四个动作（PROPFIND / MKCOL / PUT / GET），鉴权走 Basic Auth，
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

    /** 探测根目录，null 表示帐号可用。 */
    fun test(): String? = runCatching {
        val conn = open("", "PROPFIND")
        conn.setRequestProperty("Depth", "0")
        val code = conn.responseCode
        conn.disconnect()
        if (code in 200..299) null else describe(code, "PROPFIND")
    }.getOrElse { it.message ?: it.javaClass.simpleName }

    /** 逐级创建目录；已存在（405）视为成功。 */
    fun ensureDirectory(vararg segments: String): String? {
        var path = ""
        for (segment in segments) {
            path = if (path.isEmpty()) segment else "$path/$segment"
            val conn = open(path, "MKCOL")
            val code = runCatching { conn.responseCode }.getOrDefault(-1)
            conn.disconnect()
            if (code !in 200..299 && code != 405) return describe(code, "MKCOL $path")
        }
        return null
    }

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
