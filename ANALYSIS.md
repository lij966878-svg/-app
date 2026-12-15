# 倒数日（com.clover.daysmatter）逆向分析报告

## 0. 样本

| 项 | 值 |
|---|---|
| 文件 | `C:\Users\Admin\Downloads\倒数日.apk.1` |
| 大小 | 129,097,788 字节（123 MB） |
| SHA-256 | `AD7728B5CE86AA79C850C0787B117384DE670E50C6950BB37F0FEECEA463A22B` |
| 包名 | `com.clover.daysmatter` |
| versionName / Code | `3.9.8` / `462` |
| minSdk / targetSdk | 23 / 36 |
| 结构 | 3 个 dex（`classes.dex` 7.6 MB、`classes2`、`classes3` 7.2 MB），7 个 ABI |
| 构建 | AGP 8.13.2 |
| 签名 SHA-256 | `6A:8F:3E:2A:CD:DC:6A:2E:26:85:2A:19:A6:2A:2F:9C:83:9A:A6:54:27:F5:8B:85:B4:A5:98:42:77:8E:9D:0D` |

**结论：这是一个商业应用，不是开源的。** 有 `com.android.vending.BILLING` 内购、`app.cloudstringers` 云服务、Honor/Huawei 穿戴 SDK。

### 混淆情况

R8 全量混淆，类名被压成 `a00`、`nv1`、`bx1` 这种。但**保留了 `models` 包的类名和字段名**（134 个文件），以及 jadx 的 `compiled from` 注释——这让核心数据结构可以完整还原。

关键线索：`/* JADX INFO: compiled from: DateHelper.java */` 这类注释保留了原文件名，直接标出了每个混淆类的真实职责。

## 1. 代码规模与分层

```
com.clover
├── daysmatter      6927 个类   ← 主程序
│   ├── models        134       ← 数据模型（未混淆，可读）
│   ├── p019ui        103       ← activity / views / widget / service / receiver
│   ├── videoexport    17
│   ├── hmUtils        13       ← 华为穿戴
│   ├── cloudpage       8
│   └── utils / wxapi
├── clover_cloud      341       ← 云同步 SDK
├── clover_app        124
├── cldb_android       63       ← 本地数据库 SDK（libcldb.so）
├── clover_common      11
├── clhaze              3       ← libCLHaze.so
└── dmtr_assets         1
```

原生库：`librealm-jni.so`（Realm 数据库）、`libsqlite3.so`、`libcldp.so`/`libcldb.so`（自家 DB）、`libCLHaze.so`（雾化/滤镜）、`libyuv-decoder.so`。

反编译结果：**11,710 个 java 文件**（jadx 报 200 个类反编译失败，属高混淆合成类的正常损耗）。

## 2. 数据模型（完整还原）

### 2.1 当前模型 `RealmDateContentModel`（Realm）

```
eventId           String   主键 UUID
name              String   事件名
categoryId        String   分类 ID
buildInCategoryId int      内置分类（生日/纪念日/考试…）
dueDate           long     目标日期（毫秒）
dueDateString     String   原始日期字符串（保留用户输入精度）
endDate           long     结束日期（区间事件）
endDateString     String
hasEndDate        boolean  是否区间事件
createAt          long
lastModified      long
deletedAt         long     软删除时间
inTrash           boolean  回收站
lunarCalendar     boolean  农历事件
alwaysOnTop       boolean  置顶
unStar            boolean  取消星标
repeatType        int      0=不重复 1=每周 2=每月 3=每年 4=每N天
interval          int      重复间隔（0 视为 1）
isPrecise         boolean  精确到时分秒
preciseTimeOffset long
includeDueDate    boolean  是否把当天算进天数
isAccurateDate    boolean
alarmRequestCode  int      闹钟请求码
alertList         List     提醒时间列表
timezoneName      String   时区名
timezoneOffset    int      时区偏移
albumCoverId      String   相册封面
status            int
isCloudData       boolean
```

### 2.2 旧模型 `DateContentModel`（ORMLite，已废弃）

标了 `@Deprecated`，字段是上面那套的早期版本：`eventId / categoryId / name / dueDate / endDate / hasEndDate / lunarCalendar / alwaysOnTop / repeatType / createAt / lastModified`。说明产品经历过 ORMLite → Realm 的迁移。

### 2.3 其他模型

- `RealmDateCateModel` / `DateCateModel` — 分类
- `HistoryModel` / `HistoryItem` — 操作历史（title、year、date）
- `PreciseTime(date, hour, minute, second)` — 精确时间
- `DataRepeat(textTitle, textSubTitle, value)` — 重复选项的 UI 数据
- `BackUpModel` — 备份
- `CustomRealmMigration` — 数据库版本迁移
- `AndroidWidget` / `Widget` / `WidgetInfo` — 桌面小组件配置
- `Config` / `ColorConfig` / `MatterAppearanceConfig` / `STAGE` / `Spec` / `Reverse` — **外观皮肤（本次排除）**
- `CLFilter*` — **图像滤镜（本次排除）**

## 3. 核心算法（重点，已完整还原）

### 3.1 `nv1` = DateHelper —— 日期工具

来源注释：`compiled from: DateHelper.java`

**天数差**（这是整个 App 最核心的一行）：

```java
public static long OooO00o(Calendar a, Calendar b) {
    // 双方都抹掉时分秒到 00:00:00
    a.set(HOUR_OF_DAY,0); a.set(MINUTE,0); a.set(SECOND,0); a.set(MILLISECOND,0);
    b.set(HOUR_OF_DAY,0); b.set(MINUTE,0); b.set(SECOND,0); b.set(MILLISECOND,0);
    return (a.getTimeInMillis() - b.getTimeInMillis()) / 86400000L;
}
```

要点：**先归零到当天 0 点再除 86400000**。直接相减会在跨夏令时/跨时区时算错一天。

**年月周拆分** `OooO0OO(context, start, end, hasEnd, isReverse)`：

用 `Period.between()` 求出 `年/月/天`，再分别拼三种表述：
1. `X年Y月Z天`
2. `X月Z天`（总月数 `period.toTotalMonths()`）
3. `X周Z天`（`ChronoUnit.WEEKS.between()`，余数 = 总天数 − 周数×7）

每项都用 `getQuantityString(R.plurals.number_of_*)` 做中英文单复数。空串用 `OooO0o0()` 去掉尾部不间断空格（`\u00A0`）。

**23 种日期显示格式** `OooO0Oo(context, cal, type, lunar)`：

| type | 格式 | type | 格式 |
|---|---|---|---|
| 0 | `yyyy-M-d` | 12 | `M月d日` |
| 1 | 公元/公元前 + 星期 | 13 | `yyyy-MM-dd` |
| 2 | 农历（`d84`）或 `yyyy-M-d 星期` | 14 | `yyyy 年 M 月` |
| 3 | `yyyy` | 15 | `MMM yyyy` |
| 4 | `MM` | 16 | `M月d日,yyyy` |
| 5 | `dd` | 17 | `MMM d,yyyy`（英文） |
| 6 | `yyyy.MM.dd HH:mm` | 18 | `yyyy.M.d` |
| 7 | `yyyy_MM_dd_HH:mm` | 19 | `yyyy年M月d日` |
| 8 | `yyyy.M.d 周X`（可叠农历） | 20 | `MMMM d, yyyy` |
| 9 | `MMM d` | 21 | `yyyy.M.d EEEE` |
| 10 | `MM･d` 或「农历月 ･ 日」 | 22 | `yyyy.M.d\nEEEE` |
| 11 | `MMMM d` | 23 | `yyyy.M.d EEE` |

星期数组来自 `R.array.day_in_week` / `day_in_week_short`，索引映射做了「Calendar.SUNDAY=1 → 数组第 6 位」的转换。

### 3.2 `ny2` = FormatHelper —— 文案组装

来源注释：`compiled from: FormatHelper.java`

```java
OooO00o(title, isToday, isOutOfDate, isOutOfEndDate, includeDueDate, ctx, isAnniversary):
    if (isToday)     return "今天是{title}" 或 "纪念日就是今天{title}"
    if (!isOutOfDate) return "距离{title}"        // 未来 → 倒数
    if (isOutOfEndDate) return "累计{title}"      // 已过结束日 → 累计
    return includeDueDate ? "{title}已包含当天" : "{title}已经"   // 已过 → 正数
```

**这是「倒数日」的核心状态机**：同一个事件，按今天与目标日期的关系，在 **今天 / 还有 / 累计 / 已经** 四种文案间切换。

`OooO0O0(cal, endCal, hasEnd, showRange, lunar, ctx)` 负责日期描述行：
- 非区间 → `结束于 yyyy-M-d` / `开始于 yyyy-M-d`
- 区间 → `A ~ B`

`OooO0o(context, title)` —— **中英文混排空格处理**：
```java
// 中文环境（CN/HK/TW）：中英混排时在 ASCII 字母两侧加空格
// 其他语言：前后各加一个空格
```
细节：只判断首尾字符是否 ASCII 字母，不是简单 `trim()`。

### 3.3 `bx1.Oooo00O` = 重复日期解析器（最有价值的算法）

入口：
```java
bx1.Oooo000(dueDate, repeatType, interval, lunar)
  → Oooo00O(today, dueCalendar, type, interval, extra=0, lunar)
```

完整逻辑（已还原到可重写程度）：

```java
Calendar Oooo00O(Calendar today, Calendar due, int type, int interval, int extra, boolean lunar) {
    Calendar cur = (Calendar) due.clone();
    if (type == 0 || interval < 0) return cur;          // 不重复

    int step = (interval == 0) ? 1 : interval;

    // —— 农历分支 ——
    if (lunar) {
        LunarDate L = new LunarDate(due);
        if (type == 2) {                                 // 农历每月
            while (daysBetween(L.toCalendar(), today) < 0)
                for (i = 0; i < step; i++) L.nextMonth();
            if (extra > 0) repeat(step*extra) L.nextMonth();
            return L.toCalendar();
        }
        if (type == 3) {                                 // 农历每年
            while (daysBetween(L.toCalendar(), today) < 0)
                for (i = 0; i < step; i++) L.nextYear();
            if (extra > 0) repeat(step*extra) L.nextYear();
            return L.toCalendar();
        }
    }

    // —— 公历分支 ——
    int dayOfMonth = due.get(DAY_OF_MONTH);
    int field = type == 1 ? WEEK_OF_YEAR(3)
              : type == 2 ? MONTH(2)
              : type == 3 ? YEAR(1)
              : type == 4 ? DAY_OF_YEAR(6)
              : -1;

    while (field != -1 && daysBetween(cur, today) < 0) {
        if (field == 6 && step == 1) { cur = now(); break; }   // 每 1 天 → 就是今天
        if (field == 3) {
            cur.add(DAY_OF_YEAR, step * 7);                    // 每周 = +7*step 天
        } else {
            cur.add(field, step);
            if (field == 2 || field == 1) {                    // 月/年：处理大小月
                if (dayOfMonth > 28)
                    cur.set(DAY_OF_MONTH, min(dayOfMonth, cur.getActualMaximum(DAY_OF_MONTH)));
            }
        }
    }
    if (extra > 0) {                                           // 里程碑额外推 N 期
        if (field == 3) { cur.add(DAY_OF_YEAR, step*7*extra); return cur; }
        cur.add(field, step * extra);
        if ((field == 2 || field == 1) && dayOfMonth > 28)
            cur.set(DAY_OF_MONTH, min(dayOfMonth, cur.getActualMaximum(DAY_OF_MONTH)));
    }
    return cur;
}
```

**三个必须保留的细节：**

1. **`type==4 && step==1` 走「就是今天」**，不是加 0 天——否则会死循环。
2. **大小月钳制**：原日期 `>28` 号时，`add(MONTH, n)` 后要 `set` 回 `min(原日, 当月最大日)`。否则 1 月 31 日 + 1 月 = 3 月 3 日（Java `Calendar` 的溢出行为）而不是 2 月 28 日。
3. **每周用 `DAY_OF_YEAR += step*7`**，不是 `WEEK_OF_YEAR += step`——后者跨年时会错。

### 3.4 `d84` = LunarCalendar —— 农历

来源注释：`compiled from: LunarCalendar.java`

自包含实现，不需要第三方库：

- 数据表 `OooO[]`：1900–2099 共 200 个整数，每年一个，编码闰月 + 12/13 个月的月大小
- `OooO(year)` → 闰月月份（`(table[y-1900] & 0xF00000) >> 20`，0 表示无闰月）
- `OooO0Oo(year, month, isLeap)` → 该月天数（29 或 30，查位）
- 干支：`"甲乙丙丁戊己庚辛壬癸"` + `"子丑寅卯辰巳午未申酉戌亥"`，`index = (year - 1864) % 10 / % 12`
- 月名：`正月…十月、冬月、腊月`；闰月加「闰」前缀
- 日名：`初一…初十、十一…二十、廿一…廿九`
- 闰月插入用「`month == leapMonth + 1` 时回退一次」的技巧，遍历 13 个月时自动跳过

算法：以 `1900-01-31` 为农历正月初一基准，算天数差后逐年逐月扣减。

### 3.5 `cb6` = TimeUtils —— 时长格式化

```java
// 输出 [+|-]Xd Xh Xm Xs，按需省略高位
formatDuration(millis):
    符号 = millis > 0 ? '+' : '-'
    d = 总秒 / 86400
    h = 余秒 / 3600
    m = 余秒 / 60
    s = 余秒
    // 从 d 开始拼，高位为 0 则跳过
```

细节：`if (iFloor > 86400)` 是**严格大于**而不是 `>=`，所以正好 86400 秒（1 天）会输出 `24h` 而不是 `1d 0h`。这是个已知的边界行为，重写时建议改成 `>=`。

## 4. 功能清单与本次取舍

### 保留（本次重写）

| 模块 | 说明 |
|---|---|
| 事件 CRUD | 增删改查、软删除、回收站 |
| 分类 | 内置分类（生日/纪念日/考试/倒数/正数）+ 自定义分类 |
| 倒数/正数 | 未来倒数、过去正数、当天、累计 |
| 农历 | 农历日期事件、农历重复 |
| 重复 | 每周 / 每月 / 每年 / 每 N 天，含大小月钳制 |
| 区间事件 | 起止日期，`A ~ B` 展示 |
| 精确时间 | 精确到时分秒 |
| 置顶 | alwaysOnTop |
| 桌面小组件 | 基础 2×1 / 4×2 |
| 日历视图 | 月视图标点 |
| 日期计算器 | 两个日期差、日期推算 |
| 提醒 | AlarmManager + 通知 |
| 备份/导入导出 | JSON |
| 多语言 | 中/英文案骨架 |

### 排除（用户指定）

| 模块 | 原因 |
|---|---|
| 内购 / Pro | `h30`、`j10`、`x55` 整套 Billing，以及所有 `isPro` 闸门 |
| 换皮肤 / 换颜色 | `EditColorActivity`、`EditBackgroundActivity`、`EditIconActivity`、`ColorConfig`、`MatterAppearanceConfig`、`Stage`、`Spec`、`Reverse` |
| 图像滤镜 | `CLFilter*` 系列 + `libCLHaze.so` |
| 相机 / 贴纸 / 视频导出 | `Cam*Activity`、`VideoExportActivity`、`TransCameraActivity` |
| 云同步 | `clover_cloud`、`cloudpage`、`libcldp.so` |
| 穿戴 | `hmUtils`、Honor/Huawei SDK |
| 广告 | `AdModel` |
| 分享图 | `ShareImageActivity` |

## 5. 与 GitHub 同类项目的对照

| 项目 | 语言 | 可借鉴 | 差距 |
|---|---|---|---|
| [LaoYinBai/Countdown-App](https://github.com/LaoYinBai/Countdown-App) | Kotlin | 农历、每年重复、置顶、左滑删/右滑置顶、多选批量、卡片背景、图片导出 | 无区间事件、无精确时间、无重复间隔 |
| [devallever/DayMatter](https://github.com/devallever/DayMatter) | Java | 事件管理、分类、日历计算器、提醒 | 老项目、无农历、UI 旧 |
| [ybhgl/Reminder](https://github.com/ybhgl/Reminder)（fork 自 lentikr） | Kotlin | Material 3、倒数+正数、农历节气、节假日同步、区间事件四阶段、日期计算器、回收站、手势锁 | 功能最全，可作 UI 参考 |
| [jame581/Markd](https://github.com/jame581/Markd) | Kotlin | 里程碑（100天/1000天）、分类、月历、导出加密备份 | 无农历 |
| [zhaomifan/countdown-app](https://github.com/zhaomifan/countdown-app) | Java | 极简参考 | 功能太少 |

**本项目的定位**：拿 `com.clover.daysmatter` 的真实算法（`bx1` 的重复解析、`nv1` 的归零天数差、`d84` 的农历表）+ `Reminder` 的 Material 3 UI 组织 + `Markd` 的里程碑模型，做一个**不带内购、不带皮肤**的干净版本。

## 6. 交付物

```
CountdownDays-rebuild/
├── ANALYSIS.md                  ← 本文件
├── README.md                    ← 构建与功能说明
├── app/
│   └── src/main/
│       ├── java/com/opendays/
│       │   ├── core/
│       │   │   ├── DateHelper.kt        归一化天数差 + 23 种格式
│       │   │   ├── FormatHelper.kt      今天/还有/已经/累计 状态机
│       │   │   ├── RepeatResolver.kt    周/月/年/每N天 + 农历 + 大小月钳制
│       │   │   ├── LunarCalendar.kt     1900–2099 农历表
│       │   │   └── DurationFormat.kt    Xd Xh Xm Xs
│       │   ├── data/                    Room 实体 + DAO + 仓库
│       │   ├── ui/                      Main / Edit / Detail / Settings
│       │   └── widget/                  桌面小组件
│       └── res/
└── docs/
    └── ALGORITHM.md            算法逐行对照（原版 ↔ 重写）
```

## 7. 复现命令

```bash
# 反编译（jadx 1.5.7 + JDK 21）
$env:JADX_CONFIG_DIR=".jadx-config"; $env:JADX_CACHE_DIR=".jadx-cache"
java -Xmx6g -cp jadx-1.5.7-all.jar jadx.cli.JadxCLI --deobf -j 6 --show-bad-code -d src 倒数日.apk
```

产物：`re/CountdownDays/src/`（11,710 个 java 文件 + 完整资源）。
