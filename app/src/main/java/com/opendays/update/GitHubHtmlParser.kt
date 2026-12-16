package com.opendays.update

import java.net.URLDecoder
import java.util.Locale

/**
 * GitHub 公开仓库发布页（HTML）解析器。
 *
 * 为什么需要它：未登录调用 api.github.com 有严格的匿名限流（共享出口 IP 很容易 403），
 * 抖音/国内网络下也可能打不开 raw.githubusercontent.com。
 * 而 `github.com/{owner}/{repo}/releases/latest` 页面本身可以匿名访问，且页面上的：
 *  - og:description 里有版本说明与 SHA-256
 *  - expanded_assets 片段里有 APK 下载路径与 asset digest
 * 足以完成检查更新。
 *
 * 本文件不依赖 Android API，方便 JVM 单元测试。
 */
object GitHubHtmlParser {

    data class ApkAsset(val url: String, val sha256: String?)

    /**
     * 从最终跳转地址或页面 HTML 中解析 tag（版本号）。
     * 例如 https://github.com/u/r/releases/tag/v1.0.8 -> v1.0.8
     */
    fun parseTag(finalUrl: String, html: String): String? {
        val urlMatch = Regex("""/releases/tag/([^/?#]+)""").find(finalUrl)
        val raw = urlMatch?.groupValues?.get(1)
            ?: Regex("""/releases/tag/([^"'\s<>?#]+)""").find(html)?.groupValues?.get(1)
        if (raw.isNullOrBlank()) return null
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    }

    /** 解析 og:description（Release 正文/更新说明）。没有返回空串 */
    fun parseBody(html: String): String {
        val patterns = listOf(
            Regex("""<meta\s+[^>]*property=["']og:description["'][^>]*content=["']([^"']*)["'][^>]*>""", RegexOption.DOT_MATCHES_ALL),
            Regex("""<meta\s+[^>]*content=["']([^"']*)["'][^>]*property=["']og:description["'][^>]*>""", RegexOption.DOT_MATCHES_ALL)
        )
        for (pattern in patterns) {
            val match = pattern.find(html)
            if (match != null) return unescapeHtml(match.groupValues[1]).trim()
        }
        return ""
    }

    /** 从更新说明里解析 versionCode（可能不存在） */
    fun parseVersionCode(body: String): Int? =
        Regex("""versionCode\D{0,12}(\d+)""", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.get(1)?.toIntOrNull()

    /** 从更新说明里解析 SHA-256（可能不存在） */
    fun parseSha256FromBody(body: String): String? =
        Regex("""SHA-?256\D{0,24}([0-9a-fA-F]{64})""", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.get(1)?.lowercase(Locale.ROOT)

    /**
     * 解析 Releases 的 expanded_assets 片段（`/releases/expanded_assets/{tag}`）。
     *
     * 每个资产占一个 <li> 块，块里包含下载 href 和 sha256:... 摘要。
     */
    fun parseApkAsset(expandedAssetsHtml: String, baseUrl: String = "https://github.com"): ApkAsset? {
        val blocks = expandedAssetsHtml.split(Regex("""<li\b"""))
        for (block in blocks.drop(1)) {
            val hrefMatch = Regex("""href=["']([^"']+\.apk)["']""", RegexOption.IGNORE_CASE)
                .find(block) ?: continue
            val rawHref = unescapeHtml(hrefMatch.groupValues[1]).trim()
            val url = when {
                rawHref.startsWith("http://") || rawHref.startsWith("https://") -> rawHref
                rawHref.startsWith("/") -> baseUrl.trimEnd('/') + rawHref
                else -> baseUrl.trimEnd('/') + "/" + rawHref
            }
            val sha = Regex("""sha256:([0-9a-fA-F]{64})""").find(block)
                ?.groupValues?.get(1)?.lowercase(Locale.ROOT)
            return ApkAsset(url, sha)
        }
        return null
    }

    fun unescapeHtml(input: String): String {
        val numeric = Regex("""&#(x?[0-9a-fA-F]+);""").replace(input) { m ->
            val token = m.groupValues[1]
            val code = if (token.startsWith("x", ignoreCase = true)) {
                token.drop(1).toIntOrNull(16)
            } else {
                token.toIntOrNull()
            }
            code?.let { String(Character.toChars(it)) } ?: m.value
        }
        return numeric
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }
}
