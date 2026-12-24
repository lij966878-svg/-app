package com.opendays.update

/**
 * 下载线路与响应头解析（纯 Kotlin，便于单元测试）。
 *
 * 国内网络访问 GitHub Release 附件（`github.com` → `release-assets.githubusercontent.com`）
 * 经常出现连接被重置、TLS 流被截断（`unexpected end of stream`）。
 * 这里提供：
 *  - 主线路 + 国内可用的 GitHub 加速镜像候选（镜像内容仍会做 SHA-256 校验）
 *  - `Content-Range` 解析，用于断点续传
 */
object DownloadSources {

    /** 仅用于 GitHub Release 附件路径的加速镜像前缀（按尝试顺序） */
    private val MIRROR_PREFIXES = listOf(
        "https://ghfast.top/",
        "https://gh-proxy.com/",
        "https://ghproxy.net/"
    )

    /** 小于这个大小的文件不做分段并行（探测 / 建连接的开销不划算） */
    const val MIN_PARALLEL_BYTES = 512L * 1024L

    /** 并行下载时的默认分段大小：每段 256KB，由一条连接负责 */
    const val DEFAULT_CHUNK_BYTES = 256L * 1024L

    /** 分段数量上限：文件再大也不会切出过多的小段 */
    private const val MAX_SEGMENTS = 64

    /** 一个下载分段：[start, endInclusive] 闭区间字节范围 */
    data class ByteRange(val index: Int, val start: Long, val endInclusive: Long) {
        /** 本段字节数（> 0） */
        val length: Long get() = endInclusive - start + 1L
    }

    /**
     * 下载候选地址：主地址在前；GitHub Release 附件追加镜像地址。
     * 非 GitHub Release 地址（例如自建清单里的 CDN）只返回原地址。
     */
    fun candidates(apkUrl: String?): List<String> {
        if (apkUrl.isNullOrBlank()) return emptyList()
        val url = apkUrl.trim()
        val result = LinkedHashSet<String>()
        result.add(url)
        if (isGitHubReleaseAsset(url)) {
            for (prefix in MIRROR_PREFIXES) result.add(prefix + url)
        }
        return result.toList()
    }

    fun isGitHubReleaseAsset(url: String): Boolean {
        val lower = url.lowercase()
        return (lower.startsWith("https://github.com/") || lower.startsWith("http://github.com/")) &&
                lower.contains("/releases/download/")
    }

    /**
     * 把总大小 [total] 字节切成若干连续分段，覆盖 `[0, total)` 无重叠、无遗漏。
     *
     *  - 每段约 [chunkBytes] 字节；
     *  - 段数超过 [MAX_SEGMENTS] 时自动放大段大小，保证段数不超过上限；
     *  - [total] <= 0 返回空列表。
     */
    fun planRanges(total: Long, chunkBytes: Long = DEFAULT_CHUNK_BYTES): List<ByteRange> {
        if (total <= 0L) return emptyList()
        val wanted = chunkBytes.coerceAtLeast(1L)
        var chunk = wanted
        val count = (total + chunk - 1L) / chunk
        if (count > MAX_SEGMENTS) {
            chunk = (total + MAX_SEGMENTS - 1L) / MAX_SEGMENTS
        }
        val ranges = ArrayList<ByteRange>()
        var start = 0L
        var index = 0
        while (start < total) {
            val end = minOf(total - 1L, start + chunk - 1L)
            ranges.add(ByteRange(index++, start, end))
            start = end + 1L
        }
        return ranges
    }

    /** 解析 `Content-Range: bytes 0-1023/2922958` 的总长度；没有返回 null */
    fun parseContentRangeTotal(header: String?): Long? =
        parseContentRange(header)?.total

    /** 解析 `Content-Range: bytes 0-1023/2922958` 的起始偏移；没有返回 null */
    fun parseContentRangeStart(header: String?): Long? =
        parseContentRange(header)?.start

    private data class RangeInfo(val start: Long, val total: Long)

    private fun parseContentRange(header: String?): RangeInfo? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""bytes\s+(\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE).find(header)
            ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        return RangeInfo(start, total)
    }

    /**
     * 把底层异常转成用户能看懂的中文提示。
     * 详细技术原因仍会通过 Logcat（TAG=UpdateDownloader）记录。
     */
    fun describeFailure(error: Throwable?): String {
        val raw = buildString {
            var cur: Throwable? = error
            var depth = 0
            while (cur != null && depth < 4) {
                if (cur.message?.isNotBlank() == true) {
                    if (isNotEmpty()) append(" / ")
                    append(cur.message)
                }
                cur = cur.cause
                depth++
            }
        }
        val lower = raw.lowercase()
        return when {
            lower.contains("sha-256") || lower.contains("校验") ->
                "安装包校验失败，已删除下载的文件，请重试"
            lower.contains("unexpected end of stream") ||
                    lower.contains("connection reset") ||
                    lower.contains("connection abort") ||
                    lower.contains("broken pipe") ||
                    lower.contains("eof") ||
                    lower.contains("timeout") ||
                    lower.contains("timed out") ||
                    lower.contains("传输中断") ||
                    lower.contains("failed to connect") ||
                    lower.contains("unreachable") ||
                    lower.contains("网络") ->
                "网络连接中断（已自动重试并切换下载线路仍失败，请检查网络后重试）"
            raw.isBlank() -> "未知网络错误，请稍后重试"
            else -> raw
        }
    }
}
