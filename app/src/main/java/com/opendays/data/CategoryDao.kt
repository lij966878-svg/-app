package com.opendays.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 分类表 DAO —— 对应原版 `RealmCategoryModel` 的读写集合。
 *
 * 原版内置 5 个分类（生日 / 纪念日 / 考试 / 倒数 / 正数）随 App 首次启动写入，
 * 用户自建分类跟在内置分类之后。这里的排序规则固定为：
 *   `sortOrder ASC`（内置 0–4，自定义从 100 起） → `name ASC`（同序时按名称稳定排序）。
 */
@Dao
interface CategoryDao {

    /**
     * 观察全部分类 —— 对应原版侧栏 / 分类管理页的分类列表。
     */
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    /**
     * 取全部类别的一次性快照 —— 备份导出与导入判重使用。
     */
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name ASC")
    suspend fun allCategories(): List<CategoryEntity>

    /**
     * 按主键取分类，不存在返回 null —— 对应原版 `equalTo("categoryId", id).findFirst()`。
     */
    @Query("SELECT * FROM categories WHERE categoryId = :id")
    suspend fun findById(id: String): CategoryEntity?

    /**
     * 分类总数（含内置）—— 用于「是否首次启动」之类的判断。
     */
    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    /**
     * 插入或整条覆盖 —— 对应原版 `Realm.insertOrUpdate()`。
     */
    @Upsert
    suspend fun upsert(category: CategoryEntity)

    /**
     * 批量插入或整条覆盖 —— 备份导入时一次性落库，避免逐条提交。
     */
    @Upsert
    suspend fun upsertAll(categories: List<CategoryEntity>)

    /**
     * 删除**自定义**分类（内置分类受保护，`builtIn = 1` 的行永远不会被删）。
     *
     * 对应原版分类管理里的「删除」：只允许删自建分类，返回受影响行数（0 表示被保护）。
     * 删完请顺手调用 [EventDao.detachFromCategory] 把旗下事件归到未分类。
     */
    @Query("DELETE FROM categories WHERE categoryId = :id AND builtIn = 0")
    suspend fun deleteCustom(id: String): Int
}
