package com.opendays.update

import android.util.Log
import com.opendays.BuildConfig
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub Releases 更新源。
 *
 * 两种模式：
 *
 * **模式 A：直接读仓库的 Release（私有仓库）**
 *   GET https://api.github.com/repos/{owner}/{repo}/releases/latest
 *   需要 Authorization: Bearer <token>
 *
 * **模式 B：读公开清单 latest.json（不需要 Token）**
 *   清单格式：
 *   {
 *     "version": "1.0.2",
 *     "versionCode": 3,
 *     "apkUrl": "https://.../app-release.apk",
 *     "changelog": "修复了…",
 *     "mandatory": false,
 *     "sha256": "可选，填了就校验"
 *   }
 *
 * 为什么需要模式 B：Token 编译进 APK 后能被反编译取出。
 * 如果在意这一点，就把源码仓库设为私有、另开一个公开仓库只放 latest.json + APK。
 */
object UpdateSource {

    private const val TAG = "UpdateSource"
    private const val API_BASE = "https://api.github.com"
    private const val TIMEOUT_MS = 15_000

    /** 当前配置是否可用 */
    fun isConfigured(): Boolean =
        BuildConfig.UPDATE_MANIFEST_URL.isNotBlank() ||
                (BuildConfig.UPDATE_OWNER.isNotBlank() && BuildConfig.UPDATE_REPO.isNotBlank())

    /** 用的是清单模式还是 Release 模式 */
    fun usesManifest(): Boolean = BuildConfig.UPDATE_MANIFEST_URL.isNotBlank()

    /**
     * 检查更新。
     * @param currentVersion 当前版本号，一般传 [BuildConfig.VERSION_NAME]
     */
    suspend fun check(currentVersion: String = BuildConfig.VERSION_NAME): UpdateCheck =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) return@withContext UpdateCheck.NotConfigured
            try {
                if (usesManifest()) checkViaManifest(currentVersion)
                else checkViaRelease(currentVersion)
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
        val conn = openConnection(BuildConfig.UPDATE_MANIFEST_URL, token = null)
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
    // 模式 A：仓库 Release
    // ------------------------------------------------------------------

    private fun checkViaRelease(currentVersion: String): UpdateCheck {
        val url = "$API_BASE/repos/${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}/releases/latest"
        val conn = openConnection(url, token = BuildConfig.UPDATE_TOKEN.ifBlank { null })
        try {
            val code = conn.responseCode
            if (code == 404) {
                return UpdateCheck.Failed(
                    "无法读取更新源（仓库为私有，或 owner/repo 配置有误）。" +
                            "需要应用内更新时，可把仓库设为公开，或改用公开清单地址。"
                )
            }
            if (code == 401 || code == 403) {
                return UpdateCheck.Failed("Token 无效或无权限（HTTP $code）", retryable = false)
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

            // 找 .apk 资产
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
            val sha256 = assetSha256 ?: Regex(
                """SHA-256\*{0,2}\s*[:：]\s*`?([a-fA-F0-9]{64})`?"""
            ).find(body)?.groupValues?.getOrNull(1)

            return UpdateCheck.Available(
                version = SemanticVersion.normalize(tag),
                versionCode = 0,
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

    // ------------------------------------------------------------------

    internal fun openConnection(url: String, token: String?): HttpURLConnection {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "OpenDays-Updater/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/vnd.github+json")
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
