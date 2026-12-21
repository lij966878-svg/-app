package com.opendays.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 事件表 DAO —— 对应原版 `RealmDateContentModel` 的查询集合。
 *
 * 原版所有列表都是在内存里对 Realm 结果排序；这里把排序下沉到 SQL，
 * 保证 `Flow` 每次发射的都是「已按业务优先级排好」的列表，UI 不需要二次排序：
 *   置顶（alwaysOnTop DESC） > 手动排序（sortOrder ASC） > 目标日期（dueDate ASC）
 * 这与原版 `DateListAdapter` 的展示顺序一致。
 */
@Dao
interface EventDao {

    /**
     * 观察回收站外的事件列表。
     *
     * 对应原版首页列表（倒数日）：置顶事件永远在最前，其次按用户拖动得到的 `sortOrder`，
     * 最后按目标日期升序（越近的越靠前）。
     *
     * 只包含倒数日事件：`calendarOnly = 1`（仅在日历显示）的事件不出现在倒数日列表、
     * 小组件、提醒与节日页「已加入」判断中。
     */
    @Query("SELECT * FROM events WHERE inTrash = 0 AND calendarOnly = 0 ORDER BY alwaysOnTop DESC, sortOrder ASC, dueDate ASC")
    fun observeActive(): Flow<List<EventEntity>>

    /**
     * 观察全部未删除事件（倒数日事件 + 仅在日历显示的事件），供日历页与管理日历事件使用。
     *
     * 排序与 [observeActive] 一致。
     */
    @Query("SELECT * FROM events WHERE inTrash = 0 ORDER BY alwaysOnTop DESC, sortOrder ASC, dueDate ASC")
    fun observeCalendarActive(): Flow<List<EventEntity>>

    /**
     * 观察回收站列表 —— 对应原版「最近删除」，按删除时间倒序（刚删的排最前）。
     */
    @Query("SELECT * FROM events WHERE inTrash = 1 ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<EventEntity>>

    /**
     * 按主键取单条事件，不存在返回 null。
     *
     * 对应原版 `Realm.where(...).equalTo("eventId", id).findFirst()`；
     * 回收站里的事件同样能查到（原版的「恢复」依赖这一点）。
     */
    @Query("SELECT * FROM events WHERE eventId = :id")
    suspend fun findById(id: String): EventEntity?

    /**
     * 观察某个分类下的事件（不含回收站），按目标日期升序。
     *
     * 对应原版分类页 / 侧栏「点分类筛选列表」的行为。
     */
    @Query("SELECT * FROM events WHERE categoryId = :categoryId AND inTrash = 0 AND calendarOnly = 0 ORDER BY dueDate ASC")
    fun observeByCategory(categoryId: String): Flow<List<EventEntity>>

    /**
     * 插入或整条覆盖（主键存在即覆盖）。
     *
     * 对应原版 `Realm.insertOrUpdate()`；`@Upsert` 需要 Room 2.5+，本工程用 2.6.1。
     */
    @Upsert
    suspend fun upsert(event: EventEntity)

    /**
     * 批量插入或整条覆盖。
     *
     * 本方法是为「备份导入」新增的批量入口（[EventRepository.importJson] 使用），
     * 语义与单条 [upsert] 完全一致，仅在同一个事务里跑，避免逐条提交。
     */
    @Upsert
    suspend fun upsertAll(events: List<EventEntity>)

    /**
     * 软删除：打上 `inTrash = 1` 并记录删除时间。
     *
     * 对应原版「移到回收站」，不物理删除，保留 [TrashPolicy.RETENTION_DAYS] 天。
     *
     * @param now 删除时间（毫秒时间戳），由调用方传入，便于测试固定时间
     */
    @Query("UPDATE events SET inTrash = 1, deletedAt = :now WHERE eventId = :id")
    suspend fun moveToTrash(id: String, now: Long)

    /**
     * 从回收站恢复：清掉软删除标记。
     *
     * 对应原版「恢复」按钮；`deletedAt` 必须同时置 NULL，否则清理任务会误删。
     */
    @Query("UPDATE events SET inTrash = 0, deletedAt = NULL WHERE eventId = :id")
    suspend fun restore(id: String)

    /**
     * 物理删除单条。
     *
     * 对应原版回收站里的「立即删除」。
     */
    @Query("DELETE FROM events WHERE eventId = :id")
    suspend fun deleteHard(id: String)

    /**
     * 物理清理回收站里「删除时间早于 before」的事件。
     *
     * 对应原版启动时自动清理超过 30 天的回收站项；返回被清掉的行数。
     *
     * @param before 截止时间（毫秒时间戳），通常是 `now - 30 天`
     */
    @Query("DELETE FROM events WHERE inTrash = 1 AND deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun purgeTrashBefore(before: Long): Int

    /**
     * 置顶 / 取消置顶。
     *
     * 对应原版列表项长按菜单里的「置顶」。
     */
    @Query("UPDATE events SET alwaysOnTop = :onTop WHERE eventId = :id")
    suspend fun setOnTop(id: String, onTop: Boolean)

    /**
     * 全部「未删除」的倒数日事件（一次性快照，不是 Flow）。
     *
     * 对应原版导出前先 `findAll()` 取快照的写法。
     */
    @Query("SELECT * FROM events WHERE inTrash = 0 AND calendarOnly = 0")
    suspend fun allActive(): List<EventEntity>

    /**
     * 全部「未删除」事件（含仅在日历显示的事件），供日历相关的一次性快照使用。
     */
    @Query("SELECT * FROM events WHERE inTrash = 0")
    suspend fun allCalendarActive(): List<EventEntity>

    /**
     * 全部事件，**包含回收站**。
     *
     * 本方法是为「全量导出 / 导入判重」新增的入口（[EventRepository.exportJson]、
     * [EventRepository.importJson] 使用）。回收站内容也要进备份，
     * 否则用户「导出→换机→导入」之后回收站会被静默清空。
     */
    @Query("SELECT * FROM events")
    suspend fun allIncludingTrash(): List<EventEntity>

    /**
     * 把某个分类下的事件全部置为「未分类」。
     *
     * 对应原版删除自定义分类时把旗下事件归到未分类的行为（`categoryId` 置 NULL），
     * 而不是级联删事件。
     */
    @Query("UPDATE events SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun detachFromCategory(categoryId: String): Int
}
