package com.opendays.update

import android.util.Log
import com.google.gson.JsonParser
import com.opendays.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub Releases 更新源。
 *
 * 三种模式（按 availability 自动选择）：
 *
 * **模式 A：GitHub API 读 Release**
 *   GET https://api.github.com/repos/{owner}/{repo}/releases/latest
 *   未登录匿名也有严格限流（60 次/小时/IP），国内共享出口 IP 很容易 403。
 *   非 200 或限流时自动回退到模式 A2。
 *
 * **模式 A2：GitHub 公开网页读 Release（推荐/默认回退）**
 *   GET https://github.com/{owner}/{repo}/releases/latest （自动跳转 tag 页）
 *   GET https://github.com/{owner}/{repo}/releases/expanded_assets/{tag}
 *   不需要 Token、不受 API 限流影响；HTML 用 [GitHubHtmlParser] 解析。
 *
 * **模式 B：公开清单 latest.json**
 *   在 local.properties 配置 update.manifestUrl 时优先使用。
 *
 * 所有模式都会解析更新说明中的 versionCode 与 SHA-256 用于下载校验。
 */
object UpdateSource {

    private const val TAG = "UpdateSource"
    private const val API_BASE = "https://api.github.com"
    private const val WEB_BASE = "https://github.com"
    private const val TIMEOUT_MS = 15_000

    /** 当前配置是否可用 */
    fun isConfigured(): Boolean =
        BuildConfig.UPDATE_MANIFEST_URL.isNotBlank() ||
                (BuildConfig.UPDATE_OWNER.isNotBlank() && BuildConfig.UPDATE_REPO.isNotBlank())

    /** 用的是清单模式还是 Release 模式 */
    fun usesManifest(): Boolean = BuildConfig.UPDATE_MANIFEST_URL.isNotBlank()

    /** 检查更新。当前版本号一般传 [BuildConfig.VERSION_NAME] */
    suspend fun check(currentVersion: String = BuildConfig.VERSION_NAME): UpdateCheck =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) return@withContext UpdateCheck.NotConfigured
            try {
                if (usesManifest()) checkViaManifest(currentVersion)
                else checkViaReleaseWithFallback(currentVersion)
            } catch (e: IOException) {
                Log.w(TAG, "检查更新失败（网络）", e)
                UpdateCheck.Failed("网络连接失败：${e.message.orEmpty()}", retryable = true)
            } catch (e: Exception) {
                Log.w(TAG, "检查更新失败", e)
                UpdateCheck.Failed(e.message ?: "未知错误", retryable = true)
            }
        }

    // ------------------------------------------------------------------
    // 模式 B：公开清单
    // ------------------------------------------------------------------

    private fun checkViaManifest(currentVersion: String): UpdateCheck {
        val conn = openConnection(BuildConfig.UPDATE_MANIFEST_URL, token = null, accept = "*/*")
        try {
            if (conn.responseCode != 200) {
                return UpdateCheck.Failed("清单返回 HTTP ${conn.responseCode}")
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = JsonParser.parseString(text).asJsonObject

            val version = obj.get("version")?.asString ?: return UpdateCheck.Failed("清单缺少 version")
            if (!SemanticVersion.isNewer(version, currentVersion)) {
                return UpdateCheck.UpToDate(currentVersion)
            }

            val apkUrl = obj.get("apkUrl")?.asString
            if (apkUrl.isNullOrBlank()) return UpdateCheck.Failed("清单缺少 apkUrl")

            return UpdateCheck.Available(
                version = SemanticVersion.normalize(version),
                versionCode = obj.get("versionCode")?.asInt ?: 0,
                changelog = obj.get("changelog")?.asString.orEmpty(),
                apkUrl = apkUrl,
                assetId = null,
                apkSize = obj.get("size")?.asLong ?: 0L,
                mandatory = obj.get("mandatory")?.asBoolean ?: false,
                sha256 = obj.stringOrNull("sha256")
            )
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------------
    // 模式 A：仓库 Release（API 优先，失败自动回退网页）
    // ------------------------------------------------------------------

    private fun checkViaReleaseWithFallback(currentVersion: String): UpdateCheck {
        val api = runCatching { checkViaApi(currentVersion) }
            .getOrElse { e ->
                Log.w(TAG, "API 检查异常，回退网页", e)
                UpdateCheck.Failed("API 异常：${e.message.orEmpty()}")
            }
        // API 成功返回了可比较的结论 → 直接用
        if (api is UpdateCheck.Available || api is UpdateCheck.UpToDate) return api

        Log.i(TAG, "API 检查不可用（$api），尝试公开网页回退")
        val web = runCatching { checkViaHtml(currentVersion) }
            .getOrElse { e ->
                Log.w(TAG, "网页回退异常", e)
                UpdateCheck.Failed("网页检查异常：${e.message.orEmpty()}")
            }
        if (web is UpdateCheck.Available || web is UpdateCheck.UpToDate) return web

        // 两边都失败：给用户一个更容易理解的提示
        val apiReason = (api as? UpdateCheck.Failed)?.reason.orEmpty()
        val webReason = (web as? UpdateCheck.Failed)?.reason.orEmpty()
        val combined = buildString {
            if (apiReason.isNotBlank()) append("API：").append(apiReason)
            if (webReason.isNotBlank()) {
                if (isNotEmpty()) append("；")
                append("网页：").append(webReason)
            }
            if (isEmpty()) append("未知错误")
        }
        val rateLimited = apiReason.contains("403") || apiReason.contains("限流") ||
                apiReason.contains("Rate", ignoreCase = true)
        return UpdateCheck.Failed(
            reason = if (rateLimited) {
                "GitHub 接口暂时不可用（公共接口限流）。$combined"
            } else {
                combined
            },
            retryable = true
        )
    }

    private fun checkViaApi(currentVersion: String): UpdateCheck {
        val url = "$API_BASE/repos/${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}/releases/latest"
        val conn = openConnection(url, token = BuildConfig.UPDATE_TOKEN.ifBlank { null })
        try {
            val code = conn.responseCode
            if (code == 403 || code == 429) {
                val remaining = conn.getHeaderField("X-RateLimit-Remaining")
                val body = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                return UpdateCheck.Failed(
                    "GitHub API 限流或无权限（HTTP $code" +
                            (if (!remaining.isNullOrBlank()) "，剩余 $remaining" else "") +
                            (if (body.contains("rate limit", ignoreCase = true)) "，Rate limit" else "") +
                            "）"
                )
            }
            if (code == 404) {
                return UpdateCheck.Failed(
                    "无法读取更新源（仓库为私有，或 owner/repo 配置有误）"
                )
            }
            if (code == 401) {
                return UpdateCheck.Failed("Token 无效或无权限（HTTP 401）", retryable = false)
            }
            if (code != 200) {
                return UpdateCheck.Failed("GitHub 返回 HTTP $code")
            }

            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = JsonParser.parseString(text).asJsonObject

            val tag = obj.get("tag_name")?.asString.orEmpty()
            if (!SemanticVersion.isNewer(tag, currentVersion)) {
                return UpdateCheck.UpToDate(currentVersion)
            }

            val assets = obj.getAsJsonArray("assets")
            var apkUrl: String? = null
            var assetId: Long? = null
            var size = 0L
            var assetSha256: String? = null
            assets?.forEach { el ->
                val a = el.asJsonObject
                val name = a.get("name")?.asString.orEmpty()
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = a.get("browser_download_url")?.asString
                    assetId = a.get("id")?.asLong
                    size = a.get("size")?.asLong ?: 0L
                    assetSha256 = a.stringOrNull("digest")
                        ?.removePrefix("sha256:")
                        ?.takeIf { it.length == 64 }
                }
            }
            if (apkUrl == null && assetId == null) {
                return UpdateCheck.Failed("该 Release 没有上传 APK")
            }

            val body = obj.get("body")?.asString.orEmpty()
            val versionCode = GitHubHtmlParser.parseVersionCode(body) ?: 0
            val sha256 = assetSha256 ?: GitHubHtmlParser.parseSha256FromBody(body)

            return UpdateCheck.Available(
                version = SemanticVersion.normalize(tag),
                versionCode = versionCode,
                changelog = body,
                apkUrl = apkUrl,
                assetId = assetId,
                apkSize = size,
                mandatory = false,
                sha256 = sha256
            )
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 网页回退：
     *  1) releases/latest 会 302 到 /releases/tag/{tag}，HttpURLConnection 自动跟随
     *  2) 解析 tag 与 og:description（更新说明 + SHA-256）
     *  3) 请求 /releases/expanded_assets/{tag} 解析 APK 路径与 digest
     */
    private fun checkViaHtml(currentVersion: String): UpdateCheck {
        val latestUrl = "$WEB_BASE/${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}/releases/latest"
        val pageConn = openConnection(latestUrl, token = null, accept = "text/html,application/xhtml+xml")
        val html: String
        val finalUrl: String
        try {
            val code = pageConn.responseCode
            if (code == 404) {
                return UpdateCheck.Failed("仓库或 Release 不存在（HTTP 404）")
            }
            if (code != 200) {
                return UpdateCheck.Failed("GitHub 网页返回 HTTP $code")
            }
            finalUrl = pageConn.url.toString()
            html = pageConn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            pageConn.disconnect()
        }

        val tag = GitHubHtmlParser.parseTag(finalUrl, html)
            ?: return UpdateCheck.Failed("无法从发布页解析版本号")
        if (!SemanticVersion.isNewer(tag, currentVersion)) {
            return UpdateCheck.UpToDate(currentVersion)
        }

        val body = GitHubHtmlParser.parseBody(html)
        val assetsUrl = "$WEB_BASE/${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}/releases/expanded_assets/$tag"
        val assetsConn = openConnection(assetsUrl, token = null, accept = "text/html")
        val assetsHtml: String
        try {
            val code = assetsConn.responseCode
            if (code != 200) {
                return UpdateCheck.Failed("读取发布附件失败（HTTP $code）")
            }
            assetsHtml = assetsConn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            assetsConn.disconnect()
        }

        val asset = GitHubHtmlParser.parseApkAsset(assetsHtml)
            ?: return UpdateCheck.Failed("该 Release 没有上传 APK")

        val sha = asset.sha256 ?: GitHubHtmlParser.parseSha256FromBody(body)
        val versionCode = GitHubHtmlParser.parseVersionCode(body) ?: 0

        return UpdateCheck.Available(
            version = SemanticVersion.normalize(tag),
            versionCode = versionCode,
            changelog = body,
            apkUrl = asset.url,
            assetId = null,
            apkSize = 0L,
            mandatory = false,
            sha256 = sha
        )
    }

    // ------------------------------------------------------------------

    internal fun openConnection(
        url: String,
        token: String?,
        accept: String = "application/vnd.github+json"
    ): HttpURLConnection {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "OpenDays-Updater/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", accept)
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
        return conn
    }

    private fun com.google.gson.JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return el.asString.takeIf { it.isNotBlank() }
    }
}
