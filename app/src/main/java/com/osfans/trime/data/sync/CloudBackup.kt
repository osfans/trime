/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.sync

import android.content.Context
import com.osfans.trime.TrimeApplication
import com.osfans.trime.data.prefs.AppPrefs
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 把 Rime 用户目录（词库、方案配置、sync 快照）打包上传到 WebDAV，或从云端拉回来覆盖。
 *
 * 远端布局：<服务器地址>/trime/trime-userdata.zip
 * 坚果云默认地址 https://dav.jianguoyun.com/dav/ 会落到 /dav/trime/ 下。
 * 账号用坚果云登录邮箱，密码用「安全选项 → 添加应用」生成的应用密码。
 *
 * 所有方法返回 null 表示成功，非 null 是给用户看的一行错误。
 */
object CloudBackup {
    private const val REMOTE_DIR = "trime"
    private const val REMOTE_FILE = "trime-userdata.zip"
    private const val MAX_ENTRY_BYTES = 32L * 1024 * 1024
    private const val SKIP_DIRS = arrayOf("build", ".git")

    private val cloud get() = AppPrefs.defaultInstance().cloud

    fun isConfigured(): Boolean = with(cloud) {
        serverUrl.getValue().isNotBlank() &&
            username.getValue().isNotBlank() &&
            appPassword.getValue().isNotBlank()
    }

    private fun client(): WebDavClient = WebDavClient(
        baseUrl = cloud.serverUrl.getValue(),
        username = cloud.username.getValue(),
        password = cloud.appPassword.getValue(),
    )

    private fun localDir(): File =
        File(TrimeApplication.getInstance().getExternalFilesDir(null), "rime")

    fun testConnection(): String? {
        if (!isConfigured()) return "请先填写服务器地址、帐号与应用密码"
        return client().test()
    }

    fun backup(): String? {
        if (!isConfigured()) return "请先填写服务器地址、帐号与应用密码"
        val dir = localDir()
        if (!dir.isDirectory) return "找不到用户目录：${dir.absolutePath}"

        val context = TrimeApplication.getInstance()
        val zip = File(context.cacheDir, REMOTE_FILE)
        zip.delete()
        runCatching { pack(dir, zip) }.getOrElse {
            zip.delete()
            return "打包失败：${it.message ?: it.javaClass.simpleName}"
        }

        val client = client()
        client.ensureDirectory(REMOTE_DIR)?.let {
            zip.delete()
            return it
        }
        val error = client.put(
            "$REMOTE_DIR/$REMOTE_FILE",
            FileInputStream(zip),
            zip.length().toInt(),
        )
        zip.delete()
        return error
    }

    fun restore(): String? {
        if (!isConfigured()) return "请先填写服务器地址、帐号与应用密码"
        val stream = client().get("$REMOTE_DIR/$REMOTE_FILE")
            ?: return "云端还没有备份文件，先做一次备份"
        val dir = localDir()
        if (!dir.exists() && !dir.mkdirs()) return "无法创建用户目录：${dir.absolutePath}"
        return runCatching {
            unpack(stream, dir)
            null
        }.getOrElse {
            "解压失败：${it.message ?: it.javaClass.simpleName}"
        }
    }

    private fun pack(source: File, target: File) {
        ZipOutputStream(FileOutputStream(target).buffered()).use { out ->
            source.walkTopDown()
                .filter { it.isFile }
                .filter { file -> SKIP_DIRS.none { file.relativeTo(source).path.startsWith(it) } }
                .filter { it.length() in 1..MAX_ENTRY_BYTES }
                .forEach { file ->
                    val entry = ZipEntry(file.relativeTo(source).invariantSeparatorsPath)
                    entry.time = file.lastModified()
                    out.putNextEntry(entry)
                    file.inputStream().use { it.copyTo(out) }
                    out.closeEntry()
                }
        }
    }

    private fun unpack(stream: java.io.InputStream, target: File) {
        ZipInputStream(stream.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val out = File(target, entry.name)
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { fileOut -> zip.copyTo(fileOut) }
                }
                zip.closeEntry()
            }
        }
    }
}
