package com.opendays.update

import android.content.Context
import android.util.Log
import com.opendays.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * APK 下载器。
 *
 * 下载策略（v1.0.10 加强）：
 *  1. 主线路直接下载；GitHub Release 附件失败时自动切换国内加速镜像（仍做 SHA-256 校验）；
 *  2. 网络中断（unexpected end of stream / connection reset 等）自动重试，
 *     并通过 `Range` 请求从已下载的字节继续，而不是从头重下；
 *  3. 每次重试都会核对 Content-Length / Content-Range 与事件给出的 SHA-256；
 *  4. 所有底层异常会转成中文提示，不再把 OkHttp 内部对象名直接抛给用户。
 *
 * 私有仓库仍支持 asset API + 手动读 302（不带 Token 请求预签名地址）。
 */
object UpdateDownloader {

    private const val TAG = "UpdateDownloader"
    private const val BUFFER = 64 * 1024
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val PRIMARY_ATTEMPTS = 3
    private const val MIRROR_ATTEMPTS = 1

    /** 下载目录：cacheDir/update（FileProvider 会暴露这个目录） */
    fun downloadDir(context: Context): File =
        File(context.cacheDir, "update").apply { mkdirs() }

    /**
     * 下载 APK。
     *
     * @param onProgress (已下载字节, 总字节)；总字节未知时为 0
     * @return 下载完成的文件（已通过大小与 SHA-256 校验）
     * @throws IOException 所有线路均失败或校验失败
     */
    suspend fun download(
        context: Context,
        info: UpdateCheck.Available,
        expectedSha256: String? = null,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val target = File(downloadDir(context), "opendays-${info.version}.apk")
        if (target.exists()) target.delete()

        val candidates = buildCandidates(info)
        if (candidates.isEmpty()) throw IOException("缺少下载地址")

        var lastError: Throwable? = null
        for ((index, url) in candidates.withIndex()) {
            val attempts = if (index == 0) PRIMARY_ATTEMPTS else MIRROR_ATTEMPTS
            for (attempt in 1..attempts) {
                try {
                    coroutineContext.ensureActive()
                    attemptDownload(url, target, info, onProgress)
                    verify(target, info, expectedSha256)
                    Log.i(
                        TAG,
                        "下载完成：${target.name} (${target.length()} bytes, 线路=${index + 1}, 第 $attempt 次)"
                    )
                    return@withContext target
                } catch (e: CancellationException) {
                    target.delete()
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "下载失败（线路 ${index + 1}, 第 $attempt/$attempts 次，$url）", e)
                    // 校验失败 / 文件损坏时必须丢弃重下；普通网络中断保留已下载部分用于续传
                    if (e is VerificationException) target.delete()
                    else if (e !is IOException) target.delete()
                    else if (target.exists() && target.length() == 0L) target.delete()
                    if (attempt < attempts) {
                        delay(500L * attempt)
                    }
                }
            }
        }

        target.delete()
        throw IOException(DownloadSources.describeFailure(lastError))
    }

    // ------------------------------------------------------------------

    private fun buildCandidates(info: UpdateCheck.Available): List<String> {
        val token = BuildConfig.UPDATE_TOKEN.ifBlank { null }
        val isPrivateApi = token != null && info.assetId != null
        if (isPrivateApi) {
            // 私有仓库走 asset API，由 openPrivateApiConnection 处理 302
            return listOf(PRIVATE_API_MARKER)
        }
        return DownloadSources.candidates(info.apkUrl)
    }

    private const val PRIVATE_API_MARKER = "private-asset-api"

    /**
     * 单次下载尝试：同一个 [target] 可能已有上次中断留下的字节。
     *  - 有残留字节时发送 `Range: bytes=N-`
     *  - 返回 206 则追加写入；返回 200 则覆盖重写
     */
    private suspend fun attemptDownload(
        url: String,
        target: File,
        info: UpdateCheck.Available,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ) {
        val existing = if (target.exists()) target.length() else 0L
        val conn = openConnection(url, info, existing)

        try {
            val code = conn.responseCode
            if (code == 416) {
                // 请求范围超出文件末尾：如果文件大小与期望一致，交给 verify；否则删掉重来
                val total = info.apkSize.takeIf { it > 0 } ?: 0L
                if (total > 0 && existing == total) {
                    onProgress(existing, total)
                    return
                }
                target.delete()
                throw IOException("断点续传位置无效（HTTP 416），已重新下载")
            }
            if (code != 200 && code != 206) {
                throw IOException("下载失败：HTTP $code")
            }

            val append = code == 206 && existing > 0
            val startOffset = if (append) existing else 0L
            if (!append && existing > 0) target.delete()

            val rangeTotal = DownloadSources.parseContentRangeTotal(conn.getHeaderField("Content-Range"))
            val contentLength = conn.contentLengthLong.takeIf { it > 0 } ?: 0L
            val total = rangeTotal?.takeIf { it > 0 }
                ?: (if (contentLength > 0) startOffset + contentLength else 0L)
                .takeIf { it > 0 }
                ?: info.apkSize.takeIf { it > 0 }
                ?: 0L

            // 续传开始前先同步一次进度，避免 UI 停在 0
            if (startOffset > 0) onProgress(startOffset, total)

            var downloaded = startOffset
            var lastReported = startOffset
            var truncated: IOException? = null

            conn.inputStream.use { input ->
                FileOutputStream(target, append).use { output ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = try {
                            input.read(buf)
                        } catch (e: IOException) {
                            truncated = e
                            -1
                        }
                        if (n < 0) break
                        if (n == 0) continue
                        output.write(buf, 0, n)
                        downloaded += n
                        if (downloaded - lastReported >= 256 * 1024 ||
                            (total > 0 && downloaded == total)
                        ) {
                            lastReported = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                }
            }

            if (truncated != null) {
                throw IOException(
                    "传输中断（已收到 $downloaded${if (total > 0) " / $total" else ""} 字节）",
                    truncated
                )
            }

            val expectedTotal = when {
                total > 0 -> total
                info.apkSize > 0 -> info.apkSize
                else -> 0L
            }
            if (expectedTotal > 0 && downloaded != expectedTotal) {
                throw IOException("传输中断（已收到 $downloaded / $expectedTotal 字节）")
            }
            onProgress(downloaded, if (expectedTotal > 0) expectedTotal else downloaded)
        } finally {
            conn.disconnect()
        }
    }

    private fun verify(target: File, info: UpdateCheck.Available, expectedSha256: String?) {
        if (!target.exists()) throw VerificationException("下载文件不存在")
        if (info.apkSize > 0 && target.length() != info.apkSize) {
            throw VerificationException(
                "文件大小不符：期望 ${info.apkSize}，实际 ${target.length()}"
            )
        }
        if (!expectedSha256.isNullOrBlank()) {
            val actual = sha256(target)
            if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                throw VerificationException("SHA-256 校验失败，已删除下载的文件")
            }
        }
    }

    private fun openConnection(
        url: String,
        info: UpdateCheck.Available,
        existing: Long
    ): HttpURLConnection {
        val token = BuildConfig.UPDATE_TOKEN.ifBlank { null }
        val isPrivateApi = token != null && info.assetId != null && url == PRIVATE_API_MARKER
        if (isPrivateApi) {
            return openPrivateApiConnection(info, token!!, existing)
        }
        val realUrl = url.takeIf { it != PRIVATE_API_MARKER && it.isNotBlank() }
            ?: info.apkUrl
            ?: throw IOException("缺少下载地址")
        return UpdateSource.openConnection(realUrl, token = null, accept = "*/*").apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Connection", "close")
            setRequestProperty("Cache-Control", "no-cache")
            if (existing > 0) {
                setRequestProperty("Range", "bytes=$existing-")
            }
        }
    }

    /** 私有仓库：先请求 asset API，手动跟随 302，再不带 Token 下载预签名地址 */
    private fun openPrivateApiConnection(
        info: UpdateCheck.Available,
        token: String,
        existing: Long
    ): HttpURLConnection {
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
            return UpdateSource.openConnection(location, token = null, accept = "*/*").apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "close")
                if (existing > 0) {
                    setRequestProperty("Range", "bytes=$existing-")
                }
            }
        }
        return first.apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Connection", "close")
            if (existing > 0) {
                setRequestProperty("Range", "bytes=$existing-")
            }
        }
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

    private class VerificationException(message: String) : IOException(message)
}
