package com.opendays.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.opendays.core.RepeatResolver

/**
 * 事件实体 —— 字段逆向自 com.clover.daysmatter.models.RealmDateContentModel
 *
 * 只保留核心字段，去掉全部外观/云同步/付费相关项：
 *   ✗ albumCoverId    相册封面（皮肤）
 *   ✗ isCloudData     云同步
 *   ✗ buildInCategoryId（合并进 categoryId）
 *   ✗ status / alarmRequestCode / alertList（提醒用独立表更清晰）
 */
@Entity(
    tableName = "events",
    indices = [Index("dueDate"), Index("categoryId"), Index("inTrash")]
)
data class EventEntity(
    @PrimaryKey
    @ColumnInfo(name = "eventId")
    val eventId: String,

    /** 事件名 */
    @ColumnInfo(name = "name")
    val name: String,

    /** 分类 ID，null 表示未分类 */
    @ColumnInfo(name = "categoryId")
    val categoryId: String? = null,

    /** 目标日期（当天 0 点的时间戳） */
    @ColumnInfo(name = "dueDate")
    val dueDate: Long,

    /** 原始日期字符串，保留用户输入的精度（如「2026-03-01」） */
    @ColumnInfo(name = "dueDateString")
    val dueDateString: String? = null,

    /** 区间事件：结束日期 */
    @ColumnInfo(name = "endDate")
    val endDate: Long? = null,

    @ColumnInfo(name = "endDateString")
    val endDateString: String? = null,

    /** 是否区间事件 */
    @ColumnInfo(name = "hasEndDate")
    val hasEndDate: Boolean = false,

    @ColumnInfo(name = "createAt")
    val createAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "lastModified")
    val lastModified: Long = System.currentTimeMillis(),

    /** 软删除时间，null 表示未删除 */
    @ColumnInfo(name = "deletedAt")
    val deletedAt: Long? = null,

    /** 是否在回收站 */
    @ColumnInfo(name = "inTrash")
    val inTrash: Boolean = false,

    /** 农历事件 */
    @ColumnInfo(name = "lunarCalendar")
    val lunarCalendar: Boolean = false,

    /** 置顶 */
    @ColumnInfo(name = "alwaysOnTop")
    val alwaysOnTop: Boolean = false,

    /** 取消星标 */
    @ColumnInfo(name = "unStar")
    val unStar: Boolean = false,

    /** 重复类型，见 RepeatResolver.RepeatType */
    @ColumnInfo(name = "repeatType")
    val repeatType: Int = RepeatResolver.RepeatType.NONE.code,

    /** 重复间隔，0 视为 1 */
    @ColumnInfo(name = "interval")
    val interval: Int = 0,

    /** 是否精确到时分秒 */
    @ColumnInfo(name = "isPrecise")
    val isPrecise: Boolean = false,

    /** 精确时间的偏移（相对当天 0 点的毫秒数） */
    @ColumnInfo(name = "preciseTimeOffset")
    val preciseTimeOffset: Long = 0L,

    /** 是否把当天算进天数（includeDueDate） */
    @ColumnInfo(name = "includeDueDate")
    val includeDueDate: Boolean = false,

    /** 日期是否精确（false 表示只记到月/年） */
    @ColumnInfo(name = "isAccurateDate")
    val isAccurateDate: Boolean = true,

    /** 时区名，null 表示用系统默认 */
    @ColumnInfo(name = "timezoneName")
    val timezoneName: String? = null,

    @ColumnInfo(name = "timezoneOffset")
    val timezoneOffset: Int = 0,

    /** 排序权重，越小越前 */
    @ColumnInfo(name = "sortOrder")
    val sortOrder: Int = 0,

    /**
     * true = 仅在日历中显示的事件（在日历里点某一天新建的事件）。
     *
     *  - 不进入倒数日列表、桌面小组件、提醒和节日页的「已加入」判断；
     *  - 在日历中照常显示；
     *  - 在倒数日里创建的事件恒为 false，因此一定会出现在日历中。
     */
    @ColumnInfo(name = "calendarOnly", defaultValue = "0")
    val calendarOnly: Boolean = false
) {
    val repeat: RepeatResolver.RepeatType
        get() = RepeatResolver.RepeatType.of(repeatType)
}

/** 分类 */
@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "categoryId")
    val categoryId: String,

    @ColumnInfo(name = "name")
    val name: String,

    /** 内置分类标记：生日 / 纪念日 / 考试 / 倒数 / 正数 */
    @ColumnInfo(name = "builtIn")
    val builtIn: Boolean = false,

    @ColumnInfo(name = "sortOrder")
    val sortOrder: Int = 0
)

/** 回收站里保留多久（天）后彻底删除 */
object TrashPolicy {
    const val RETENTION_DAYS = 30
}
