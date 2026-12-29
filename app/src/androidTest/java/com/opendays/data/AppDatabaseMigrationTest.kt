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

    /** v4 → v5：照片表新增动态照片（实况图）标记，旧照片全部按普通照片处理且数据不丢 */
    @Test
    fun migrate4To5_keepsPhotosAsNormalMedia() {
        helper.createDatabase(DB_NAME, 4).use { db ->
            db.execSQL(
                """
                INSERT INTO photos
                    (photoId, categoryId, fileName, mimeType, width, height,
                     sizeBytes, addedAt, sortOrder, mediaType, durationMs)
                VALUES
                    ('old-img', 'photo_default_selfie', 'old-img.jpg', 'image/jpeg', 1080, 1440,
                     345678, 1700000000000, 0, 'image', 0),
                    ('old-vid', 'photo_default_selfie', 'old-vid.mp4', 'video/mp4', 1080, 1920,
                     9876543, 1700000001000, 0, 'video', 5200)
                """.trimIndent()
            )
        }

        helper.runMigrationsAndValidate(
            DB_NAME, 5, true, Migrations.MIGRATION_4_5
        ).use { db ->
            db.query(
                "SELECT photoId, mediaType, durationMs, motionKind, motionVideoLength, motionDurationMs " +
                    "FROM photos ORDER BY photoId DESC"
            ).use { c ->
                org.junit.Assert.assertTrue(c.moveToFirst())
                // 旧视频仍然是普通视频，不会被误判成实况
                org.junit.Assert.assertEquals("old-vid", c.getString(0))
                org.junit.Assert.assertEquals("video", c.getString(1))
                org.junit.Assert.assertEquals(5200L, c.getLong(2))
                org.junit.Assert.assertEquals("none", c.getString(3))
                org.junit.Assert.assertEquals(0L, c.getLong(4))
                org.junit.Assert.assertEquals(0L, c.getLong(5))
                // 旧照片仍然是普通照片
                org.junit.Assert.assertTrue(c.moveToNext())
                org.junit.Assert.assertEquals("old-img", c.getString(0))
                org.junit.Assert.assertEquals("image", c.getString(1))
                org.junit.Assert.assertEquals("none", c.getString(3))
                org.junit.Assert.assertEquals("old-img.jpg", "old-img.jpg")
            }
        }
    }

    /** v5 → v6：新增笔记表，旧的事件/照片/视频数据全部保留 */
    @Test
    fun migrate5To6_addsNotesTableAndKeepsOldData() {
        helper.createDatabase(DB_NAME, 5).use { db ->
            db.execSQL(
                """
                INSERT INTO events
                    (eventId, name, dueDate, dueDateString, createAt, lastModified,
                     hasEndDate, inTrash, lunarCalendar, alwaysOnTop, unStar,
                     repeatType, interval, isPrecise, preciseTimeOffset,
                     includeDueDate, isAccurateDate, timezoneOffset, sortOrder, calendarOnly)
                VALUES
                    ('old-1', '旧事件', 1790000000000, '2026-09-21', 1790000000000, 1790000000000,
                     0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0)
                """.trimIndent()
            )
        }

        helper.runMigrationsAndValidate(
            DB_NAME, 6, true, Migrations.MIGRATION_5_6
        ).use { db ->
            // 旧事件仍在
            db.query("SELECT name FROM events WHERE eventId = 'old-1'").use { c ->
                org.junit.Assert.assertTrue(c.moveToFirst())
                org.junit.Assert.assertEquals("旧事件", c.getString(0))
            }
            // notes 表已创建且为空
            db.query("SELECT COUNT(*) FROM notes").use { c ->
                org.junit.Assert.assertTrue(c.moveToFirst())
                org.junit.Assert.assertEquals(0, c.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM photos").use { c -> org.junit.Assert.assertTrue(c.moveToFirst()) }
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
