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
