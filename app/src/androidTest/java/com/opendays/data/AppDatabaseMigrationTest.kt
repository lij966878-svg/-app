package com.opendays.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 数据库迁移测试 —— 保证「升级不丢数据」。
 *
 * 当前只有 version 1，没有迁移。这里是模板：
 * 每次新增 Migration 后，照着下面被注释的结构补一个 @Test。
 *
 * 运行方式（需要真机或模拟器）：
 *   .\gradlew.bat :app:connectedDebugAndroidTest
 *
 * 为什么必须写这个：
 *   Room 的 schema 变更如果迁移写错，用户升级后轻则字段全空、重则直接崩。
 *   在本地跑一遍迁移测试，比发版后从用户那里发现要便宜得多。
 */
@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationTest {

    private val DB_NAME = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    /**
     * 冒烟：v1 建库能成功，说明 schema 快照存在且导出正常。
     * 这个用例在没有任何迁移时也应该通过。
     */
    @Test
    fun createVersion1_succeeds() {
        helper.createDatabase(DB_NAME, 1).use { db ->
            // 表应该存在
            db.execSQL("SELECT COUNT(*) FROM events")
            db.execSQL("SELECT COUNT(*) FROM categories")
        }
    }

    /** v1 → v2：新增照片相关两张表，且原有事件数据不丢 */
    @Test
    fun migrate1To2_keepsEventsAndSeedsPhotoCategories() {
        helper.createDatabase(DB_NAME, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO events
                    (eventId, name, dueDate, createAt, lastModified,
                     hasEndDate, inTrash, lunarCalendar, alwaysOnTop, unStar,
                     repeatType, interval, isPrecise, preciseTimeOffset,
                     includeDueDate, isAccurateDate, timezoneOffset, sortOrder)
                VALUES
                    ('test-1', '测试事件', 1790000000000, 1790000000000, 1790000000000,
                     0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0)
                """.trimIndent()
            )
        }

        helper.runMigrationsAndValidate(
            DB_NAME, 2, true, Migrations.MIGRATION_1_2
        ).use { db ->
            db.query("SELECT name FROM events WHERE eventId = 'test-1'").use { c ->
                org.junit.Assert.assertTrue(c.moveToFirst())
                org.junit.Assert.assertEquals("测试事件", c.getString(0))
            }
            db.query("SELECT COUNT(*) FROM photo_categories").use { c ->
                org.junit.Assert.assertTrue(c.moveToFirst())
                org.junit.Assert.assertTrue(c.getInt(0) >= 2)
            }
            db.query("SELECT COUNT(*) FROM photos").use { c ->
                org.junit.Assert.assertTrue(c.moveToFirst())
                org.junit.Assert.assertEquals(0, c.getInt(0))
            }
        }
    }

    /** v2 → v3：照片表新增媒体类型/时长字段，旧照片按图片处理且数据不丢 */
    @Test
    fun migrate2To3_keepsPhotosAsImages() {
        helper.createDatabase(DB_NAME, 2).use { db ->
            db.execSQL(
                """
                INSERT INTO photos
                    (photoId, categoryId, fileName, mimeType, width, height,
                     sizeBytes, addedAt, sortOrder)
                VALUES
                    ('p-1', 'photo_default_selfie', 'p-1.jpg', 'image/jpeg', 100, 200,
                     12345, 1700000000000, 0)
                """.trimIndent()
            )
        }

        helper.runMigrationsAndValidate(
            DB_NAME, 3, true, Migrations.MIGRATION_2_3
        ).use { db ->
            db.query(
                "SELECT mediaType, durationMs, fileName FROM photos WHERE photoId = 'p-1'"
            ).use { c ->
                org.junit.Assert.assertTrue(c.moveToFirst())
                org.junit.Assert.assertEquals("image", c.getString(0))
                org.junit.Assert.assertEquals(0L, c.getLong(1))
                org.junit.Assert.assertEquals("p-1.jpg", c.getString(2))
            }
        }
    }

    /** v3 → v4：事件表增加 calendarOnly 字段，旧事件默认为倒数日事件（0），数据不丢 */
    @Test
    fun migrate3To4_keepsEventsAsCountdownEvents() {
        helper.createDatabase(DB_NAME, 3).use { db ->
            db.execSQL(
                """
                INSERT INTO events
                    (eventId, name, dueDate, dueDateString, createAt, lastModified,
                     hasEndDate, inTrash, lunarCalendar, alwaysOnTop, unStar,
                     repeatType, interval, isPrecise, preciseTimeOffset,
                     includeDueDate, isAccurateDate, timezoneOffset, sortOrder)
                VALUES
                    ('test-1', '测试事件', 1790000000000, '2026-09-21', 1790000000000, 1790000000000,
                     0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0)
                """.trimIndent()
            )
        }

        helper.runMigrationsAndValidate(
            DB_NAME, 4, true, Migrations.MIGRATION_3_4
        ).use { db ->
            db.query("SELECT name, calendarOnly FROM events WHERE eventId = 'test-1'").use { c ->
                org.junit.Assert.assertTrue(c.moveToFirst())
                org.junit.Assert.assertEquals("测试事件", c.getString(0))
                org.junit.Assert.assertEquals(0, c.getInt(1))
            }
        }
    }

    /*
     * ============================================================
     * 新增迁移时，取消注释并改成实际的版本号
     * ============================================================
     *
     * @Test
     * fun migrate1To2_keepsData() {
     *     // 1) 用旧版本建库并插入数据
     *     helper.createDatabase(DB_NAME, 1).use { db ->
     *         db.execSQL(
     *             """
     *             INSERT INTO events
     *                 (eventId, name, dueDate, createAt, lastModified,
     *                  hasEndDate, inTrash, lunarCalendar, alwaysOnTop, unStar,
     *                  repeatType, interval, isPrecise, preciseTimeOffset,
     *                  includeDueDate, isAccurateDate, timezoneOffset, sortOrder)
     *             VALUES
     *                 ('test-1', '测试事件', 1790000000000, 1790000000000, 1790000000000,
     *                  0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0)
     *             """.trimIndent()
     *         )
     *     }
     *
     *     // 2) 执行迁移
     *     helper.runMigrationsAndValidate(
     *         DB_NAME, 2, true, Migrations.MIGRATION_1_2
     *     ).use { db ->
     *         // 3) 断言数据还在
     *         db.query("SELECT name, note FROM events WHERE eventId = 'test-1'").use { c ->
     *             assertTrue(c.moveToFirst())
     *             assertEquals("测试事件", c.getString(0))
     *             // 新字段应该是 NULL 或默认值，不能崩
     *             assertTrue(c.isNull(1) || c.getString(1).isEmpty())
     *         }
     *     }
     * }
     */
}
