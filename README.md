# 倒数日 · 重写版（OpenDays）

从 `com.clover.daysmatter` 逆向出来的核心逻辑，重写成一个**无内购、无皮肤、无广告、无云同步**的干净 Android 应用。

原版包名 `com.clover.daysmatter`，versionName 3.9.8，123 MB，R8 全量混淆。逆向细节见 [ANALYSIS.md](ANALYSIS.md)，算法逐行对照见 [docs/ALGORITHM.md](docs/ALGORITHM.md)。

---

## 快速开始

```powershell
# 1. 配签名（只做一次，务必备份 release.jks）
keytool -genkeypair -v -keystore release.jks -alias opendays `
  -keyalg RSA -keysize 2048 -validity 10000

# 2. 配仓库信息
Copy-Item local.properties.example local.properties
notepad local.properties

# 3. 构建
.\gradlew.bat :app:assembleRelease
```

详细步骤：

| 文档 | 内容 |
|---|---|
| [docs/GITHUB.md](docs/GITHUB.md) | **上传到 GitHub 私人仓库**的完整步骤（含 Token、Secrets、CI） |
| [docs/UPDATE.md](docs/UPDATE.md) | 应用内更新原理、两种更新源、失败排查 |
| [docs/VERSIONING.md](docs/VERSIONING.md) | **每次发版改什么**、数据为什么不会丢、schema 迁移怎么写 |
| [docs/ALGORITHM.md](docs/ALGORITHM.md) | 逆向出的算法逐行对照 |

---

## 应用内更新

不用去 GitHub 下载，App 自己检查并安装。

```
启动 / 点「检查更新」
  → 读 GitHub Release（或公开的 latest.json）
  → 版本更新？→ 显示更新说明
  → 下载 APK（带进度）
  → 自动导出 JSON 备份
  → 拉起系统安装器 → 覆盖安装，数据保留
```

- 版本号比较用 `SemanticVersion`，只认数字段
- 自动检查有 **24 小时节流**，不打扰用户
- 私有仓库需要只读 Token；担心 Token 泄露就用**公开清单方案**（见 UPDATE.md 方案 B）

---

## 数据安全（更新不丢数据）

四道保险：

| # | 措施 | 位置 |
|---|---|---|
| 1 | 包名 + 签名固定，覆盖安装不清数据 | `applicationId` + `release.jks` |
| 2 | Room **显式迁移**，绝不用 `fallbackToDestructiveMigration` | `App.kt` + `data/Migrations.kt` |
| 3 | **安装新版前自动导出 JSON 备份**（保留 5 份） | `UpdateManager.backupBeforeUpdate` |
| 4 | 系统云备份 / 换机迁移规则 | `res/xml/backup_rules.xml` + `data_extraction_rules.xml` |

备份位置：`Android/data/com.opendays.countdown/files/backups/pre-update-*.json`

> 设置页 → 「更新前备份目录」可以直接看有多少份、叫什么名字。

---

## 做了什么

| | |
|---|---|
| **逆向** | jadx 1.5.7 解出 11,710 个 java 文件 + 完整资源 |
| **还原** | 数据模型 29 字段、重复算法、农历表、日期格式 23 种、状态机文案 |
| **验证** | 农历 24 项、重复推进 24 项，用已知节日日期做对照 |
| **重写** | Kotlin + Room + Material 3，去掉全部付费/外观/云/相机模块 |

## 保留的功能

- **事件 CRUD** — 增删改查、软删除、回收站（30 天后自动清理）
- **倒数 / 正数** — 未来倒数、过去正数、当天、累计（区间事件）
- **农历** — 农历日期事件、农历重复（1900–2099 完整表）
- **重复** — 每周 / 每月 / 每年 / 每 N 天，含大小月钳制、里程碑
- **区间事件** — 起止日期，`A ~ B` 展示，四阶段状态
- **精确时间** — 精确到时分秒 + 实时倒计时
- **置顶 / 分类** — 内置 5 个分类 + 自定义
- **日历月视图** — 42 格网格、农历小字、事件圆点、点日期看当天事件、重复事件标出全月所有发生日
- **日期计算器** — 两个日期差、日期推算
- **桌面小组件** — 4×2，自动刷新
- **提醒** — AlarmManager + 通知
- **备份** — JSON 导入导出
- **应用内更新** — 自动检查 GitHub Release、下载、安装；安装前自动备份
- **图标** — 自适应图标 + 圆形 + Android 13 主题图标 + API 23 的 PNG 回退

**事件数据完全离线**：全部存本机 Room 数据库，没有任何遥测或上报。
`INTERNET` 权限**只用于检查更新和下载新版本 APK**。

## 排除了什么（按需求）

| 模块 | 原版位置 | 原因 |
|---|---|---|
| 内购 / Pro | `h30`、`j10`、`x55`（Billing + isPro 闸门） | 用户指定排除 |
| 换皮肤 / 换颜色 | `EditColorActivity`、`EditBackgroundActivity`、`EditIconActivity`、`ColorConfig`、`MatterAppearanceConfig`、`Stage`、`Spec`、`Reverse` | 用户指定排除 |
| 图像滤镜 | `CLFilter*` + `libCLHaze.so` | 同上 |
| 相机 / 贴纸 / 视频导出 | `Cam*Activity`、`VideoExportActivity`、`TransCameraActivity` | 复杂且非核心 |
| 云同步 | `clover_cloud`、`cloudpage`、`libcldp.so` | 复杂，且双人场景不需要 |
| 穿戴设备 | `hmUtils`、Honor/Huawei SDK | 依赖厂商 SDK |
| 广告 | `AdModel` | — |
| 分享图 | `ShareImageActivity` | 依赖皮肤系统 |

## 目录

```
日期app/
├── ANALYSIS.md                  逆向分析报告（样本、结构、算法、取舍）
├── README.md                    本文件
├── CHANGELOG.md                 更新日志（发版时改这里）
├── local.properties.example     仓库信息与签名配置模板
├── .gitignore                   排除 keystore / local.properties / build
├── gradle.properties            AndroidX 开关、JVM 参数
├── gradlew / gradlew.bat        Gradle Wrapper（CI 和本地都用它）
├── .github/
│   └── workflows/release.yml    推 tag 自动构建 APK 并发 Release
├── docs/
│   ├── GITHUB.md                ★ 上传到 GitHub 私人仓库的完整步骤
│   ├── UPDATE.md                ★ 应用内更新原理与排查
│   ├── VERSIONING.md            ★ 发版规则与数据安全
│   └── ALGORITHM.md             算法逐行对照（原版 ↔ 重写）
├── tools/
│   ├── verify_lunar.py          农历表验证（24 项）
│   ├── verify_repeat.py         重复推进验证（24 项）
│   ├── verify_month_grid.py     日历网格验证（17 项）
│   ├── verify_occurrences.py    发生日枚举验证（17 项）
│   ├── verify_project.py        R 引用与资源一致性（308 条）
│   ├── verify_braces.py         括号配平（状态机版）
│   └── make_icons.py            生成图标 PNG
└── app/
    ├── build.gradle.kts         版本号在这里（appVersionCode / appVersionName）
    ├── proguard-rules.pro
    ├── schemas/                 Room schema 快照（迁移测试用，构建后生成）
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/com/opendays/
        │   │   ├── App.kt
        │   │   ├── core/                    ★ 核心算法（纯 Kotlin，无 Android 依赖）
        │   │   │   ├── DateHelper.kt        天数差 + 23 种格式 + 年月周拆分
        │   │   │   ├── FormatHelper.kt      今天/还有/已经/累计 状态机
        │   │   │   ├── RepeatResolver.kt    周/月/年/每N天 + 农历 + 大小月钳制
        │   │   │   ├── LunarCalendar.kt     1900–2099 农历表
        │   │   │   ├── MonthGrid.kt         日历 42 格
        │   │   │   ├── Occurrences.kt       重复事件在区间内的所有发生日
        │   │   │   └── DurationFormat.kt    Xd Xh Xm Xs
        │   │   ├── data/                    Room 实体 + DAO + 仓库 + 备份 + 迁移
        │   │   ├── update/                  ★ 应用内更新（检查/下载/安装/备份）
        │   │   ├── ui/                      Main / Edit / Detail / Calendar / Settings …
        │   │   ├── reminder/                AlarmManager + 通知
        │   │   └── widget/                  桌面小组件
        │   └── res/
        ├── test/                            JVM 单元测试（129 个 @Test）
        └── androidTest/                     数据库迁移测试
```

## 核心算法（最值得看的部分）

五个文件都在 `app/src/main/java/com/opendays/core/`，**纯 Kotlin，不依赖 Android**，可以直接 JVM 单测。

```kotlin
// 1. 天数差（必须先归零到 0 点）
DateHelper.daysBetween(calendarA, calendarB)

// 2. 状态机
val state = FormatHelper.resolveState(dueDate, endDate, hasEndDate)
FormatHelper.headline("生日", state)   // → "距离生日" / "今天是生日" / "生日已经"

// 3. 重复推进
val next = RepeatResolver.nextOccurrence(dueDate, RepeatType.MONTHLY, interval = 1, lunar = false)

// 4. 农历
val lunar = LunarCalendar.from(Calendar.getInstance())
lunar.fullText()    // "农历甲辰年正月初一"
lunar.ganZhi()      // "甲辰"

// 5. 时长
DurationFormat.format(90_061_000)   // "1d 1h 1m 1s"
```

## 验证

当前环境没有 Android SDK，**无法执行 `./gradlew test` 编译**。所以用三层替代验证：

```bash
# ① 农历（24 项：8 春节 + 4 中秋 + 3 端午 + 闰月识别 + 年度天数 + 边界）
python tools/verify_lunar.py        # → 全部通过

# ② 重复推进（24 项：大小月钳制、每周、每N天、里程碑、死循环防护）
python tools/verify_repeat.py       # → 全部通过

# ③ 工程一致性（229 条 R 引用 + layout 内引用 + 占位符校验）
python tools/verify_project.py      # → 229 条引用，0 问题
```

结果：

| 脚本 | 覆盖 | 结果 |
|---|---|---|
| `verify_lunar.py` | 农历表位布局、节日对照 | **24/24 PASS** |
| `verify_repeat.py` | 重复推进、大小月、里程碑 | **24/24 PASS** |
| `verify_project.py` | R 引用、资源存在性、占位符 | **229 条 / 0 问题** |

另外用 XML 解析器校验：**30 个 XML 文件全部合法**；Kotlin 括号配平 0 异常。

这三个脚本不是摆设——农历表的位布局初版理解错了 21 天，就是 `verify_lunar.py` 抓出来的（详见 [docs/ALGORITHM.md](docs/ALGORITHM.md) 第 6 节「关键修正」）。

`app/src/test/` 下另有 **5 个 JUnit 测试类 / 60+ 个用例**，在装了 Android SDK 的环境里跑 `./gradlew test` 即可。

## 启动图标

图标设计：**一张日历卡片，其中某一天被圈出来**——对应「倒数某个日子还剩几天」，不需要文字就能读懂。

| 资源 | 用途 |
|---|---|
| `drawable/ic_launcher_foreground.xml` | 自适应图标前景（矢量，含 1.12 倍缩放，占约 66% 宽度） |
| `drawable/ic_launcher_monochrome.xml` | Android 13 主题图标单色层（靠形状分层，不靠颜色） |
| `values/ic_launcher_background.xml` | 背景色 `#E0785F`（珊瑚） |
| `mipmap-anydpi-v26/ic_launcher{,_round}.xml` | 自适应图标（API 26+） |
| `mipmap-anydpi-v33/ic_launcher{,_round}.xml` | 加 monochrome（API 33+） |
| `mipmap-{m,h,x,xx,xxx}dpi/ic_launcher{,_round}.png` | PNG 回退（API 23–25），10 个文件 |

配色与 `colors.xml` 同源：珊瑚 `#E0785F` + 米白 `#FFF8F4` + 浅珊瑚 `#F6BBA9`。

预览图在 `docs/icon-preview/`（512px 方形/圆形 + 432px 前景层）。

重新生成 PNG：

```bash
python tools/make_icons.py
```

## 规模

| 项 | 数量 |
|---|---|
| Kotlin 源文件 | 48 个 / 7,580 行 |
| XML（layout / values / drawable / menu / xml） | 50 个 |
| 单元测试（`@Test`） | 129 个 |
| Python 验证脚本 | 7 个 |
| 图标 PNG | 13 个 |
| 合计 | 135 个文件 / 716 KB |

对比原版：**11,710 个混淆 java 文件 → 48 个可读 Kotlin 文件**。

## 验证脚本

```bash
python tools/verify_lunar.py        # 农历位布局 + 节日对照（24 项）
python tools/verify_repeat.py       # 重复推进 + 大小月钳制（24 项）
python tools/verify_month_grid.py   # 日历 42 格（17 项）
python tools/verify_occurrences.py  # 重复事件发生日枚举（17 项）
python tools/verify_project.py      # R 引用 + 资源存在性 + 占位符（308 条）
python tools/verify_braces.py       # 括号配平（状态机版，48 个文件）
python tools/make_icons.py          # 重新生成图标 PNG
```

当前全部通过。

## 构建

```bash
# 需要 JDK 17 + Android SDK 35
# 本地（Windows）
.\gradlew.bat :app:assembleRelease

# CI 上
./gradlew :app:assembleRelease
```

工程配置：

- `compileSdk 35` / `minSdk 23` / `targetSdk 35`
- AGP 8.7.3 + Gradle 8.9 + Kotlin 2.0.21 + KSP 2.0.21-1.0.28
- Room 2.6.1（`exportSchema = true`，schema 快照在 `app/schemas/`）
- 签名与仓库信息从 `local.properties` 注入，不进版本库

- Material 3 + ViewBinding
- `coreLibraryDesugaring` 已开（`java.time` 兼容 minSdk 23）

## 与原版的关键差异

| 方面 | 原版 | 重写 |
|---|---|---|
| 存储 | Realm（`librealm-jni.so` 8 MB） | Room（无原生库） |
| 体积 | 123 MB（7 ABI + 相机 + 滤镜 + 穿戴 SDK） | 预计 < 5 MB |
| 混淆 | R8 全量，类名 `a00`/`nv1` | 保留可读命名 |
| 内购 | 有 | 无 |
| 皮肤 | 有 | 无（固定 Material 3 主题） |
| 云同步 | 有（`clover_cloud` 341 类） | 无 |
| 广告 | 有 | 无 |
| 时长格式化 | `86400s` → `24h`（边界 bug） | `86400s` → `1d 0h 0m 0s`（已修） |

## 许可与来源

- 本工程是为学习与自用而重写的实现，**不含原版的任何二进制或资源文件**
- 数据模型字段名、算法思路来自对已安装应用的反编译分析（Android 应用的逆向分析用于互操作性研究）
- 农历数据表是公开的历法数据，不构成原创表达
- 同类开源项目参考：[LaoYinBai/Countdown-App](https://github.com/LaoYinBai/Countdown-App)、[ybhgl/Reminder](https://github.com/ybhgl/Reminder)、[jame581/Markd](https://github.com/jame581/Markd)
