package com.opendays.data

import androidx.room.TypeConverter
import java.util.Calendar
import java.util.Date

/**
 * Room 类型转换器 —— 对应原版把日期直接存成 `long` 毫秒的存储行为。
 *
 * 原版（com.clover.daysmatter）用 Realm 存 `RealmDateContentModel`，`dueDate` / `deletedAt`
 * 这类字段本身就是 `long` 毫秒时间戳，没有独立的时间类型。这里沿用同样的落库形态：
 * 实体里主路径字段仍然是 `Long`（[EventEntity.dueDate] 等），本类只负责
 * 「万一某个字段写成 `Calendar` / `Date`」时的双向映射，保证 DAO 层不需要关心类型。
 *
 * 两条硬约束：
 *  1. **读方向每次返回新实例**。`Calendar` 可变，若缓存并复用同一个实例，
 *     上层任何 `add()` / `setTimeInMillis()` 都会静默污染其它实体持有的日期
 *     （原版 Realm 每次 query 都返回新对象，所以没踩到这个坑，Room 必须自己保证）。
 *  2. **写方向容忍 null**。`deletedAt = null`（未删除）、`endDate = null`（非区间事件）
 *     在 [EventEntity] 里是合法状态，转换器不能把它们折成 `0L`。
 */
class Converters {

    /**
     * `Calendar` → `Long`（毫秒时间戳），null 原样透传。
     *
     * 对应原版 `OooO00o.getTimeInMillis()` 的写法。
     */
    @TypeConverter
    fun fromCalendar(value: Calendar?): Long? = value?.timeInMillis

    /**
     * `Long` → `Calendar`（毫秒时间戳），每次返回**全新**可变实例。
     *
     * 时区取 `Calendar.getInstance()` 的默认时区；需要跨时区显示时，
     * 由上层用 [EventEntity.timezoneName] + [EventEntity.timezoneOffset] 自行换算，
     * 与 [com.opendays.core.DateHelper] 的处理保持一致。
     */
    @TypeConverter
    fun toCalendar(value: Long?): Calendar? = value?.let { newCalendar(it) }

    /**
     * `Date` → `Long`（毫秒时间戳），null 原样透传。
     *
     * [com.opendays.core.DateHelper] 的入参有 `Date` 重载，这里给出对称的转换。
     */
    @TypeConverter
    fun fromDate(value: Date?): Long? = value?.time

    /** `Long` → `Date`，每次返回新实例（`Date` 同样可变）。 */
    @TypeConverter
    fun toDate(value: Long?): Date? = value?.let { Date(it) }

    /**
     * 构造一个独立可变实例。
     *
     * 故意不用 `Calendar.getInstance().clone()` 缓存池之类做法 ——
     * 宁可多一次分配，也不让两个实体共享同一个 `Calendar`。
     */
    private fun newCalendar(millis: Long): Calendar =
        Calendar.getInstance().apply { timeInMillis = millis }
}
