package com.opendays.update

/**
 * 一次「检查更新」的结果。
 */
sealed interface UpdateCheck {

    /** 已是最新 */
    data class UpToDate(val currentVersion: String) : UpdateCheck

    /** 有新版本可用 */
    data class Available(
        val version: String,
        val versionCode: Int,
        /** 更新说明（GitHub Release 的 body / 清单里的 changelog） */
        val changelog: String,
        /** APK 下载地址；私有仓库为空，需走 [UpdateSource.AssetId] */
        val apkUrl: String?,
        /** 私有仓库的 asset id */
        val assetId: Long?,
        /** 文件大小（字节），0 表示未知 */
        val apkSize: Long,
        /** 是否强制更新（清单里可指定） */
        val mandatory: Boolean,
        /** 期望的 APK SHA-256（十六进制）；null 表示更新源没有提供 */
        val sha256: String? = null
    ) : UpdateCheck

    /** 检查失败 */
    data class Failed(val reason: String, val retryable: Boolean = true) : UpdateCheck

    /** 没配置仓库信息 */
    data object NotConfigured : UpdateCheck
}

/** 版本号比较：把 "v1.2.3" / "1.2.3" / "1.2.3-beta" 统一解析成 [major, minor, patch] */
object SemanticVersion {

    /** 解析失败返回 null */
    fun parse(raw: String?): List<Int>? {
        if (raw.isNullOrBlank()) return null
        // 去掉前缀 v / V，截断预发布后缀
        val cleaned = raw.trim()
            .removePrefix("v").removePrefix("V")
            .takeWhile { it.isDigit() || it == '.' }
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.isEmpty()) return null
        // 补齐到 3 段
        return (parts + listOf(0, 0, 0)).take(3)
    }

    /**
     * 比较两个版本。
     * @return 正数表示 [a] 更新；0 相等；负数表示 [b] 更新。任一方解析失败返回 0（视为相同，不提示更新）
     */
    fun compare(a: String?, b: String?): Int {
        val pa = parse(a) ?: return 0
        val pb = parse(b) ?: return 0
        for (i in 0 until 3) {
            val diff = pa[i] - pb[i]
            if (diff != 0) return diff
        }
        return 0
    }

    /** [candidate] 是否比 [current] 新 */
    fun isNewer(candidate: String?, current: String?): Boolean = compare(candidate, current) > 0

    /** 把版本号规整成 "1.2.3" */
    fun normalize(raw: String?): String {
        val p = parse(raw) ?: return raw?.trim().orEmpty()
        return p.joinToString(".")
    }
}
