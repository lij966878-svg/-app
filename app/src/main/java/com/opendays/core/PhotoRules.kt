package com.opendays.core

/**
 * 照片分类规则（纯 Kotlin，便于单元测试）。
 *
 * 照片本身以文件形式保存在应用私有目录，数据库只保存「分类 + 照片元数据」：
 *  - 一个分类可以包含任意多张照片；
 *  - 照片必须归属某个分类，不会出现「未分类」就堆在照片首页的情况。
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

    /** 根据 MIME 与原始文件名推断保存扩展名（只接受常见图片格式） */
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
        }
        val fromName = displayName
            ?.substringAfterLast('.', "")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        return if (fromName in ALLOWED_EXTENSIONS) fromName else "jpg"
    }

    private val ALLOWED_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")

    /** 图片文件的 Content-Type；未知时给 image/jpeg */
    fun normalizeMime(mime: String?, extension: String): String {
        val normalized = mime?.trim()?.lowercase().orEmpty()
        if (normalized.startsWith("image/")) return normalized
        return when (extension) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            else -> "image/jpeg"
        }
    }
}
