/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.userdict

import androidx.annotation.Keep
import com.osfans.trime.util.appContext
import com.osfans.trime.util.safeChildFile
import java.io.File
import java.io.InputStream
import java.io.OutputStream

object UserDictManager {
    fun restoreUserDict(stream: InputStream, snapshotFile: String): Result<Unit> {
        val tempFile =
            try {
                cacheFile(snapshotFile, "snapshot file name")
            } catch (e: Exception) {
                return Result.failure(e)
            }
        try {
            tempFile.outputStream().use {
                stream.copyTo(it)
            }
            val success = restoreUserDictNative(tempFile.absolutePath)
            return if (success) {
                Result.success(Unit)
            } else {
                Result.failure(Exception("Failed to restore"))
            }
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    fun importUserDict(stream: InputStream, dictName: String, textFile: String): Result<Int> {
        val tempFile =
            try {
                cacheFile(textFile, "import file name")
            } catch (e: Exception) {
                return Result.failure(e)
            }
        try {
            tempFile.outputStream().use {
                stream.copyTo(it)
            }
            val count = importUserDictNative(dictName, tempFile.absolutePath)
            return if (count >= 0) {
                Result.success(count)
            } else {
                Result.failure(
                    Exception("Failed to import from '$textFile' to '$dictName'"),
                )
            }
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    fun exportUserDict(dest: OutputStream, dictName: String, textFile: String): Result<Int> {
        val tempFile =
            try {
                cacheFile(textFile, "export file name")
            } catch (e: Exception) {
                return Result.failure(e)
            }
        try {
            val count = exportUserDictNative(dictName, tempFile.absolutePath)
            if (count >= 0 && tempFile.exists()) {
                tempFile.inputStream().use {
                    it.copyTo(dest)
                }
                return Result.success(count)
            } else {
                return Result.failure(
                    Exception("Failed to export '$dictName' to '$textFile'"),
                )
            }
        } catch (e: Exception) {
            return Result.failure(e)
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    private fun cacheFile(fileName: String, what: String): File = safeChildFile(appContext.cacheDir, fileName, what)

    @JvmStatic
    fun getUserDictList(): Array<String> = getUserDictListNative()

    @JvmStatic
    fun backupUserDict(dictName: String): Boolean = backupUserDictNative(dictName)

    @Keep
    @JvmStatic
    private external fun getUserDictListNative(): Array<String>

    @Keep
    @JvmStatic
    private external fun backupUserDictNative(dictName: String): Boolean

    @Keep
    @JvmStatic
    private external fun restoreUserDictNative(snapshotFile: String): Boolean

    @Keep
    @JvmStatic
    private external fun exportUserDictNative(dictName: String, textFile: String): Int

    @Keep
    @JvmStatic
    private external fun importUserDictNative(dictName: String, textFile: String): Int
}
