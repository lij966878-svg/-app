package com.opendays.core

import java.util.Locale

/**
 * 照片分类规则（纯 Kotlin，便于单元测试）。
 *
 * 照片/视频本身以文件形式保存在应用私有目录，数据库只保存「分类 + 媒体元数据」：
 *  - 一个分类可以包含任意多张照片和视频；
 *  - 媒体必须归属某个分类，不会出现「未分类」就堆在照片首页的情况。
 */
object PhotoCategoryRules {

    const val MAX_NAME_LENGTH = 20

    enum class NameError { EMPTY, TOO_LONG, DUPLICATE }

    /** 去掉首尾空白并把连续空白压成一个空格 */
    fun normalizeName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ")

    /**
     * 校验分类名。
     * @param existingNames 其它分类名（编辑时不含自己），重复判断忽略大小写
     */
    fun validateName(raw: String, existingNames: Collection<String>): NameError? {
        val name = normalizeName(raw)
        if (name.isEmpty()) return NameError.EMPTY
        if (name.length > MAX_NAME_LENGTH) return NameError.TOO_LONG
        if (existingNames.any { normalizeName(it).equals(name, ignoreCase = true) }) {
            return NameError.DUPLICATE
        }
        return null
    }

    private val VIDEO_EXTENSIONS = setOf(
        "mp4", "m4v", "mov", "webm", "mkv", "3gp", "3g2", "avi", "mpeg", "mpg", "ts"
    )

    /** 根据 MIME 与原始文件名判断是否为视频 */
    fun isVideo(mime: String?, displayName: String?): Boolean {
        val normalized = mime?.trim()?.lowercase().orEmpty()
        if (normalized.startsWith("video/")) return true
        if (normalized.startsWith("image/")) return false
        val fromName = displayName
            ?.substringAfterLast('.', "")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        return fromName in VIDEO_EXTENSIONS
    }

    /** 数据库里保存的媒体类型：image / video */
    fun mediaTypeFor(mime: String?, displayName: String?): String =
        if (isVideo(mime, displayName)) "video" else "image"

    /** 根据 MIME 与原始文件名推断保存扩展名（支持常见图片与视频格式） */
    fun extensionFor(mime: String?, displayName: String?): String {
        val normalized = mime?.trim()?.lowercase().orEmpty()
        when (normalized) {
            "image/jpeg", "image/jpg" -> return "jpg"
            "image/png" -> return "png"
            "image/webp" -> return "webp"
            "image/gif" -> return "gif"
            "image/bmp", "image/x-ms-bmp" -> return "bmp"
            "image/heic" -> return "heic"
            "image/heif" -> return "heif"
            "video/mp4" -> return "mp4"
            "video/x-m4v", "video/m4v" -> return "m4v"
            "video/quicktime" -> return "mov"
            "video/webm" -> return "webm"
            "video/x-matroska", "video/mkv" -> return "mkv"
            "video/3gpp" -> return "3gp"
            "video/3gpp2" -> return "3g2"
            "video/x-msvideo", "video/avi" -> return "avi"
            "video/mpeg" -> return "mpg"
            "video/mp2t" -> return "ts"
        }
        val fromName = displayName
            ?.substringAfterLast('.', "")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        return if (fromName in ALLOWED_EXTENSIONS) fromName else "jpg"
    }

    private val ALLOWED_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif"
    ) + VIDEO_EXTENSIONS

    /** 媒体文件的 Content-Type；未知时按扩展名回退，最后给 image/jpeg */
    fun normalizeMime(mime: String?, extension: String): String {
        val normalized = mime?.trim()?.lowercase().orEmpty()
        if (normalized.startsWith("image/") || normalized.startsWith("video/")) return normalized
        return when (extension) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "3gp" -> "video/3gpp"
            "3g2" -> "video/3gpp2"
            "avi" -> "video/x-msvideo"
            "mpeg", "mpg" -> "video/mpeg"
            "ts" -> "video/mp2t"
            else -> "image/jpeg"
        }
    }

    /** 视频时长格式化为 mm:ss 或 h:mm:ss；无效值返回空串 */
    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return ""
        val totalSec = durationMs / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    /**
     * 实况（动态照片内嵌视频）的相册角标时长，如 `3s` / `3.5s`。
     * 实况通常只有 1–5 秒，用「秒」比 mm:ss 更直观；无效值返回空串。
     */
    fun formatMotionSeconds(durationMs: Long): String {
        if (durationMs <= 0L) return ""
        val tenths = Math.round(durationMs / 100.0)
        return if (tenths % 10L == 0L) {
            "${tenths / 10L}s"
        } else {
            String.format(Locale.US, "%.1fs", durationMs / 1000.0)
        }
    }
}
