package com.opendays.update

import android.content.Context
import android.util.Log
import com.opendays.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * APK 下载器。
 *
 * 私有仓库的难点：`browser_download_url` 也需要鉴权，而且会 302 跳到
 * `objects.githubusercontent.com`（预签名 URL，不需要 Token）。
 *
 * 处理方式：
 *   1. 先请求 asset API（带 Token + Accept: application/octet-stream）
 *   2. 手动读 302 的 Location，**用不带 Token 的连接**再请求一次
 *      —— 避免把 Token 发到第三方域名
 */
object UpdateDownloader {

    private const val TAG = "UpdateDownloader"
    private const val BUFFER = 64 * 1024
    private const val TIMEOUT_MS = 30_000

    /** 下载目录：cacheDir/update（FileProvider 会暴露这个目录） */
    fun downloadDir(context: Context): File =
        File(context.cacheDir, "update").apply { mkdirs() }

    /**
     * 下载 APK。
     *
     * @param onProgress (已下载字节, 总字节)；总字节未知时为 0
     * @return 下载完成的文件
     * @throws IOException 网络或校验失败
     */
    suspend fun download(
        context: Context,
        info: UpdateCheck.Available,
        expectedSha256: String? = null,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val target = File(downloadDir(context), "opendays-${info.version}.apk")
        if (target.exists()) target.delete()

        val conn = openApkConnection(info)

        try {
            val code = conn.responseCode
            if (code != 200) {
                throw IOException("下载失败：HTTP $code")
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.apkSize

            var downloaded = 0L
            var lastReported = 0L

            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        // 每 256KB 回报一次，避免频繁刷 UI
                        if (downloaded - lastReported >= 256 * 1024 || downloaded == total) {
                            lastReported = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                }
            }

            // 大小校验（清单给了 size 就比）
            if (info.apkSize > 0 && target.length() != info.apkSize) {
                target.delete()
                throw IOException("文件大小不符：期望 ${info.apkSize}，实际 ${target.length()}")
            }

            // SHA-256 校验
            if (!expectedSha256.isNullOrBlank()) {
                val actual = sha256(target)
                if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                    target.delete()
                    throw IOException("SHA-256 校验失败，已删除下载的文件")
                }
            }

            onProgress(downloaded, downloaded)
            Log.i(TAG, "下载完成：${target.name} (${target.length()} bytes)")
            target
        } catch (e: Exception) {
            if (e !is IOException) target.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------------

    /**
     * 打开指向 APK 的连接。
     * 私有仓库走 asset API，公开地址直接下载。
     */
    private fun openApkConnection(info: UpdateCheck.Available): HttpURLConnection {
        val token = BuildConfig.UPDATE_TOKEN.ifBlank { null }
        val isPrivateApi = token != null && info.assetId != null

        if (isPrivateApi) {
            val apiUrl =
                "https://api.github.com/repos/${BuildConfig.UPDATE_OWNER}/${BuildConfig.UPDATE_REPO}" +
                        "/releases/assets/${info.assetId}"
            val first = UpdateSource.openConnection(apiUrl, token).apply {
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = first.responseCode
            if (code == 302 || code == 301 || code == 307 || code == 308) {
                val location = first.getHeaderField("Location")
                first.disconnect()
                if (location.isNullOrBlank()) throw IOException("重定向缺少 Location")
                // 预签名 URL 不需要 Token，这里显式不带，避免泄露到第三方域名
                return UpdateSource.openConnection(location, token = null, accept = "*/*")
            }
            // 没有重定向：说明直接返回了二进制，沿用这个连接
            return first
        }

        val url = info.apkUrl ?: throw IOException("缺少下载地址")
        return UpdateSource.openConnection(url, token = null, accept = "*/*")
    }

    /** 计算文件 SHA-256（十六进制小写） */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 清理历史下载，避免占满缓存 */
    fun cleanOld(context: Context, keep: File?) {
        val dir = downloadDir(context)
        dir.listFiles()?.forEach { f ->
            if (f != keep) runCatching { f.delete() }
        }
    }
}
