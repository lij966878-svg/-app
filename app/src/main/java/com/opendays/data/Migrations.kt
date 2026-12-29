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

    /**
     * v1 → v2：新增「照片」功能的两张表。
     *
     *  - photo_categories：照片分类（自拍 / 散步 …）
     *  - photos：照片元数据（文件本体存在 filesDir/photos/，不进数据库）
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `photo_categories` (" +
                        "`categoryId` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, " +
                        "`createAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`categoryId`))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `photos` (" +
                        "`photoId` TEXT NOT NULL, " +
                        "`categoryId` TEXT NOT NULL, " +
                        "`fileName` TEXT NOT NULL, " +
                        "`mimeType` TEXT NOT NULL, " +
                        "`width` INTEGER NOT NULL, " +
                        "`height` INTEGER NOT NULL, " +
                        "`sizeBytes` INTEGER NOT NULL, " +
                        "`addedAt` INTEGER NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`photoId`))"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_photos_categoryId` ON `photos` (`categoryId`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_photos_addedAt` ON `photos` (`addedAt`)"
            )
            PhotoDefaults.seed(db)
        }
    }

    /**
     * v2 → v3：照片表增加媒体类型与视频时长，支持同一分类里保存照片和视频。
     *
     * 旧记录默认按图片处理（mediaType='image', durationMs=0），文件不需要迁移。
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `photos` ADD COLUMN `mediaType` TEXT NOT NULL DEFAULT 'image'")
            db.execSQL("ALTER TABLE `photos` ADD COLUMN `durationMs` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * v3 → v4：事件表增加「仅在日历显示」标记。
     *
     * 旧事件默认 calendarOnly = 0（倒数日事件，同时显示在日历中），升级后行为不变、数据不丢。
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `events` ADD COLUMN `calendarOnly` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * v4 → v5：照片表增加动态照片（实况图）标记。
     *
     *  - motionKind：none / motion / moving，旧照片默认 none（普通照片）；
     *  - motionVideoLength / motionDurationMs：内嵌实况视频的字节数与时长，旧照片默认 0。
     *
     * 只加列不改旧数据：升级后已有照片/视频照常显示，新导入的实况图才带标记。
     * 之前已导入过的实况图如果还是「半张黑图」，可在照片页删除后重新添加（会重新解析并生成封面与实况视频）。
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `photos` ADD COLUMN `motionKind` TEXT NOT NULL DEFAULT 'none'")
            db.execSQL("ALTER TABLE `photos` ADD COLUMN `motionVideoLength` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `photos` ADD COLUMN `motionDurationMs` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * v5 → v6：新增「笔记」表（底部导航「笔记」页，类似系统备忘录）。
     * 只建新表，不动已有表，旧数据全部保留。
     */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `notes` (" +
                        "`noteId` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`content` TEXT NOT NULL, " +
                        "`createAt` INTEGER NOT NULL, " +
                        "`updateAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`noteId`))"
            )
        }
    }

    /** 全部迁移，按顺序登记 */
    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
    )
}
