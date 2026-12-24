package com.opendays.update

import android.content.Context
import android.util.Log
import com.opendays.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * APK 下载器（v1.0.28 并行加速版）。
 *
 * 旧版只有一条 TCP 连接顺序下载：国内访问 GitHub Release 附件（或镜像）时单连接经常只有
 * 几十 KB/s，3MB 的安装包要等好几分钟；主线路慢但不报错时还不会切镜像。
 *
 * 新策略：
 *  1. **并发测速选线**：对主线路和所有镜像同时发一个小 Range 探测请求（64KB，6 秒超时），
 *     按首包耗时挑出最快的线路——哪条快走哪条，不再「主线路死等」。
 *  2. **多连接分段并行下载**：文件按 256KB 切段，用 4 条连接同时下载各段（每段独立落盘临时
 *     文件），最后顺序合并。单连接被限速时总速度约可提升数倍；哪一段失败会自动换线重试该段。
 *  3. **兼容回退**：服务器不支持 Range、文件太小、探测全失败等情况下，自动回退旧版的
 *     单连接下载（带断点续传与重试），行为不变。
 *  4. 无论走哪条路，下载完成都做大小 + SHA-256 校验，校验不过不会安装。
 *
 * 私有仓库（配置了 Token 且 assetId 非空）仍走旧版 asset API 单连接逻辑。
 */
object UpdateDownloader {

    private const val TAG = "UpdateDownloader"
    private const val BUFFER = 64 * 1024
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val PRIMARY_ATTEMPTS = 3
    private const val MIRROR_ATTEMPTS = 1

    // ---- 并行加速参数 ----
    /** 探测请求超时（连接 + 读） */
    private const val PROBE_TIMEOUT_MS = 6_000
    /** 探测请求读取的字节数（测速用） */
    private const val PROBE_BYTES = 64 * 1024
    private const val SEGMENT_CONNECT_TIMEOUT_MS = 10_000
    private const val SEGMENT_READ_TIMEOUT_MS = 20_000
    /** 同时下载的分段数（连接数） */
    private const val MAX_CONNECTIONS = 4
    /** 每段最多尝试次数（第一次用最快线路，之后换备用线路） */
    private const val SEGMENT_ATTEMPTS = 3
    private const val MAX_REDIRECTS = 5
    /** 进度回调节流：约每 120ms 一次，避免刷爆 UI 线程 */
    private const val PROGRESS_INTERVAL_NS = 120_000_000L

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
        val candidates = buildCandidates(info)
        if (candidates.isEmpty()) throw IOException("缺少下载地址")
        downloadWithCandidates(candidates, target, info, expectedSha256, onProgress)
    }

    /**
     * 核心下载入口（独立出来便于单元测试：不依赖 Android Context，只依赖目标文件路径和候选线路）。
     *
     * @param candidates 候选下载地址（第一项为主线路，其余为镜像）；私有仓库传 [PRIVATE_API_MARKER]
     * @param target 最终 APK 落盘位置
     */
    internal suspend fun downloadWithCandidates(
        candidates: List<String>,
        target: File,
        info: UpdateCheck.Available,
        expectedSha256: String? = null,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) throw IOException("缺少下载地址")
        target.parentFile?.mkdirs()
        if (target.exists()) target.delete()

        // 私有仓库：保持旧版 asset API + 单连接逻辑
        if (candidates.singleOrNull() == PRIVATE_API_MARKER) {
            return@withContext legacyDownload(candidates, target, info, expectedSha256, onProgress)
        }

        // 1) 并发探测各线路：速度、是否支持 Range、文件总大小、重定向后的真实地址
        val probes = probeAll(candidates)
        val rangeSources = probes.filter { it.supportsRange && it.total > 0L }.sortedBy { it.elapsedMs }
        val total = rangeSources.firstOrNull()?.total
            ?: probes.firstOrNull { it.total > 0L }?.total
            ?: info.apkSize
        logI(
            "线路探测：" + probes.joinToString { "${it.candidate.take(48)} → 耗时${it.elapsedMs}ms, 共${it.total}B, Range=${it.supportsRange}" }
        )

        // 2) 满足条件就走并行分段下载
        val useParallel = rangeSources.isNotEmpty() && total >= DownloadSources.MIN_PARALLEL_BYTES
        if (useParallel) {
            try {
                parallelDownload(target, rangeSources, total, onProgress)
                verify(target, info, expectedSha256)
                logI("下载完成（并行 ${MAX_CONNECTIONS} 连接）：${target.name} (${target.length()} bytes)")
                return@withContext target
            } catch (e: CancellationException) {
                target.delete()
                throw e
            } catch (e: Exception) {
                logW("并行下载失败，回退单连接", e)
                target.delete()
            }
        }

        // 3) 回退：单连接下载（探测成功的线路优先，失败过的线路也保留机会）
        val ordered = LinkedHashSet<String>()
        probes.sortedBy { it.elapsedMs }.forEach { ordered.add(it.candidate) }
        ordered.addAll(candidates)
        legacyDownload(ordered.toList(), target, info, expectedSha256, onProgress)
    }

    // ------------------------------------------------------------------
    // 线路探测
    // ------------------------------------------------------------------

    private data class ProbeResult(
        /** 候选地址（原始） */
        val candidate: String,
        /** 跟随重定向后的真实下载地址 */
        val finalUrl: String,
        /** 文件总字节数；未知为 0 */
        val total: Long,
        /** 是否支持 Range 分段 */
        val supportsRange: Boolean,
        /** 读取 64KB 探测数据耗时（毫秒），越小越快 */
        val elapsedMs: Long
    )

    /** 并发探测所有候选线路，只返回可用的（按耗时从快到慢） */
    private suspend fun probeAll(candidates: List<String>): List<ProbeResult> = coroutineScope {
        val results = candidates.map { url ->
            // 每条线路探测 64KB，超时 6 秒；失败不影响其它线路
            async(Dispatchers.IO) { runCatching { probe(url) }.getOrNull() }
        }.awaitAll().filterNotNull()
        results.sortedBy { it.elapsedMs }
    }

    private fun probe(url: String): ProbeResult? {
        val conn = openRangeConnection(url, 0L, (PROBE_BYTES - 1).toLong(), PROBE_TIMEOUT_MS, PROBE_TIMEOUT_MS)
        try {
            val code = conn.responseCode
            if (code != 200 && code != 206) return null
            val supportsRange = code == 206
            val total = DownloadSources.parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                ?: conn.contentLengthLong.takeIf { code == 200 && it > 0L }
                ?: 0L
            val finalUrl = conn.url.toString()
            val startedNs = System.nanoTime()
            var received = 0L
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                var remaining = PROBE_BYTES.toLong()
                while (remaining > 0L) {
                    val n = input.read(buf, 0, minOf(remaining, buf.size.toLong()).toInt())
                    if (n < 0) break
                    received += n
                    remaining -= n
                }
            }
            if (received <= 0L) return null
            val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
            return ProbeResult(url, finalUrl, total, supportsRange, elapsedMs)
        } catch (e: Exception) {
            logW("探测线路失败：$url", e)
            return null
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 打开一个带 Range 的连接，并手动跟随 3xx 重定向（每次重定向都带上同一个 Range）。
     *
     * 为什么手动跟随：GitHub Release 的下载地址会 302 到 release-assets.githubusercontent.com，
     * 手动跟随可以拿到最终地址复用给所有分段连接，也避免部分实现重定向时弄丢 Range 头。
     */
    private fun openRangeConnection(
        url: String,
        start: Long,
        endInclusive: Long,
        connectTimeout: Int,
        readTimeout: Int
    ): HttpURLConnection {
        var current = url
        var hops = 0
        while (true) {
            val conn = UpdateSource.openConnection(current, token = null, accept = "*/*").apply {
                instanceFollowRedirects = false
                this.connectTimeout = connectTimeout
                this.readTimeout = readTimeout
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Range", "bytes=$start-$endInclusive")
            }
            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            if (code in 300..399 && code != 304) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IOException("重定向缺少 Location（HTTP $code）")
                if (++hops > MAX_REDIRECTS) throw IOException("重定向次数过多")
                current = resolveLocation(current, location)
                continue
            }
            return conn
        }
    }

    private fun resolveLocation(baseUrl: String, location: String): String =
        runCatching { URL(URL(baseUrl), location).toString() }.getOrElse { location }

    // ------------------------------------------------------------------
    // 并行分段下载
    // ------------------------------------------------------------------

    /**
     * 把 [total] 字节切成 [DownloadSources.DEFAULT_CHUNK_BYTES] 的段，用最多 [MAX_CONNECTIONS] 条连接并行取回。
     * 所有分段完成后按顺序合并写入 [target]。
     */
    private suspend fun parallelDownload(
        target: File,
        sources: List<ProbeResult>,
        total: Long,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ) = coroutineScope {
        val ranges = DownloadSources.planRanges(total)
        if (ranges.isEmpty()) throw IOException("文件大小无效")
        val workDir = File(target.parentFile, ".update-work-${target.nameWithoutExtension}")
            .apply { deleteRecursively(); mkdirs() }
        val urls = sources.map { it.finalUrl }.distinct()
        if (urls.isEmpty()) throw IOException("没有可用的下载线路")
        val progress = AtomicLong(0L)
        val lastReportNs = AtomicLong(0L)
        val active = AtomicBoolean(true)

        fun report(force: Boolean = false) {
            if (!active.get()) return
            val now = System.nanoTime()
            val last = lastReportNs.get()
            if (!force && now - last < PROGRESS_INTERVAL_NS) return
            if (force || lastReportNs.compareAndSet(last, now)) {
                onProgress(progress.get().coerceIn(0L, total), total)
            }
        }

        val pool = Executors.newFixedThreadPool(minOf(MAX_CONNECTIONS, ranges.size).coerceAtLeast(1))
        try {
            val dispatcher = pool.asCoroutineDispatcher()
            try {
                ranges.mapIndexed { index, range ->
                    async(dispatcher) {
                        val part = File(workDir, "seg-$index.part")
                        var lastError: Throwable? = null
                        for (attempt in 0 until SEGMENT_ATTEMPTS) {
                            coroutineContext.ensureActive()
                            val url = urls[attempt % urls.size]
                            var reported = 0L
                            try {
                                part.delete()
                                fetchRange(url, range, part) { delta ->
                                    reported += delta
                                    progress.addAndGet(delta)
                                    report()
                                }
                                if (part.length() != range.length) {
                                    throw IOException(
                                        "分段 ${index + 1} 长度不符（期望 ${range.length}，实际 ${part.length()}）"
                                    )
                                }
                                return@async
                            } catch (e: CancellationException) {
                                if (reported > 0L) progress.addAndGet(-reported)
                                part.delete()
                                throw e
                            } catch (e: Exception) {
                                if (reported > 0L) progress.addAndGet(-reported)
                                lastError = e
                                part.delete()
                                logW("分段 ${index + 1} 第 ${attempt + 1}/$SEGMENT_ATTEMPTS 次失败（$url）", e)
                                if (attempt < SEGMENT_ATTEMPTS - 1) delay(300L * (attempt + 1))
                            }
                        }
                        throw IOException(DownloadSources.describeFailure(lastError))
                    }
                }.awaitAll()
            } finally {
                dispatcher.close()
            }

            // 按顺序合并所有分段
            target.parentFile?.mkdirs()
            FileOutputStream(target).use { out ->
                ranges.indices.forEach { i ->
                    coroutineContext.ensureActive()
                    val part = File(workDir, "seg-$i.part")
                    part.inputStream().use { input -> input.copyTo(out, BUFFER) }
                }
                out.flush()
            }
            if (target.length() != total) {
                throw IOException("合并后的文件大小不符（期望 $total，实际 ${target.length()}）")
            }
            progress.set(total)
            active.set(false)
            onProgress(total, total)
        } finally {
            active.set(false)
            workDir.deleteRecursively()
        }
    }

    /**
     * 下载一个分段到 [part]（新建/覆盖），边读边回调本次新增字节数。
     * 只接受 206（或 start=0 时服务器忽略 Range 返回 200 的整文件流），多读的字节会被截断丢弃。
     */
    private suspend fun fetchRange(
        url: String,
        range: DownloadSources.ByteRange,
        part: File,
        onDelta: (Long) -> Unit
    ) {
        val conn = openRangeConnection(
            url, range.start, range.endInclusive, SEGMENT_CONNECT_TIMEOUT_MS, SEGMENT_READ_TIMEOUT_MS
        )
        try {
            val code = conn.responseCode
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            if (code == 200 && range.start > 0L) throw IOException("服务器忽略了 Range（HTTP 200），不支持分段")
            var remaining = range.length
            conn.inputStream.use { input ->
                FileOutputStream(part, false).use { out ->
                    val buf = ByteArray(BUFFER)
                    while (remaining > 0L) {
                        coroutineContext.ensureActive()
                        val want = minOf(buf.size.toLong(), remaining).toInt()
                        val n = input.read(buf, 0, want)
                        if (n < 0) break
                        if (n == 0) continue
                        out.write(buf, 0, n)
                        remaining -= n
                        onDelta(n.toLong())
                    }
                    out.flush()
                }
            }
            if (remaining > 0L) throw IOException("连接中断（分段还差 $remaining 字节）")
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------------
    // 旧版单连接下载（回退路径 + 私有仓库）
    // ------------------------------------------------------------------

    private const val PRIVATE_API_MARKER = "private-asset-api"

    private fun buildCandidates(info: UpdateCheck.Available): List<String> {
        val token = BuildConfig.UPDATE_TOKEN.ifBlank { null }
        val isPrivateApi = token != null && info.assetId != null
        if (isPrivateApi) {
            // 私有仓库走 asset API，由 openPrivateApiConnection 处理 302
            return listOf(PRIVATE_API_MARKER)
        }
        return DownloadSources.candidates(info.apkUrl)
    }

    private suspend fun legacyDownload(
        candidates: List<String>,
        target: File,
        info: UpdateCheck.Available,
        expectedSha256: String?,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): File {
        var lastError: Throwable? = null
        for ((index, url) in candidates.withIndex()) {
            val attempts = if (index == 0) PRIMARY_ATTEMPTS else MIRROR_ATTEMPTS
            for (attempt in 1..attempts) {
                try {
                    coroutineContext.ensureActive()
                    attemptDownload(url, target, info, onProgress)
                    verify(target, info, expectedSha256)
                    logI("下载完成（单连接）：${target.name} (${target.length()} bytes, 线路=${index + 1}, 第 $attempt 次)")
                    return target
                } catch (e: CancellationException) {
                    target.delete()
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    logW("下载失败（线路 ${index + 1}, 第 $attempt/$attempts 次，$url）", e)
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

    /**
     * 单次单连接下载尝试：同一个 [target] 可能已有上次中断留下的字节。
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

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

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
            if (f != keep) runCatching { f.deleteRecursively() }
        }
    }

    // 日志：单元测试（纯 JVM，没有 Android 运行时）里 Log 会抛 not mocked，这里包一层不影响真机日志
    private fun logI(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    private fun logW(message: String, error: Throwable? = null) {
        runCatching { if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message) }
    }

    private class VerificationException(message: String) : IOException(message)
}
