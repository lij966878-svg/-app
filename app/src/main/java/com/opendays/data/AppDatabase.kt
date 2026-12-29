package com.opendays.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 应用数据库 —— 原版用 Realm（`app.realm`），这里换成 Room 的等价结构。
 *
 * 表结构：
 *  - [EventEntity] → `events`（原版 `RealmDateContentModel`）
 *  - [CategoryEntity] → `categories`（原版 `RealmCategoryModel`）
 *
 * `version = 1` 且 `exportSchema = false`：当前只有一个版本，不做 schema 导出，
 * 也不注册任何 Migration —— 后续加字段时再补 `Migration` 并把本值 +1。
 */
@Database(
    entities = [EventEntity::class, CategoryEntity::class, PhotoCategoryEntity::class, PhotoEntity::class, NoteEntity::class],
    version = 6,
    // 开启 schema 导出：每次改字段都会在 app/schemas/ 下生成一份 JSON 快照，
    // 迁移测试（MigrationTestHelper）靠它比对，也是「数据不丢」的凭证。
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    /** 事件表访问入口 */
    abstract fun eventDao(): EventDao

    /** 分类表访问入口 */
    abstract fun categoryDao(): CategoryDao

    /** 照片与照片分类访问入口 */
    abstract fun photoDao(): PhotoDao

    /** 笔记访问入口 */
    abstract fun noteDao(): NoteDao

    companion object {

        /** 数据库文件名 —— 与原版 `daysmatter.realm` 区分，便于两者的备份互不干扰 */
        const val DB_NAME = "opendays.db"

        // ------------------------------------------------------------------
        // 内置分类固定 ID：写死是为了「导入旧备份 / 换机」后仍能对上同一批分类，
        // 原版用自增主键 + buildInCategoryId 双轨记录，这里直接固定 ID 更省事。
        // ------------------------------------------------------------------
        const val BUILTIN_BIRTHDAY = "builtin_birthday"
        const val BUILTIN_ANNIVERSARY = "builtin_anniversary"
        const val BUILTIN_EXAM = "builtin_exam"
        const val BUILTIN_COUNTDOWN = "builtin_countdown"
        const val BUILTIN_COUNTUP = "builtin_countup"

        /** 自定义分类的 `sortOrder` 起点，保证永远排在内置分类之后 */
        const val CUSTOM_SORT_ORDER_START = 100

        /** 内置分类定义（顺序即展示顺序，`sortOrder` 0–4） */
        val BUILTIN_CATEGORIES: List<CategoryEntity> = listOf(
            CategoryEntity(BUILTIN_BIRTHDAY, "生日", builtIn = true, sortOrder = 0),
            CategoryEntity(BUILTIN_ANNIVERSARY, "纪念日", builtIn = true, sortOrder = 1),
            CategoryEntity(BUILTIN_EXAM, "考试", builtIn = true, sortOrder = 2),
            CategoryEntity(BUILTIN_COUNTDOWN, "倒数", builtIn = true, sortOrder = 3),
            CategoryEntity(BUILTIN_COUNTUP, "正数", builtIn = true, sortOrder = 4)
        )

        /** 内置分类 ID 集合 —— 导入备份时用来判断某条分类是否受保护 */
        val BUILTIN_IDS: Set<String> = BUILTIN_CATEGORIES.map { it.categoryId }.toSet()

        /**
         * 建库回调：首次创建表结构后立刻写入内置分类。
         *
         * 对应原版 `DaysApplication.onCreate()` 里「`realm.isEmpty` 则灌入内置分类」的逻辑。
         * 这里用 `INSERT OR IGNORE`，即使回调被重放也不会产生重复行。
         *
         * 注意：回调拿到的是 [SupportSQLiteDatabase]，此时 DAO 还没有建立（Room 尚未初始化完成），
         * 因此必须直接用 SQL 写入，不能调 [categoryDao]。
         */
        val CALLBACK: RoomDatabase.Callback = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                BUILTIN_CATEGORIES.forEach { category ->
                    db.execSQL(
                        "INSERT OR IGNORE INTO categories (categoryId, name, builtIn, sortOrder) VALUES (?, ?, ?, ?)",
                        arrayOf<Any>(category.categoryId, category.name, 1, category.sortOrder)
                    )
                }
                PhotoDefaults.seed(db)
            }
        }
    }
}
