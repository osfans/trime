/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.clip

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds fork clipboard metadata without discarding existing clipboard history. */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val columns = mutableSetOf<String>()
        db.query("PRAGMA table_info(clipboard)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) columns += cursor.getString(nameIndex)
        }
        if ("category" !in columns) {
            db.execSQL("ALTER TABLE clipboard ADD COLUMN category TEXT NOT NULL DEFAULT ''")
        }
        if ("note" !in columns) {
            db.execSQL("ALTER TABLE clipboard ADD COLUMN note TEXT NOT NULL DEFAULT ''")
        }
        if ("sort_order" !in columns) {
            db.execSQL("ALTER TABLE clipboard ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL("UPDATE clipboard SET sort_order = timestamp WHERE sort_order = 0")
        val favoriteColumns = mutableSetOf<String>()
        db.query("PRAGMA table_info(favorite)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) favoriteColumns += cursor.getString(nameIndex)
        }
        if ("category" !in favoriteColumns) {
            db.execSQL("ALTER TABLE favorite ADD COLUMN category TEXT NOT NULL DEFAULT ''")
        }
        if ("note" !in favoriteColumns) {
            db.execSQL("ALTER TABLE favorite ADD COLUMN note TEXT NOT NULL DEFAULT ''")
        }
        if ("sort_order" !in favoriteColumns) {
            db.execSQL("ALTER TABLE favorite ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL("UPDATE favorite SET sort_order = timestamp WHERE sort_order = 0")
    }
}
