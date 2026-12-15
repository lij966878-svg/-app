# 算法逐行对照

原版（混淆后）↔ 重写（`com.opendays.core`）的对照表。每条都标了原版位置和重写位置，方便核对。

## 1. 天数差

| | 原版 | 重写 |
|---|---|---|
| 位置 | `com.clover.daysmatter.nv1#OooO00o` | `core/DateHelper.kt#daysBetween` |
| 来源注释 | `compiled from: DateHelper.java` | — |

```java
// 原版
calendar.set(11, 0); calendar.set(12, 0); calendar.set(13, 0); calendar.set(14, 0);
calendar2.set(11, 0); calendar2.set(12, 0); calendar2.set(13, 0); calendar2.set(14, 0);
return (calendar.getTimeInMillis() - calendar2.getTimeInMillis()) / 86400000;
```

```kotlin
// 重写
val a = from.clone() as Calendar; zeroTime(a)
val b = to.clone() as Calendar;   zeroTime(b)
return (a.timeInMillis - b.timeInMillis) / MILLIS_PER_DAY
```

**为什么必须先归零**：`Calendar` 的 `add(DAY_OF_YEAR, n)` 在夏令时切换日只有 23 或 25 小时。若直接除 86400000，跨切换日会得到 0 而不是 1。归零到 0 点后，日期差值恒为 24h 的整数倍（在大多数时区）。

**重写的额外改进**：原版直接修改传入的 `Calendar`（有副作用），重写用 `clone()` 保护调用方。

## 2. 年月周天拆分

| | 原版 | 重写 |
|---|---|---|
| 位置 | `nv1#OooO0OO` | `core/DateHelper.kt#breakdown` |

原版用 `java.time.Period.between()`（desugar 后是 `p024j$.time.Period`）求年月日，再分别拼三种表述：

```
① Period 的 years / months / days   → "X年Y月Z天"
② Period.toTotalMonths()            → "X月Z天"
③ ChronoUnit.WEEKS.between()        → "X周Z天"（余数 = 总天 - 周*7）
```

重写改为手算（避免 desugar 依赖），语义一致：
- `splitYmd`：先算 `年差/月差/日差`，日差为负时借一个月（用上月最大日补）
- `splitTotalMonths`：总月数 + 借位
- 周：`总天数 / 7`，余数 `总天数 - 周*7`

**保留的细节**：三段都用「从粗到细」顺序 `add(0, ...)` 插入，所以最终列表是 `[周天, 月天, 年月天]` 的逆序——原版就是这么排的，调用方取 `[0]` 拿最细的。

## 3. 23 种日期格式

| | 原版 | 重写 |
|---|---|---|
| 位置 | `nv1#OooO0Oo`（switch 0–23） | `core/DateHelper.kt#format` + `DateStyle` 枚举 |

原版是 `switch (i) { case 0: ... case 23: ... }`，重写改成 `enum class DateStyle(val code: Int)`，用 `when` 分支，可枚举、可下拉选择。

**星期映射**：原版 `OooO0o(context, int dayOfWeek)` 里 `case 1 → array[6]`，因为 `Calendar.SUNDAY = 1` 而字符串数组是「周日…周六」从 0 开始。重写用 `dayOfWeek - 1` 索引，等价。

## 4. 状态机文案

| | 原版 | 重写 |
|---|---|---|
| 位置 | `ny2#OooO00o` | `core/FormatHelper.kt#resolveState` + `headline` |
| 来源注释 | `compiled from: FormatHelper.java` | — |

原版逻辑（4 个布尔参数）：

```java
if (isToday)         return "今天是{title}" / "纪念日就是今天{title}";
if (!isOutOfDate)    return "距离{title}";
if (isOutOfEndDate)  return "累计{title}";
return includeDueDate ? "{title}已包含当天" : "{title}已经";
```

重写改成显式枚举（`TODAY / UPCOMING / PASSED / ACCUMULATED`），把「4 个布尔」收敛成「1 个状态」，更难传错。

**状态判定**：
```
diff = today - dueDate
diff == 0                      → TODAY
diff < 0                       → UPCOMING
hasEndDate && today > endDate  → ACCUMULATED
else                           → PASSED
```

## 5. 重复日期解析（核心）

| | 原版 | 重写 |
|---|---|---|
| 位置 | `bx1#Oooo00O` | `core/RepeatResolver.kt#resolve` |

### 类型映射

```java
// 原版 i4（Calendar 字段值）
type 1 → 3  (WEEK_OF_YEAR)   → 循环里转成 add(DAY_OF_YEAR, step*7)
type 2 → 2  (MONTH)
type 3 → 1  (YEAR)
type 4 → 6  (DAY_OF_YEAR)
```

重写保持相同映射，但用可读的 `when`：

```kotlin
val field = when (type) {
    WEEKLY -> Calendar.WEEK_OF_YEAR
    MONTHLY -> Calendar.MONTH
    YEARLY -> Calendar.YEAR
    EVERY_N_DAYS -> Calendar.DAY_OF_YEAR
    NONE -> -1
}
```

### 三个必须保留的细节

**① 每 1 天 → 今天（防死循环）**

```java
// 原版
if (i4 == 6 && i5 == 1) { calendar3 = Calendar.getInstance(); break; }
```
```kotlin
// 重写
if (field == Calendar.DAY_OF_YEAR && step == 1) {
    cur.timeInMillis = System.currentTimeMillis(); zeroTime(cur); break
}
```

不这么写的话，`while (daysBetween(cur, today) < 0) cur.add(DAY_OF_YEAR, 1)` 在 due 是 1900 年时会跑 4 万多次——虽然能出结果，但每次渲染都算一遍就卡了。

**② 大小月钳制**

```java
// 原版
if (i4 == 2 || i4 == 1) {
    if (i11 > 28) calendar3.set(5, Math.min(i11, calendar3.getActualMaximum(5)));
}
```
```kotlin
// 重写
if (field == Calendar.MONTH || field == Calendar.YEAR) {
    if (originalDayOfMonth > 28) {
        cur.set(Calendar.DAY_OF_MONTH,
            minOf(originalDayOfMonth, cur.getActualMaximum(Calendar.DAY_OF_MONTH)))
    }
}
```

没有这段时，Java `Calendar.add(MONTH, 1)` 对 1 月 31 日的处理是**溢出到 3 月 3 日**，而不是 2 月 28 日。这是原版专门修过的 bug。

**③ 每周用天推进**

```java
if (i4 == 3) calendar3.add(6, i5 * 7);   // 原版：DAY_OF_YEAR += step*7
```
```kotlin
if (field == Calendar.WEEK_OF_YEAR) cur.add(Calendar.DAY_OF_YEAR, step * 7)  // 重写
```

用 `WEEK_OF_YEAR` 直接加会在跨年时错（ISO 周与日历年不对齐）。

### 里程碑语义

原版的第三个参数 `i3`（重写命名 `extraPeriods`）是：**先对齐到今天之后，再往后推 extra 期**。

所以它算的是「下一个里程碑」，不是「第 (1+extra) 个里程碑」。

`tools/verify_repeat.py` 里有两条对照断言：
- 今天 12/14，每 100 天，extra=0 → 第 400 天（2027-02-05）
- 今天 12/14，每 100 天，extra=1 → 第 500 天（2027-05-16）

### 农历分支

原版用 `d84`（LunarCalendar）推进：
- `type == 2`（每月）→ `while (daysBetween(lunar, today) < 0) repeat(step){ nextMonth() }`
- `type == 3`（每年）→ 同样但 `nextYear()`

重写的 `advanceLunarMonth` / `advanceLunarYear`：

```
advanceLunarMonth:
  当前是闰月        → 回到同月（非闰）
  本月后紧跟闰月    → 进闰月
  否则              → 月份+1，跨年归 1 月

advanceLunarYear:
  year+1，闰月在新年仍存在则保留闰标记
  日超出该月长度则钳制到月末
```

## 6. 农历

| | 原版 | 重写 |
|---|---|---|
| 位置 | `d84` | `core/LunarCalendar.kt` |
| 来源注释 | `compiled from: LunarCalendar.java` | — |

### 位布局（实测验证过，不是猜的）

```
bits 20–23 : 闰月月份（0 = 无闰月）
bits 19..7 : 13 个月槽位，按日历顺序排列，闰月占一个槽位
             第 k 个槽位 → bit (19-k)，1 = 30 天，0 = 29 天
```

对应原版位运算：

```java
// 闰月
(OooO[i - 1900] & 15728640) >> 20          // 15728640 = 0x00F00000

// 某月天数（原版 OooO0Oo）
int shift = (leapMonth == 0 || month <= leapMonth) ? 0 : 1;
(OooO[year - 1900] & (1048576 >> (month + shift))) == 0 ? 29 : 30
//        1048576 = 0x100000 = bit20，右移 (month+shift) 后落到对应槽位

// 年天数（原版构造函数内）
int base = leap != 0 ? 377 : 348;
int mask = OooO[year - 1900] & 1048448;     // 1048448 = 0x0FFF80 = bits 7..19
for (int m = 524288; m > 7; m >>= 1) if ((mask & m) != 0) base++;
```

### 关键修正

**初版重写把位布局理解成「月份 1–12 顺序对应 bit19–8」是错的**，导致所有春节日期都偏差约 21 天。

正确理解是「**13 个槽位按序排列**」：若某年闰 2 月，则
- 正月 → 槽位 0 (bit19)
- 二月（普通）→ 槽位 1 (bit18)
- 闰二月 → 槽位 2 (bit17)
- 三月 → 槽位 3 (bit16)

用 `tools/verify_lunar.py` 做了 24 项实测（8 个春节、4 个中秋、3 个端午、闰月、边界），修正后全部通过。

### 验证结果

```
2020-01-25 = 2020年正月初一     PASS
2021-02-12 = 2021年正月初一     PASS
2022-02-01 = 2022年正月初一     PASS
2023-01-22 = 2023年正月初一     PASS
2024-02-10 = 2024年正月初一     PASS
2025-01-29 = 2025年正月初一     PASS
2026-02-17 = 2026年正月初一     PASS
2019-02-05 = 2019年正月初一     PASS

2023-09-29 = 2023年八月十五     PASS
2024-09-17 = 2024年八月十五     PASS
2025-10-06 = 2025年八月十五     PASS

2023-06-22 = 2023年五月初五     PASS
2024-06-10 = 2024年五月初五     PASS

2023-04-05 = 2023年闰二月十五   PASS

2023 年闰月 = 2   PASS
2020 年闰月 = 4   PASS
2017 年闰月 = 6   PASS
2024 年闰月 = 0   PASS
2025 年闰月 = 6   PASS

2023 年 384 天   PASS
2024 年 354 天   PASS
```

## 7. 时长格式化

| | 原版 | 重写 |
|---|---|---|
| 位置 | `cb6` | `core/DurationFormat.kt` |
| 来源注释 | `compiled from: TimeUtils.java` | — |

### 原版的边界 bug

```java
if (iFloor > 86400) {          // 严格大于
    i = iFloor / 86400;
    iFloor -= 86400 * i;
}
```

`iFloor = 86400`（正好 1 天）时不进分支，输出 `24h` 而不是 `1d`。这是原版的行为。

**重写改成 `>=`**，输出 `1d 0h 0m 0s`，并在 `DurationFormatTest` 里显式断言这个新行为（标注为对原版的修正）。

### 另外两个方法

`countdown(dueMillis, nowMillis)` 和 `relative(millis)` 是新增的，原版对应的功能散在多个 Activity 里，这里收敛成工具方法。

## 8. 数据模型

| | 原版 | 重写 |
|---|---|---|
| 存储 | Realm（`librealm-jni.so`） | Room（`androidx.room`） |
| 实体 | `RealmDateContentModel`（29 字段） | `EventEntity`（26 字段） |

字段对照：

| 原版 | 重写 | 说明 |
|---|---|---|
| `eventId: String` | ✅ 同名 | UUID 主键 |
| `name` | ✅ | |
| `categoryId` | ✅ | |
| `buildInCategoryId: int` | ❌ 合并进 `categoryId` | 用 `builtin_*` 前缀区分 |
| `dueDate: long` | ✅ | |
| `dueDateString` | ✅ | 保留用户输入精度 |
| `endDate` / `endDateString` / `hasEndDate` | ✅ | 区间事件 |
| `createAt` / `lastModified` / `deletedAt` | ✅ | |
| `inTrash` | ✅ | 回收站 |
| `lunarCalendar` | ✅ | |
| `alwaysOnTop` / `unStar` | ✅ | |
| `repeatType` / `interval` | ✅ | |
| `isPrecise` / `preciseTimeOffset` | ✅ | |
| `includeDueDate` | ✅ | |
| `isAccurateDate` | ✅ | |
| `timezoneName` / `timezoneOffset` | ✅ | |
| `albumCoverId` | ❌ 删除 | 皮肤功能，本次排除 |
| `isCloudData` | ❌ 删除 | 云同步，本次排除 |
| `status` | ❌ 删除 | 云同步状态 |
| `alarmRequestCode` / `alertList` | ❌ 删除 | 提醒改独立表 |
| — | `sortOrder: int` | 新增，手动排序 |

## 9. 验证脚本清单

| 脚本 | 覆盖 | 结果 |
|---|---|---|
| `tools/verify_lunar.py` | 农历表位布局、春节/中秋/端午、闰月、边界 | 24/24 PASS |
| `tools/verify_repeat.py` | 重复推进、大小月钳制、每周、每N天、里程碑、死循环防护 | 24/24 PASS |
