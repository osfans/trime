// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.util

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.NinePatchDrawable
import timber.log.Timber
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Read non-compiled Nine Patch image from file system.
 * https://stackoverflow.com/a/29824210
 */
object NinePatchBitmapFactory {
    private const val NO_COLOR = 0x00000001

    /** Trimmed pixels and slice geometry shared by every drawable for one source image. */
    class PreparedNinePatch internal constructor(
        val bitmap: Bitmap,
        val rangeListX: List<Range>,
        val rangeListY: List<Range>,
    )

    fun prepare(bitmap: Bitmap): PreparedNinePatch {
        val rangeLists = checkBitmap(bitmap)
        return PreparedNinePatch(
            bitmap = trimBitmap(bitmap),
            rangeListX = rangeLists.rangeListX,
            rangeListY = rangeLists.rangeListY,
        )
    }

    fun createNinePatchDrawable(
        res: Resources?,
        bitmap: Bitmap,
    ): NinePatchDrawable = createNinePatchDrawable(res, prepare(bitmap))

    fun createNinePatchDrawable(
        res: Resources?,
        prepared: PreparedNinePatch,
    ): NinePatchDrawable = createNinePatchWithCapInsets(
        res,
        prepared.bitmap,
        prepared.rangeListX,
        prepared.rangeListY,
        null,
    )

    private fun createNinePatchWithCapInsets(
        res: Resources?,
        bitmap: Bitmap,
        rangeListX: List<Range>,
        rangeListY: List<Range>,
        srcName: String?,
    ): NinePatchDrawable {
        val buffer =
            getByteBuffer(rangeListX, rangeListY)
        return NinePatchDrawable(res, bitmap, buffer.array(), Rect(), srcName)
    }

    private fun getByteBuffer(
        rangeListX: List<Range>,
        rangeListY: List<Range>,
    ): ByteBuffer {
        val buffer =
            ByteBuffer
                .allocate(4 + 4 * 7 + 4 * 2 * rangeListX.size + 4 * 2 * rangeListY.size + 4 * 9)
                .order(
                    ByteOrder.nativeOrder(),
                )
        buffer.put(0x01.toByte()) // was serialised
        buffer.put((rangeListX.size * 2).toByte()) // x div
        buffer.put((rangeListY.size * 2).toByte()) // y div
        buffer.put(0x09.toByte()) // color

        // skip
        buffer.putInt(0)
        buffer.putInt(0)

        // padding
        buffer.putInt(0)
        buffer.putInt(0)
        buffer.putInt(0)
        buffer.putInt(0)

        // skip 4 bytes
        buffer.putInt(0)
        for (range in rangeListX) {
            buffer.putInt(range.start)
            buffer.putInt(range.end)
        }
        for (range in rangeListY) {
            buffer.putInt(range.start)
            buffer.putInt(range.end)
        }
        buffer.putInt(NO_COLOR)
        buffer.putInt(NO_COLOR)
        buffer.putInt(NO_COLOR)
        buffer.putInt(NO_COLOR)
        buffer.putInt(NO_COLOR)
        buffer.putInt(NO_COLOR)
        buffer.putInt(NO_COLOR)
        buffer.putInt(NO_COLOR)
        buffer.putInt(NO_COLOR)
        return buffer
    }

    private fun checkBitmap(bitmap: Bitmap): RangeLists {
        val width = bitmap.width
        val height = bitmap.height
        val rangeListX = arrayListOf<Range>()
        var pos = -1
        for (i in 1 until width - 1) {
            val color = bitmap.getPixel(i, 0)
            val alpha = Color.alpha(color)
            val red = Color.red(color)
            val green = Color.green(color)
            val blue = Color.blue(color)
            // 			System.out.println( String.valueOf(alpha) + "," + String.valueOf(red) + "," + String.valueOf(green) + "," + String.valueOf(blue) );
            if (alpha == 255 && red == 0 && green == 0 && blue == 0) {
                if (pos == -1) {
                    pos = i - 1
                }
            } else {
                if (pos != -1) {
                    rangeListX.add(Range(pos, i - 1))
                    pos = -1
                }
            }
        }
        if (pos != -1) {
            rangeListX.add(Range(pos, width - 2))
        }
        for (range in rangeListX) {
            Timber.v("(" + range.start + "," + range.end + ")")
        }
        val rangeListY: MutableList<Range> = ArrayList()
        pos = -1
        for (i in 1 until height - 1) {
            val color = bitmap.getPixel(0, i)
            val alpha = Color.alpha(color)
            val red = Color.red(color)
            val green = Color.green(color)
            val blue = Color.blue(color)
            if (alpha == 255 && red == 0 && green == 0 && blue == 0) {
                if (pos == -1) {
                    pos = i - 1
                }
            } else {
                if (pos != -1) {
                    rangeListY.add(Range(pos, i - 1))
                    pos = -1
                }
            }
        }
        if (pos != -1) {
            rangeListY.add(Range(pos, height - 2))
        }
        for (range in rangeListY) {
            Timber.v("(" + range.start + "," + range.end + ")")
        }
        return RangeLists(rangeListX, rangeListY)
    }

    private fun trimBitmap(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        return Bitmap.createBitmap(bitmap, 1, 1, width - 2, height - 2)
    }

    fun loadBitmap(file: File): Bitmap? = runCatching {
        file.inputStream().buffered().use {
            BitmapFactory.decodeStream(it)
        }
    }.getOrNull()

    class RangeLists(
        val rangeListX: List<Range>,
        val rangeListY: List<Range>,
    )

    data class Range(
        val start: Int,
        val end: Int,
    )
}
