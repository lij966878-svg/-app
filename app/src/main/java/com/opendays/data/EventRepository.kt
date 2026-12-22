package com.opendays.data

import com.opendays.core.DateHelper
import com.opendays.core.RepeatResolver
import kotlinx.coroutines.flow.Flow
import java.util.Calendar
import java.util.UUID

/**
 * 事件仓库 —— 数据层唯一出入口，UI/ViewModel 只依赖本类，不直接碰 DAO。
 *
 * 对应原版 `DaysApplication` 里那层「Realm 帮助类 + 业务方法」的合并物：
 * 原版把增删改查散落在各个 Activity 中直接操作 Realm，这里统一收敛，
 * 保证「软删除 + 30 天回收站」「置顶」「备份导入去重」这些规则只有一份实现。
 */
class EventRepository(
    private val eventDao: EventDao,
    private val categoryDao: CategoryDao,
    /** 事件数据变化后的通知（由 App 注入：重排提醒、刷新小组件） */
    private val onEventsChanged: () -> Unit = {}
) {

    /** 回收站保留时长（毫秒），与 [TrashPolicy.RETENTION_DAYS] 保持一致 */
    private val trashRetentionMillis: Long = TrashPolicy.RETENTION_DAYS * MILLIS_PER_DAY

    // =====================================================================
    // 读
    // =====================================================================

    /**
     * 倒数日列表数据流：置顶 → 手动排序 → 目标日期，已排除回收站与「仅在日历显示」的事件。
     *
     * 对应原版首页 `DateListFragment` 的数据源。
     */
    fun observeActive(): Flow<List<EventEntity>> = eventDao.observeActive()

    /**
     * 日历使用的数据流：全部未删除事件（倒数日事件 + 仅在日历显示的事件）。
     *
     * 在倒数日建的事件一定在这里；在日历里建的事件也在这里，但不会出现在 [observeActive]。
     */
    fun observeCalendarActive(): Flow<List<EventEntity>> = eventDao.observeCalendarActive()

    /** 当前活跃的倒数日事件一次性快照（节日页「已加入」判断等场景用） */
    suspend fun activeSnapshot(): List<EventEntity> = eventDao.allActive()

    /** 当前全部未删除事件的一次性快照（含仅在日历显示的事件，用于日历视图与判重） */
    suspend fun calendarSnapshot(): List<EventEntity> = eventDao.allCalendarActive()

    /**
     * 在日历的某一天直接添加一条「仅日历」事件（不进入倒数日、不进提醒与小组件）。
     *
     *  - 目标日期固定为 [year]-[month]-[day] 当天 0 点；
     *  - 不重复、非农历、无区间；
     *  - 若这一天已经有一条同名的「仅日历」事件，直接返回它的 id（不重复插入）；
     *  - createAt 取「当前时间」与「已有最大 createAt + 1」中的较大者，
     *    保证连续添加多个事件时，后加的一定排在先加的下面。
     *
     * @return 新事件（或已存在的同名仅日历事件）的 eventId
     */
    suspend fun addCalendarOnlyEvent(year: Int, month: Int, day: Int, rawName: String): String {
        val name = rawName.trim()
        val due = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day)
            DateHelper.zeroTime(this)
        }
        val existing = eventDao.allCalendarActive().firstOrNull { e ->
            e.calendarOnly && e.name.trim() == name &&
                    DateHelper.daysBetween(e.dueCalendar(), due) == 0L
        }
        if (existing != null) return existing.eventId

        val now = System.currentTimeMillis()
        val latestCreated = eventDao.allIncludingTrash().maxOfOrNull { it.createAt } ?: 0L
        val createdAt = maxOf(now, latestCreated + 1L)
        val id = UUID.randomUUID().toString()
        val entity = EventEntity(
            eventId = id,
            name = name,
            categoryId = null,
            dueDate = due.timeInMillis,
            dueDateString = DateHelper.format(due, DateHelper.DateStyle.ISO),
            hasEndDate = false,
            endDate = null,
            endDateString = null,
            createAt = createdAt,
            lastModified = now,
            lunarCalendar = false,
            repeatType = RepeatResolver.RepeatType.NONE.code,
            interval = 0,
            calendarOnly = true
        )
        eventDao.upsert(entity)
        notifyChanged()
        return id
    }

    /**
     * 回收站数据流，按删除时间倒序。
     *
     * 对应原版「设置 → 回收站」。
     */
    fun observeTrash(): Flow<List<EventEntity>> = eventDao.observeTrash()

    /**
     * 取单条事件（回收站里的也能取到），不存在返回 null。
     *
     * 对应原版详情页/编辑页的 `findFirst()`。
     */
    suspend fun get(id: String): EventEntity? = eventDao.findById(id)

    /**
     * 按分类筛选的事件流（不含回收站），按目标日期升序。
     *
     * 对应原版分类页的列表。**接口契约里没列这一条**，属于补充入口：
     * [EventDao.observeByCategory] 在契约中存在，若仓库不转发，UI 就只能绕过仓库直接碰 DAO。
     */
    fun observeByCategory(categoryId: String): Flow<List<EventEntity>> =
        eventDao.observeByCategory(categoryId)

    /**
     * 分类列表流，内置分类在前、自定义分类在后。
     *
     * 对应原版侧栏 / 编辑页的分类下拉框。**接口契约里没列这一条**，属于补充入口，
     * 理由同上（[CategoryDao.observeAll] 需要能透出去）。
     */
    fun observeCategories(): Flow<List<CategoryEntity>> = categoryDao.observeAll()

    // =====================================================================
    // 写
    // =====================================================================

    /**
     * 保存事件，返回最终主键。
     *
     * 对应原版 `EditActivity` 的「保存」：
     *  - [EventEntity.eventId] 为空 → 视为新建，生成 UUID 并写入 `createAt`
     *  - 非空 → 视为编辑，保留原 `createAt`，只刷新 `lastModified`
     *
     * `lastModified` 每次都会刷新，这是备份导入「新者胜出」判重的依据。
     */
    suspend fun save(event: EventEntity): String {
        val now = System.currentTimeMillis()
        val isNew = event.eventId.isBlank()
        val id = if (isNew) UUID.randomUUID().toString() else event.eventId
        val entity = event.copy(
            eventId = id,
            createAt = if (isNew || event.createAt <= 0L) now else event.createAt,
            lastModified = now
        )
        eventDao.upsert(entity)
        notifyChanged()
        return id
    }

    /**
     * 移到回收站（软删除）。
     *
     * 对应原版列表项左滑「删除」——不真删，[TrashPolicy.RETENTION_DAYS] 天后由
     * [purgeExpiredTrash] 物理清理。
     */
    suspend fun moveToTrash(id: String) {
        eventDao.moveToTrash(id, System.currentTimeMillis())
        notifyChanged()
    }

    /**
     * 从回收站恢复。
     *
     * 对应原版回收站的「恢复」。
     */
    suspend fun restore(id: String) {
        eventDao.restore(id)
        notifyChanged()
    }

    /**
     * 物理删除单条（回收站里的「立即删除」）。
     */
    suspend fun deleteHard(id: String) {
        eventDao.deleteHard(id)
        notifyChanged()
    }

    /**
     * 置顶 / 取消置顶。
     *
     * 对应原版长按菜单的「置顶」。
     */
    suspend fun setOnTop(id: String, onTop: Boolean) {
        eventDao.setOnTop(id, onTop)
        notifyChanged()
    }

    /**
     * 清理过期回收站（启动时调用一次）。
     *
     * 对应原版 `DaysApplication.onCreate()` 里的回收站清理：删掉
     * `deletedAt` 早于「现在 - [TrashPolicy.RETENTION_DAYS] 天」的条目。
     * 调用方负责放到 IO 线程 / 协程里。
     */
    suspend fun purgeExpiredTrash() {
        eventDao.purgeTrashBefore(System.currentTimeMillis() - trashRetentionMillis)
    }

    // =====================================================================
    // 备份
    // =====================================================================

    /**
     * 全量导出为 JSON 文本。
     *
     * 对应原版「备份」：分类 + 全部事件（**包含回收站**，避免换机后回收站内容凭空消失）。
     * 输出结构与版本号见 [BackupCodec]。
     */
    suspend fun exportJson(): String = BackupCodec.encode(
        categories = categoryDao.allCategories(),
        events = eventDao.allIncludingTrash()
    )

    /**
     * 合并导入（不覆盖整库，只按主键合并）。
     *
     * 对应原版「恢复」：**恢复不是清库重灌**，而是把备份里的条目并进现有数据。
     *
     * 判重策略：
     *  1. 分类先落库（事件可能引用它们）；内置分类永远不被备份覆盖名称，
     *     自定义分类同 ID 时以备份内容为准。分类的增改不计入 [ImportResult] 计数。
     *  2. 事件按 `eventId` 判重：
     *     - 库里没有 → 插入，计入 [ImportResult.created]
     *     - 库里有，且备份的 `lastModified` **严格大于**库里的 → 覆盖，计入 [ImportResult.updated]
     *     - 库里有，但备份的 `lastModified` 更旧或相同 → 保留库里版本，计入 [ImportResult.skipped]
     *  3. 单条校验失败（缺 eventId / name / dueDate）只跳过该条，原因进 [ImportResult.errors]，
     *     其余条目照常入库；整份格式不符时 [ImportResult.errors] 只有一条原因且三个计数全为 0。
     *
     * @return 合并统计，见 [ImportResult]
     */
    suspend fun importJson(json: String): ImportResult {
        val result = when (val decoded = BackupCodec.decode(json)) {
            is BackupCodec.DecodeResult.Failed -> ImportResult(0, 0, 0, listOf(decoded.reason))
            is BackupCodec.DecodeResult.Ok -> merge(decoded)
        }
        notifyChanged()
        return result
    }

    private fun notifyChanged() {
        runCatching { onEventsChanged() }
    }

    /** 合并主流程，见 [importJson] 的判重策略 */
    private suspend fun merge(decoded: BackupCodec.DecodeResult.Ok): ImportResult {
        val errors = decoded.errors.toMutableList()

        // ---------- ① 分类：先落库 ----------
        val knownCategories = categoryDao.allCategories().associateByTo(LinkedHashMap()) { it.categoryId }
        val categoryWrites = ArrayList<CategoryEntity>()
        decoded.categories.forEach { incoming ->
            val existing = knownCategories[incoming.categoryId]
            when {
                existing == null -> {
                    categoryWrites.add(incoming)
                    knownCategories[incoming.categoryId] = incoming
                }
                // 内置分类受保护：不覆盖，避免备份把「生日」改名成别的
                existing.builtIn -> Unit
                existing != incoming -> {
                    categoryWrites.add(incoming.copy(builtIn = false))
                    knownCategories[incoming.categoryId] = incoming
                }
                else -> Unit
            }
        }
        if (categoryWrites.isNotEmpty()) categoryDao.upsertAll(categoryWrites)

        // ---------- ② 事件：按 eventId + lastModified 合并 ----------
        val knownEvents = eventDao.allIncludingTrash().associateByTo(LinkedHashMap()) { it.eventId }
        val eventWrites = ArrayList<EventEntity>()
        var created = 0
        var updated = 0
        var skipped = 0

        decoded.events.forEach { incoming ->
            val missingCategory = incoming.categoryId
            if (missingCategory != null && !knownCategories.containsKey(missingCategory)) {
                errors.add("事件 ${incoming.eventId} 引用了不存在的分类 $missingCategory，已按未分类处理")
            }
            val existing = knownEvents[incoming.eventId]
            when {
                existing == null -> {
                    eventWrites.add(incoming)
                    knownEvents[incoming.eventId] = incoming
                    created++
                }
                incoming.lastModified > existing.lastModified -> {
                    eventWrites.add(incoming)
                    knownEvents[incoming.eventId] = incoming
                    updated++
                }
                else -> skipped++
            }
        }
        if (eventWrites.isNotEmpty()) eventDao.upsertAll(eventWrites)

        return ImportResult(
            created = created,
            updated = updated,
            skipped = skipped,
            errors = errors
        )
    }

    private companion object {
        /** 一天的毫秒数，与 [com.opendays.core.DateHelper] 内部常量同值 */
        const val MILLIS_PER_DAY = 86_400_000L
    }
}

/**
 * 备份导入的合并统计。
 *
 * 对应原版恢复完成后弹的那句「共导入 N 条」——原版只报总数，
 * 这里拆成三个计数，让用户能分清「真的新增」和「与本地相同被跳过」。
 *
 * 注意：计数**只统计事件**，分类的补齐/更新不计数；
 * [errors] 既包含整份备份不可用的原因（此时三个计数均为 0），
 * 也包含单条被跳过的原因（其余条目已正常入库，被跳过的条目只体现在这里，不重复计入 [skipped]）。
 */
data class ImportResult(
    /** 新插入的事件数 */
    val created: Int,
    /** 覆盖更新的事件数（备份侧 `lastModified` 更新） */
    val updated: Int,
    /** 跳过的事件数（库里的 `lastModified` 更新或相同，故保留本地版本） */
    val skipped: Int,
    /** 失败/警告原因，空表示完全成功 */
    val errors: List<String>
)
