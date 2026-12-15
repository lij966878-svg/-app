# 发版规则与数据安全

这份文件回答两个问题：

1. **每次发新版要改哪些地方**
2. **怎么保证更新后用户数据一定还在**

---

## 一、数据为什么不会丢

覆盖安装（同一个包名 + 同一个签名）时，Android 只替换 APK 本身，`/data/data/com.opendays.countdown/` 下的数据库和文件**原样保留**。

但下面四种情况会丢数据，必须避开：

| 风险 | 会不会丢 | 怎么防 |
|---|---|---|
| 正常覆盖安装 | ❌ 不丢 | 保持包名 + 签名不变 |
| 包名（`applicationId`）改了 | ✅ 丢 | **永远不要改** |
| 签名换了 | ✅ 丢（被迫卸载重装） | 固定 `release.jks`，完整备份 |
| Room schema 变了但没写迁移 | ✅ 丢 | **不要用 `fallbackToDestructiveMigration`** |
| 用户手动卸载 | ✅ 丢 | 自动备份 + 云备份规则 |

### 四道保险

**① 签名固定**

`app/build.gradle.kts` 里 release 用 `local.properties` 指定的 `release.jks`。
这个文件一旦用于发布就不能换。

**② Room 显式迁移**

`App.kt` 里：

```kotlin
Room.databaseBuilder(...)
    .addMigrations(*Migrations.ALL)   // ← 有迁移才升级
    .addCallback(AppDatabase.CALLBACK)
    .build()
```

**没有** `.fallbackToDestructiveMigration()`。
如果 schema 变了却没写迁移，App 会直接崩（而不是静默删库）—— 崩了至少数据还在，能救。

**③ 更新前自动备份**

`UpdateManager.backupBeforeUpdate()` 在安装新版本前，把全部数据导出成 JSON：

```
Android/data/com.opendays.countdown/files/backups/
  pre-update-1.0.0-to-1.0.1-20261214-130500.json
```

只保留最近 5 份。这个目录在卸载后仍然保留，可以手动取回。

**④ 系统云备份**

`res/xml/backup_rules.xml` + `data_extraction_rules.xml` 已把数据库和偏好纳入
Google 云备份与换机迁移，重装后系统能自动恢复。

---

## 二、每次发版要改什么

### 必改（两行）

`app/build.gradle.kts` 顶部：

```kotlin
val appVersionCode = 2          // ← 必须比上一版大，整数
val appVersionName = "1.0.1"    // ← 用户看到的版本号
```

**`versionCode` 只能增不能减，也不能重复。** 这是 Android 判断「新旧」的唯一依据。

### 建议记一下

`CHANGELOG.md` 加一节：

```markdown
## 1.0.1 (2026-12-14)

- 修复：日历切换月份时农历显示错位
- 新增：设置页可查看更新前备份
```

这段内容会显示在更新弹窗里（来自 GitHub Release 的 body）。

---

## 三、发版完整流程

```powershell
cd "D:\01AI\02Hermes\啥都能干\日期app"

# 1. 改版本号
notepad app\build.gradle.kts        # 改 appVersionCode / appVersionName

# 2. 写更新说明
notepad CHANGELOG.md

# 3. 提交
git add .
git commit -m "release: v1.0.1"

# 4. 打 tag 并推送（会触发 CI 构建 + 发 Release）
git tag v1.0.1
git push origin main
git push origin v1.0.1
```

等 Actions 跑完，Release 就有了。手机上打开 App → 设置 → 检查更新即可。

> tag 名必须和 `appVersionName` 一致（`v1.0.1` ↔ `1.0.1`），
> 否则应用内更新会比错版本。

---

## 四、schema 变更时怎么加迁移

假设 v1.1.0 要给事件加一个「备注」字段。

**第一步**：改实体

```kotlin
// EventEntity.kt
@ColumnInfo(name = "note")
val note: String? = null,     // ← 必须可空或带默认值
```

**第二步**：版本号 +1

```kotlin
// AppDatabase.kt
@Database(entities = [...], version = 2, exportSchema = true)
```

**第三步**：写迁移

```kotlin
// Migrations.kt
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN note TEXT")
    }
}

val ALL: Array<Migration> = arrayOf(
    MIGRATION_1_2,
)
```

**第四步**：写迁移测试（`androidTest`）

```kotlin
@Test
fun migrate1To2() {
    // 用 MigrationTestHelper 建 v1 库、插一条数据、迁到 v2、断言数据还在
}
```

**第五步**：本地验证

```powershell
# 装旧版 → 建几条数据 → 装新版 → 检查数据是否都在
adb install -r app-release-1.0.0.apk
adb install -r app-release-1.1.0.apk
adb shell run-as com.opendays.countdown ls databases/
```

---

## 五、绝对不要做的事

| ❌ 不要 | 原因 |
|---|---|
| 用 `fallbackToDestructiveMigration()` | 一改 schema 就删库，用户数据全没 |
| 改 `applicationId` | 系统当成另一个 App，旧数据读不到 |
| 换 `release.jks` | 系统拒绝安装，用户被迫卸载 |
| 把 `versionCode` 改小或重复 | 安装时被拒，或应用内更新判断错误 |
| 在 `release` 里用 debug 签名发布 | 下次换正式签名时无法覆盖安装 |
| 让 `note` 这类新字段不可空且无默认值 | 已有行插入失败，迁移崩 |

---

## 六、出问题怎么救

### 情况 1：升级后 App 打不开（迁移崩了）

数据还在，别卸载。用 adb 取数据库：

```powershell
adb shell "run-as com.opendays.countdown cp databases/opendays.db /sdcard/opendays.db"
adb pull /sdcard/opendays.db
```

### 情况 2：用户已经升级了，想回退

**不能直接装旧版**（versionCode 更小会被拒）。要么：

- 发一个 `versionCode` 更大的修复版，或
- 让用户从备份恢复：设置 → 更新前备份目录 → 记下文件名 → 用文件管理器取出 JSON → 导入

### 情况 3：备份 JSON 怎么恢复

App 内「菜单 → 导入/导出 → 从文件导入」，选那个 `pre-update-*.json`。
导入按 `eventId` 去重，`lastModified` 更新的胜出，**不会重复也不会覆盖掉更新的数据**。
