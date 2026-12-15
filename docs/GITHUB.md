# 上传到 GitHub（私人仓库）完整步骤

从零到「第一次成功构建 APK 并发布」的完整流程。跟着做，大约 20 分钟。

---

## 0. 准备

需要：

| 工具 | 用途 | 检查 |
|---|---|---|
| Git | 推送代码 | `git --version` |
| Android Studio | 打开工程、本地构建、拿签名 | 官网下载 |
| 一个 GitHub 账号 | 存代码 | — |

---

## 1. 生成签名文件（**最重要的一步，只做一次**）

覆盖安装能否成功、数据会不会丢，全看这个文件。

```powershell
# 在项目根目录（D:\01AI\02Hermes\啥都能干\日期app）执行
keytool -genkeypair -v `
  -keystore release.jks `
  -alias opendays `
  -keyalg RSA -keysize 2048 -validity 10000 `
  -storepass 你的密码 -keypass 你的密码 `
  -dname "CN=OpenDays, OU=Personal, O=Personal, L=City, ST=Province, C=CN"
```

> `keytool` 是 JDK 自带的。如果提示找不到，用 Android Studio 自带的 JDK：
> `"C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"`

**做完立刻做三件事：**

1. 把 `release.jks` 复制两份到别的地方（U 盘、网盘、密码管理器）
2. 记下三个东西：**keystore 密码、alias 名、key 密码**
3. 不要把这个文件提交到 Git（`.gitignore` 已经把它排除了）

**为什么不能丢：**

| 情况 | 后果 |
|---|---|
| keystore 丢了 | 以后再也发不出能覆盖安装的版本，用户想升级只能卸载重装 = **数据全丢** |
| 换了新的 keystore | 同上，系统会因为签名不一致拒绝安装 |
| 忘记密码 | 等同于丢失 |

---

## 2. 配置 local.properties

复制模板并填写：

```powershell
Copy-Item local.properties.example local.properties
notepad local.properties
```

至少要填这几行：

```properties
update.owner=你的GitHub用户名
update.repo=日期app的仓库名
update.token=
signing.storeFile=release.jks
signing.storePassword=你的密码
signing.keyAlias=opendays
signing.keyPassword=你的密码
```

`local.properties` 不会进仓库（已在 `.gitignore` 里），只存在于你本机。

---

## 3. 建 GitHub 私人仓库

1. 打开 https://github.com/new
2. **Repository name**：`opendays`（或你喜欢的名字，要和 `local.properties` 里的 `update.repo` 一致）
3. **Visibility**：选 **Private**
4. **不要**勾选 "Add a README file"、"Add .gitignore"、"Choose a license"（我们本地已有）
5. 点 **Create repository**

建完后页面上会给出仓库地址，形如：

```
https://github.com/你的用户名/opendays.git
```

---

## 4. 初始化本地仓库并推送

在项目根目录执行：

```powershell
cd "D:\01AI\02Hermes\啥都能干\日期app"

git init
git branch -M main

# 只添加该加的文件（.gitignore 会自动排除 build/、release.jks、local.properties）
git add .
git status          # ← 重要：确认列表里没有 release.jks / local.properties

git commit -m "初始版本 1.0.0"
```

**推之前先核对 `git status`**，确认这几类文件**没有**被加入：

- ❌ `release.jks`（签名密钥）
- ❌ `local.properties`（含密码和 Token）
- ❌ `build/`（构建产物）
- ❌ `*.apk`

如果出现了，说明 `.gitignore` 没生效，检查：

```powershell
git rm --cached release.jks      # 如果你已经 add 了
git check-ignore -v release.jks  # 验证被忽略
```

然后关联远程仓库并推送：

```powershell
git remote add origin https://github.com/你的用户名/opendays.git
git push -u origin main
```

### 密码怎么填

GitHub 从 2021 年起不再接受账号密码，推送时密码位置要填 **Personal Access Token**：

1. 打开 https://github.com/settings/tokens?type=beta
2. **Generate new token (fine-grained)**
3. **Repository access**：选 `Only select repositories` → 选你刚建的 `opendays`
4. **Permissions → Repository permissions → Contents**：设为 **Read and write**
5. 生成后**立刻复制**（只显示一次）

推送时：
- Username：你的 GitHub 用户名
- Password：粘贴这个 Token

Windows 可以用凭据管理器保存，下次不用再输：

```powershell
git config --global credential.helper manager
```

---

## 5. 配置 GitHub Actions 的签名 Secrets

CI 上构建 release APK 需要同样的签名文件。

**5.1 把 keystore 转成 base64**

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks")) | Set-Clipboard
```

**5.2 加到仓库 Secrets**

打开 `仓库 → Settings → Secrets and variables → Actions → New repository secret`，逐个添加：

| Name | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | 上一步复制的 base64 |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | `opendays` |
| `ANDROID_KEY_PASSWORD` | key 密码 |

---

## 6. 本地先跑一次构建（强烈建议）

不要直接依赖 CI，先确认本地能出包：

```powershell
cd "D:\01AI\02Hermes\啥都能干\日期app"
.\gradlew.bat :app:assembleRelease
```

产物在：

```
app\build\outputs\apk\release\app-release.apk
```

也可以直接装到手机上验证：

```powershell
adb install -r app\build\outputs\apk\release\app-release.apk
```

> 第一次跑会下载 Gradle 8.9 和依赖，需要几分钟。
> 如果 SDK 没配，Android Studio 打开工程会自动提示安装。

---

## 7. 发布第一个版本

推一个 tag 就会自动构建并发布 Release：

```powershell
git tag v1.0.0
git push origin v1.0.0
```

然后打开 `仓库 → Actions`，能看到 `Release APK` 工作流在跑。跑完后：

`仓库 → Releases` 里会出现 `v1.0.0`，附件是 `opendays-1.0.0.apk`。

**这个 Release 就是应用内更新的数据源。**

---

## 8. 验证应用内更新是否工作

1. 手机上装 `opendays-1.0.0.apk`
2. 回到电脑，改个版本号发 `v1.0.1`（见 [VERSIONING.md](VERSIONING.md)）
3. 手机上打开 App → 设置 → 检查更新
4. 应该看到「发现新版本 1.0.1」

**私有仓库注意**：默认 `update.token=` 是空的，私有仓库的 Release 无法被匿名读取。要么：

- 配一个只读 Token（见 [UPDATE.md](UPDATE.md) 方案 A），或
- 改用方案 B（公开清单仓库）

---

## 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| `git push` 报 403 | Token 权限不够 | 确认 Contents 是 Read **and write** |
| Actions 构建失败，提示找不到 keystore | Secrets 没配或名字写错 | 核对四个 Secret 名字完全一致 |
| 装新版本提示「应用未安装」 | 签名不一致 | 必须用同一个 `release.jks`；确认 CI 和本地用的是同一份 |
| 装上后数据没了 | 换了包名或卸载重装 | `applicationId` 不能改；覆盖安装不会清数据 |
| 应用内更新提示「未配置更新源」 | `local.properties` 的 owner/repo 没填 | 填好重新构建 |

---

## 仓库里什么东西会被公开

私有仓库的**代码**别人看不到，但如果你把 Release 设为公开，APK 本身可以被下载。

另外注意：**Token 会被编译进 APK**。即使仓库是私有的，拿到 APK 的人也能反编译取出 Token。所以：

- 只用 **fine-grained、只读 Contents** 的 Token
- 或者用方案 B（公开清单），根本不在 APK 里放 Token
