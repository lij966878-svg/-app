package com.opendays.data

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 首次建库/从旧版本升级时预置的照片分类。
 *
 * 这些分类和普通分类完全一样：可以重命名、删除，也可以继续新建更多分类。
 * 预置「自拍」「散步」是为了让用户进入照片页时立刻看到「按分类整理」的结构，
 * 而不是把所有照片无分类地堆在一个列表里。
 */
object PhotoDefaults {

    private val DEFAULTS = listOf(
        "photo_default_selfie" to "自拍",
        "photo_default_walk" to "散步"
    )

    fun seed(db: SupportSQLiteDatabase, now: Long = System.currentTimeMillis()) {
        DEFAULTS.forEachIndexed { index, (id, name) ->
            db.execSQL(
                "INSERT OR IGNORE INTO photo_categories (categoryId, name, sortOrder, createAt) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(id, name, index, now + index)
            )
        }
    }
}
