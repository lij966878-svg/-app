package com.opendays.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 数据库迁移。
 *
 * ============================================================
 *  数据安全的第一原则：**永远不要用 fallbackToDestructiveMigration**
 * ============================================================
 *
 * 那个方法在 schema 变化时会直接删库重建 —— 用户的数据就没了。
 * 正确做法是每加字段/改表就写一个 Migration，并在这里登记。
 *
 * 每次升级 [AppDatabase.version] 时，必须：
 *   1. 在这里新增一个 `MIGRATION_N_TO_N+1`
 *   2. 加进 [ALL] 数组
 *   3. 在 `androidTest` 里写迁移测试（见 AppDatabaseMigrationTest）
 *
 * 当前版本 = 1，还没有迁移。下面是模板，照着改即可。
 */
object Migrations {

    /**
     * 示例：v1 → v2 增加「备注」字段
     *
     * ```kotlin
     * val MIGRATION_1_2 = object : Migration(1, 2) {
     *     override fun migrate(db: SupportSQLiteDatabase) {
     *         db.execSQL("ALTER TABLE events ADD COLUMN note TEXT")
     *     }
     * }
     * ```
     *
     * 注意：ALTER TABLE 加列时，新列要么允许 NULL，要么带 DEFAULT 值，
     * 否则已有行会插入失败。
     */

    /** 全部迁移，按顺序登记 */
    val ALL: Array<Migration> = arrayOf(
        // MIGRATION_1_2,
    )
}
