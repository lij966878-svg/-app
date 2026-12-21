package com.opendays.data

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import com.opendays.core.RepeatResolver

/**
 * 备份编解码器 —— 对应原版「设置 → 备份与恢复」的 JSON 导出/导入。
 *
 * 原版把 Realm 全量导出成一个文件（内部是 Realm 序列化格式），这里换成
 * **版本化的显式 JSON**：字段名全部通过 `@SerializedName` 固定，
 * 不依赖 Kotlin 属性名（release 构建开了 `isMinifyEnabled = true`，R8 会改属性名，
 * 没有 `@SerializedName` 的备份文件换个版本就打不开了）。
 *
 * 文件结构（[VERSION] = 1）：
 * ```json
 * {
 *   "format": "opendays-backup",
 *   "version": 1,
 *   "exportedAt": 1790000000000,
 *   "categories": [ { "categoryId": "...", "name": "生日", "builtIn": true, "sortOrder": 0 } ],
 *   "events": [ { "eventId": "...", "name": "...", "dueDate": 1790000000000, ... } ]
 * }
 * ```
 *
 * 兼容策略：
 *  - 读方向所有字段可空，缺字段走默认值（旧版本备份缺新字段也能导入）
 *  - `version` 高于 [VERSION] 直接拒绝（不猜未来格式）
 *  - 任何解析失败都走 [DecodeResult.Failed]，**本类所有公开方法都不抛异常**
 */
object BackupCodec {

    /** 备份格式标识，出现在 JSON 的 `format` 字段 */
    const val FORMAT = "opendays-backup"

    /** 当前支持的最高备份版本 */
    const val VERSION = 1

    private val gson: Gson = GsonBuilder()
        .setPrettyPrinting()
        .disableHtmlEscaping()   // 中文/emoji 原样输出，方便用户直接看备份文件
        .serializeNulls()        // null 显式写出，格式自解释
        .create()

    /**
     * 解码结果。
     *
     * [Ok] 表示格式正确，`errors` 里是「个别条目被跳过」的原因（不影响其余条目入库）；
     * [Failed] 表示整份备份不可用（格式不符 / 版本过高 / 不是合法 JSON）。
     */
    sealed interface DecodeResult {
        /** 解析成功 */
        data class Ok(
            /** 备份里的分类（已转换回实体） */
            val categories: List<CategoryEntity>,
            /** 备份里的事件（已转换回实体） */
            val events: List<EventEntity>,
            /** 单条跳过原因，空表示完全干净 */
            val errors: List<String>
        ) : DecodeResult

        /** 解析失败，`reason` 是给用户看的中文原因 */
        data class Failed(val reason: String) : DecodeResult
    }

    /**
     * 全量编码。
     *
     * @param categories 分类（一般来自 [CategoryDao.allCategories]）
     * @param events     事件（一般来自 [EventDao.allIncludingTrash]，回收站也要带上）
     * @param exportedAt 导出时间，默认取当前时间；显式传参便于测试固定快照
     * @return 可直接写文件的 JSON 文本
     */
    fun encode(
        categories: List<CategoryEntity>,
        events: List<EventEntity>,
        exportedAt: Long = System.currentTimeMillis()
    ): String {
        val file = BackupFile(
            format = FORMAT,
            version = VERSION,
            exportedAt = exportedAt,
            categories = categories.sortedWith(compareBy({ it.sortOrder }, { it.categoryId })).map { it.toBackup() },
            events = events.sortedWith(
                compareBy({ it.sortOrder }, { it.dueDate }, { it.eventId })
            ).map { it.toBackup() }
        )
        return gson.toJson(file)
    }

    /**
     * 解码并做逐条校验。
     *
     * 判重不在这里做 —— 这里只负责「JSON → 实体」，
     * 合并策略（按 `eventId` 判重、`lastModified` 新者胜出）在 [EventRepository.importJson]。
     */
    fun decode(json: String): DecodeResult {
        if (json.isBlank()) return DecodeResult.Failed("备份内容为空")

        val file = try {
            gson.fromJson(json, BackupFile::class.java)
        } catch (e: Exception) {
            // JsonSyntaxException / IllegalStateException 等统一收敛成失败结果
            return DecodeResult.Failed("不是合法的 JSON 备份：${e.message ?: e::class.java.simpleName}")
        } ?: return DecodeResult.Failed("不是合法的 JSON 备份：内容为 null")

        if (file.format != FORMAT) {
            return DecodeResult.Failed("备份格式不符：format 应为 \"$FORMAT\"，实际 \"${file.format}\"")
        }
        val version = file.version
            ?: return DecodeResult.Failed("备份格式不符：缺少 version 字段")
        if (version < 1) return DecodeResult.Failed("备份版本非法：$version")
        if (version > VERSION) return DecodeResult.Failed("备份版本过高：$version，当前最高支持 $VERSION")

        val errors = ArrayList<String>()

        val categories = ArrayList<CategoryEntity>(file.categories?.size ?: 0)
        file.categories?.forEach { row ->
            val entity = row.toEntity(errors)
            if (entity != null) categories.add(entity)
        }

        val events = ArrayList<EventEntity>(file.events?.size ?: 0)
        file.events?.forEach { row ->
            val entity = row.toEntity(errors)
            if (entity != null) events.add(entity)
        }

        return DecodeResult.Ok(categories = categories, events = events, errors = errors)
    }

    // =====================================================================
    // 传输对象（DTO）—— 与实体分开，保证「实体字段改名」不会破坏已导出的旧备份
    // =====================================================================

    private data class BackupFile(
        @SerializedName("format") var format: String? = null,
        @SerializedName("version") var version: Int? = null,
        @SerializedName("exportedAt") var exportedAt: Long? = null,
        @SerializedName("categories") var categories: List<BackupCategory>? = null,
        @SerializedName("events") var events: List<BackupEvent>? = null
    )

    private data class BackupCategory(
        @SerializedName("categoryId") var categoryId: String? = null,
        @SerializedName("name") var name: String? = null,
        @SerializedName("builtIn") var builtIn: Boolean? = null,
        @SerializedName("sortOrder") var sortOrder: Int? = null
    )

    private data class BackupEvent(
        @SerializedName("eventId") var eventId: String? = null,
        @SerializedName("name") var name: String? = null,
        @SerializedName("categoryId") var categoryId: String? = null,
        @SerializedName("dueDate") var dueDate: Long? = null,
        @SerializedName("dueDateString") var dueDateString: String? = null,
        @SerializedName("endDate") var endDate: Long? = null,
        @SerializedName("endDateString") var endDateString: String? = null,
        @SerializedName("hasEndDate") var hasEndDate: Boolean? = null,
        @SerializedName("createAt") var createAt: Long? = null,
        @SerializedName("lastModified") var lastModified: Long? = null,
        @SerializedName("deletedAt") var deletedAt: Long? = null,
        @SerializedName("inTrash") var inTrash: Boolean? = null,
        @SerializedName("lunarCalendar") var lunarCalendar: Boolean? = null,
        @SerializedName("alwaysOnTop") var alwaysOnTop: Boolean? = null,
        @SerializedName("unStar") var unStar: Boolean? = null,
        @SerializedName("repeatType") var repeatType: Int? = null,
        @SerializedName("interval") var interval: Int? = null,
        @SerializedName("isPrecise") var isPrecise: Boolean? = null,
        @SerializedName("preciseTimeOffset") var preciseTimeOffset: Long? = null,
        @SerializedName("includeDueDate") var includeDueDate: Boolean? = null,
        @SerializedName("isAccurateDate") var isAccurateDate: Boolean? = null,
        @SerializedName("timezoneName") var timezoneName: String? = null,
        @SerializedName("timezoneOffset") var timezoneOffset: Int? = null,
        @SerializedName("sortOrder") var sortOrder: Int? = null,
        /** 仅在日历显示、不进入倒数日；旧备份没有该字段时按 false 处理 */
        @SerializedName("calendarOnly") var calendarOnly: Boolean? = null
    )

    // =====================================================================
    // 实体 → DTO
    // =====================================================================

    private fun CategoryEntity.toBackup() = BackupCategory(
        categoryId = categoryId,
        name = name,
        builtIn = builtIn,
        sortOrder = sortOrder
    )

    private fun EventEntity.toBackup() = BackupEvent(
        eventId = eventId,
        name = name,
        categoryId = categoryId,
        dueDate = dueDate,
        dueDateString = dueDateString,
        endDate = endDate,
        endDateString = endDateString,
        hasEndDate = hasEndDate,
        createAt = createAt,
        lastModified = lastModified,
        deletedAt = deletedAt,
        inTrash = inTrash,
        lunarCalendar = lunarCalendar,
        alwaysOnTop = alwaysOnTop,
        unStar = unStar,
        repeatType = repeatType,
        interval = interval,
        isPrecise = isPrecise,
        preciseTimeOffset = preciseTimeOffset,
        includeDueDate = includeDueDate,
        isAccurateDate = isAccurateDate,
        timezoneName = timezoneName,
        timezoneOffset = timezoneOffset,
        sortOrder = sortOrder,
        calendarOnly = calendarOnly
    )

    // =====================================================================
    // DTO → 实体（带校验，失败只记一条 error 并跳过该条）
    // =====================================================================

    private fun BackupCategory.toEntity(errors: MutableList<String>): CategoryEntity? {
        val id = categoryId?.takeIf { it.isNotBlank() }
            ?: run {
                errors.add("分类缺少 categoryId，已跳过")
                return null
            }
        val displayName = name?.takeIf { it.isNotBlank() } ?: id
        // 内置分类 ID 一律按内置处理：防止备份里被改成 builtIn=false 后又被删掉
        val isBuiltIn = AppDatabase.BUILTIN_IDS.contains(id) || builtIn == true
        return CategoryEntity(
            categoryId = id,
            name = displayName,
            builtIn = isBuiltIn,
            sortOrder = sortOrder ?: AppDatabase.CUSTOM_SORT_ORDER_START
        )
    }

    private fun BackupEvent.toEntity(errors: MutableList<String>): EventEntity? {
        val id = eventId?.takeIf { it.isNotBlank() }
            ?: run {
                errors.add("事件缺少 eventId，已跳过")
                return null
            }
        val displayName = name?.takeIf { it.isNotBlank() }
            ?: run {
                errors.add("事件 $id 缺少 name，已跳过")
                return null
            }
        val due = dueDate
            ?: run {
                errors.add("事件 $id 缺少 dueDate，已跳过")
                return null
            }

        // lastModified 缺失时退回 createAt，再退回「当前时间」——
        // 保证导入后该条事件的 lastModified 不比库里的旧，否则会被判重规则永久跳过
        val modified = lastModified ?: createAt ?: System.currentTimeMillis()
        val created = createAt ?: modified
        val end = endDate?.takeIf { it > 0L }

        return EventEntity(
            eventId = id,
            name = displayName,
            categoryId = categoryId?.takeIf { it.isNotBlank() },
            dueDate = due,
            dueDateString = dueDateString,
            endDate = end,
            endDateString = endDateString,
            hasEndDate = hasEndDate ?: (end != null),
            createAt = created,
            lastModified = modified,
            deletedAt = deletedAt?.takeIf { it > 0L },
            inTrash = inTrash ?: false,
            lunarCalendar = lunarCalendar ?: false,
            alwaysOnTop = alwaysOnTop ?: false,
            unStar = unStar ?: false,
            // 未知重复类型回落到「不重复」，与重复解析器 RepeatResolver.RepeatType.of 的兜底一致
            repeatType = RepeatResolver.RepeatType.of(repeatType ?: RepeatResolver.RepeatType.NONE.code).code,
            interval = (interval ?: 0).coerceAtLeast(0),
            isPrecise = isPrecise ?: false,
            preciseTimeOffset = preciseTimeOffset ?: 0L,
            includeDueDate = includeDueDate ?: false,
            isAccurateDate = isAccurateDate ?: true,
            timezoneName = timezoneName?.takeIf { it.isNotBlank() },
            timezoneOffset = timezoneOffset ?: 0,
            sortOrder = sortOrder ?: 0,
            calendarOnly = calendarOnly ?: false
        )
    }
}
