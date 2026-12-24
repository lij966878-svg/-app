# 应用内更新

目标：**用户不用去 GitHub 下载，App 自己检查、自己下载、自己拉起安装器。**

---

## 一、整体流程

```
启动 App / 点「检查更新」
   ↓
GET GitHub Release（或 latest.json）
   ↓
比较版本号（SemanticVersion）
   ↓ 有新版本
Snackbar 提示 / 弹窗显示更新说明
   ↓ 用户点「下载并安装」
下载 APK 到 cacheDir/update/
   ↓ 下载完成
① 自动导出 JSON 备份（防意外）
② FileProvider 生成 content:// URI
③ Intent.ACTION_VIEW 拉起系统安装器
   ↓
系统覆盖安装 → 数据保留
```

---

## 二、两种更新源（选一个）

### 方案 A：直接读公开仓库的 Release（当前默认）

公开仓库无需 Token：

1. 先尝试 `api.github.com/repos/{owner}/{repo}/releases/latest`
2. 未登录 API 容易被共享出口 IP 限流（HTTP 403/429），失败时自动回退到
   `https://github.com/{owner}/{repo}/releases/latest` 网页与
   `releases/expanded_assets/{tag}` 片段，解析版本号、更新说明、APK 链接与 SHA-256
3. 两条路都失败才会提示检查失败

### 方案 A+：私有仓库的 Release（需要 Token）

`local.properties`：

```properties
update.owner=你的用户名
update.repo=opendays
update.token=github_pat_xxxxxxxx      # 只读 Token
```

- **优点**：只需要一个仓库，发 Release 就自动生效
- **缺点**：Token 编译进 APK，能被反编译取出

**Token 怎么建**（务必用 fine-grained）：

1. https://github.com/settings/tokens?type=beta
2. Repository access → 只勾这一个仓库
3. Permissions → Contents → **Read-only**
4. 其他权限一律不勾

即使 Token 泄露，最坏结果也只是别人能读这个仓库的 Release，不能改代码。

### 方案 B：公开清单（**推荐**，不需要 Token）

源码仓库保持私有，另开一个**公开**仓库只放 `latest.json` 和 APK。

`local.properties`：

```properties
update.owner=你的用户名
update.repo=你的私有仓库名
update.manifestUrl=https://raw.githubusercontent.com/你的用户名/更新仓库/main/latest.json
```

`latest.json` 格式：

```json
{
  "version": "1.0.1",
  "versionCode": 2,
  "apkUrl": "https://github.com/你的用户名/更新仓库/releases/download/v1.0.1/opendays-1.0.1.apk",
  "size": 5242880,
  "changelog": "修复了日历农历显示\n新增了备份目录查看",
  "mandatory": false
}
```

- **优点**：APK 里没有任何密钥，最安全
- **缺点**：发版时要多改一个文件

> 本文档默认按方案 A 描述，方案 B 只是把「取数据的地方」换掉了，后面流程完全一致。

---

## 三、代码结构

| 文件 | 职责 |
|---|---|
| `update/UpdateCheck.kt` | 结果模型 + 版本号语义比较 |
| `update/UpdateSource.kt` | 两种模式的网络请求与 JSON 解析 |
| `update/UpdateDownloader.kt` | 下载 APK（并发测速选线、4 连接分段并行、断点续传、自动重试、镜像回退、私有仓库 302 处理、SHA-256 校验） |
| `update/DownloadSources.kt` | 下载线路候选、分段规划、Content-Range 解析、错误文案转换 |
| `update/GitHubHtmlParser.kt` | 公开 Release 网页解析 |
| `update/ApkInstaller.kt` | FileProvider + 安装 Intent + 未知来源权限 |
| `update/UpdateManager.kt` | 节流、「跳过此版本」、**安装前备份** |
| `ui/UpdateSheet.kt` | 弹窗 UI（检查 → 下载进度 → 安装） |

### 私有仓库下载的关键细节

### 下载加速（v1.0.28）

国内网络单连接访问 GitHub Release 附件常被限速（几十 KB/s），3MB 的包要几分钟。现在的流程：

1. `probeAll`：对主线路和每个镜像并发发 `Range: bytes=0-65535` 的探测请求（6s 超时），
   同时记录「读取 64KB 耗时、是否返回 206、Content-Range 里的文件总大小、重定向后的最终地址」；
2. `parallelDownload`：若最快线路支持 Range 且文件 ≥ 512KB，按 256KB 分段（`DownloadSources.planRanges`），
   用 4 条连接的线程池并行下载各段到 `cacheDir/update/.update-work-<name>/seg-N.part`，
   每段最多重试 3 次并轮换备用线路，进度通过原子计数汇总（约 120ms 节流回调一次）；
3. 全部段完成后按序合并到目标文件，校验长度与 SHA-256；失败自动回退旧版单连接逻辑。

> 分段下载不做跨会话断点续传（重启从 0 开始，但 4 连接并行本身已经很快）；旧版单连接的 `Range` 续传逻辑保留在回退路径里。

`browser_download_url` 对私有仓库也需要鉴权，而且会 302 跳到
`objects.githubusercontent.com`（预签名 URL，不需要 Token）。

实现里做了两件事：

1. 走 asset API：`/repos/{owner}/{repo}/releases/assets/{id}`，带 `Accept: application/octet-stream`
2. **手动处理 302**：读 `Location` 后用一个**不带 Token** 的新连接去下载
   —— 避免把 Token 发到第三方域名

---

## 四、版本号怎么比

`SemanticVersion` 把 `v1.2.3` / `1.2.3` / `1.2.3-beta` 统一解析成 `[1,2,3]`，
逐段比较，**只认数字部分**。

```kotlin
SemanticVersion.isNewer("1.0.1", "1.0.0")   // true
SemanticVersion.isNewer("v1.0.0", "1.0.0")  // false（前缀 v 会被忽略）
SemanticVersion.isNewer("1.0", "1.0.0")     // false（补齐成 1.0.0）
SemanticVersion.isNewer("乱写", "1.0.0")     // false（解析失败 → 不提示更新）
```

所以**发布时 tag 必须写成 `v1.0.1` 这种规范格式**。

---

## 五、自动检查的节流

- 每次冷启动检查一次，但**同一台设备 24 小时内只自动查一次**（`UpdateManager.shouldAutoCheck`）
- 自动检查发现新版本时，只在底部弹一条 Snackbar，**不打断用户**
- 用户点「以后再说」不会记住；要彻底不提示某个版本，用 `UpdateManager.skipVersion()`

手动检查（设置 → 检查更新）不受节流限制。

---

## 六、安装权限

Android 8.0+ 安装未知来源应用需要用户授权。

流程：

1. 用户点「立即安装」
2. `ApkInstaller.needsUnknownSourcePermission()` 返回 true
3. App 提示「需要先允许安装未知应用」并跳到系统设置页
4. 用户打开开关，返回 App 再点安装

Manifest 里已声明：

```xml
<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
```

---

## 七、更新失败了怎么办

| 现象 | 原因 | 解决 |
|---|---|---|
| 「未配置更新源」 | `local.properties` 没填 owner/repo | 填好重新构建 |
| 「仓库或 Release 不存在」 | owner/repo 写错，或私有仓库没配 Token | 核对 `update.repo` |
| 「Token 无效或无权限」 | Token 过期 / 权限不足 | 重新生成，Contents 只读 |
| 「该 Release 没有上传 APK」 | 只发了 tag 没挂附件 | 检查 Actions 是否成功上传 |
| 「下载失败：HTTP 403」 | 方案 A 但 Token 为空 | 配 Token 或改方案 B |
| 「SHA-256 校验失败」 | 下载被截断/篡改 | 重试；持续失败则手动下载 |
| 安装时提示「应用未安装」 | **签名不一致** | 确认 CI 与本地用的是同一个 `release.jks` |
| 安装后数据没了 | 包名变了或走了卸载重装 | `applicationId` 不可改；见 [VERSIONING.md](VERSIONING.md) |

---

## 八、安全提醒

1. **Token 在 APK 里**，能被反编译取出。在意就用方案 B。
2. **只读权限**，绝不给写权限。
3. **不在公共仓库里放 Token**。
4. **SHA-256 校验**建议填上（`latest.json` 的 `sha256` 字段），防止下载被中间人替换。
   `UpdateDownloader.download()` 已支持 `expectedSha256` 参数。
