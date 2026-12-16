package com.opendays.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.opendays.core.PhotoCategoryRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * 照片仓库。
 *
 * 存储策略（为「后面要加很多照片」设计）：
 *  - **图片二进制存文件**：`filesDir/photos/<photoId>.<ext>`；
 *  - **缩略图也存文件**：`filesDir/photos/thumbs/<photoId>.jpg`（列表只加载缩略图，
 *    避免每屏解码原图导致内存飙升/卡顿）；
 *  - **数据库只存元数据**：分类、文件名、MIME、宽高、大小、添加时间。
 *
 * 不把图片 BLOB 写进 SQLite：照片多起来后数据库会迅速膨胀，
 * 列表查询、备份、迁移都会变慢；而文件系统天然适合存大二进制，
 * 数据库只做轻量索引和分类关联。
 *
 * 删除分类时同步删除该分类下所有照片文件与缩略图；移动照片只改数据库里的
 * `categoryId`，不需要移动文件。
 */
class PhotoRepository(
    context: Context,
    private val photoDao: PhotoDao
) {

    private val appContext = context.applicationContext

    companion object {
        private const val THUMB_MAX_SIZE = 480
        private const val THUMB_JPEG_QUALITY = 82
        private const val COPY_BUFFER = 64 * 1024
    }

    /** 照片文件目录：应用私有目录，不会被其他应用/相册扫描到 */
    fun photosDir(): File = File(appContext.filesDir, "photos").apply { mkdirs() }

    /** 缩略图目录 */
    fun thumbsDir(): File = File(photosDir(), "thumbs").apply { mkdirs() }

    fun fileFor(photo: PhotoEntity): File = File(photosDir(), photo.fileName)

    fun fileForName(fileName: String): File = File(photosDir(), fileName)

    /** 根据原文件名找到对应的缩略图文件（`<photoId>.<ext>` → `<photoId>.jpg`） */
    fun thumbForFileName(fileName: String): File {
        val id = fileName.substringBeforeLast('.', fileName)
        return File(thumbsDir(), "$id.jpg")
    }

    // ------------------------- 读 -------------------------

    fun observeCategorySummaries(): Flow<List<PhotoCategorySummary>> =
        photoDao.observeCategorySummaries()

    fun observePhotos(categoryId: String): Flow<List<PhotoEntity>> =
        photoDao.observePhotos(categoryId)

    suspend fun getCategory(id: String): PhotoCategoryEntity? = photoDao.findCategory(id)

    suspend fun allCategories(): List<PhotoCategoryEntity> = photoDao.allCategories()

    suspend fun getPhoto(id: String): PhotoEntity? = photoDao.findPhoto(id)

    suspend fun categoryNames(excludeId: String? = null): List<String> =
        photoDao.allCategories()
            .filter { it.categoryId != excludeId }
            .map { it.name }

    // ------------------------- 分类写操作 -------------------------

    suspend fun createCategory(rawName: String): PhotoCategoryEntity {
        val name = PhotoCategoryRules.normalizeName(rawName)
        require(name.isNotEmpty()) { "分类名不能为空" }
        val sortOrder = photoDao.maxCategorySortOrder() + 1
        val entity = PhotoCategoryEntity(
            categoryId = UUID.randomUUID().toString(),
            name = name,
            sortOrder = sortOrder,
            createAt = System.currentTimeMillis()
        )
        photoDao.upsertCategory(entity)
        return entity
    }

    suspend fun renameCategory(categoryId: String, rawName: String): Boolean {
        val name = PhotoCategoryRules.normalizeName(rawName)
        if (name.isEmpty()) return false
        val existing = photoDao.findCategory(categoryId) ?: return false
        photoDao.upsertCategory(existing.copy(name = name))
        return true
    }

    /** 删除分类及其中所有照片（数据库记录 + 磁盘文件 + 缩略图） */
    suspend fun deleteCategory(categoryId: String) = withContext(Dispatchers.IO) {
        val photos = photoDao.photosInCategory(categoryId)
        photoDao.deletePhotosInCategory(categoryId)
        photoDao.deleteCategoryRow(categoryId)
        photos.forEach { photo ->
            runCatching { fileFor(photo).delete() }
            runCatching { thumbForFileName(photo.fileName).delete() }
        }
    }

    // ------------------------- 照片写操作 -------------------------

    data class ImportResult(val added: Int, val failed: Int)

    /**
     * 把系统照片选择器返回的 Uri 复制进应用私有目录，并写入数据库。
     * 单张失败不影响其它照片，返回成功与失败数量。
     */
    suspend fun addPhotos(categoryId: String, uris: List<Uri>): ImportResult =
        withContext(Dispatchers.IO) {
            if (photoDao.findCategory(categoryId) == null) {
                return@withContext ImportResult(0, uris.size)
            }
            var added = 0
            var failed = 0
            for (uri in uris) {
                try {
                    importOne(categoryId, uri)
                    added++
                } catch (e: Exception) {
                    failed++
                }
            }
            ImportResult(added, failed)
        }

    private suspend fun importOne(categoryId: String, uri: Uri) {
        val resolver = appContext.contentResolver
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        val displayName = queryDisplayName(resolver, uri)
        val ext = PhotoCategoryRules.extensionFor(mime, displayName)
        val photoId = UUID.randomUUID().toString()
        val target = File(photosDir(), "$photoId.$ext")

        val copied = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { out -> input.copyTo(out, COPY_BUFFER) }
                true
            } ?: false
        }.getOrDefault(false)
        if (!copied || target.length() <= 0L) {
            target.delete()
            throw IOException("无法读取所选图片")
        }

        val bounds = decodeBounds(target)
        val entity = PhotoEntity(
            photoId = photoId,
            categoryId = categoryId,
            fileName = target.name,
            mimeType = PhotoCategoryRules.normalizeMime(mime, ext),
            width = bounds.first,
            height = bounds.second,
            sizeBytes = target.length(),
            addedAt = System.currentTimeMillis()
        )
        try {
            photoDao.upsertPhoto(entity)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        // 缩略图生成失败不影响照片本身：列表加载时会退回读取原图
        runCatching { generateThumbnail(target, photoId) }
    }

    private fun decodeBounds(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }
        return options.outWidth.coerceAtLeast(0) to options.outHeight.coerceAtLeast(0)
    }

    /** 生成 480px 以内缩略图；原图很大时按 2 的幂采样，避免 OOM */
    private fun generateThumbnail(source: File, photoId: String) {
        val bounds = decodeBounds(source)
        val w = bounds.first
        val h = bounds.second
        if (w <= 0 || h <= 0) return

        var sample = 1
        while (w / (sample * 2) >= THUMB_MAX_SIZE || h / (sample * 2) >= THUMB_MAX_SIZE) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap: Bitmap = runCatching { BitmapFactory.decodeFile(source.absolutePath, options) }
            .getOrNull() ?: return
        try {
            val out = File(thumbsDir(), "$photoId.jpg")
            out.outputStream().use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, THUMB_JPEG_QUALITY, stream)
            }
        } catch (_: Exception) {
            // 忽略：缩略图只是加速，失败时列表会直接读原图
        } finally {
            bitmap.recycle()
        }
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? =
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()

    suspend fun deletePhoto(photo: PhotoEntity) = withContext(Dispatchers.IO) {
        photoDao.deletePhotoRow(photo.photoId)
        runCatching { fileFor(photo).delete() }
        runCatching { thumbForFileName(photo.fileName).delete() }
    }

    suspend fun movePhoto(photoId: String, targetCategoryId: String): Boolean {
        val photo = photoDao.findPhoto(photoId) ?: return false
        if (photo.categoryId == targetCategoryId) return false
        if (photoDao.findCategory(targetCategoryId) == null) return false
        photoDao.movePhotoRow(photoId, targetCategoryId)
        return true
    }

    /** 清理数据库里已经没有记录的孤立照片/缩略图文件（例如导入中途被杀进程留下的） */
    suspend fun cleanupOrphans(): Int = withContext(Dispatchers.IO) {
        val known = runCatching { photoDao.allPhotos().map { it.fileName }.toSet() }
            .getOrDefault(emptySet())
        val knownIds = known.map { it.substringBeforeLast('.', it) }.toSet()
        var removed = 0
        photosDir().listFiles()?.forEach { file ->
            if (file.isFile && file.name !in known) {
                if (runCatching { file.delete() }.getOrDefault(false)) removed++
            }
        }
        thumbsDir().listFiles()?.forEach { file ->
            if (file.isFile) {
                val id = file.name.substringBeforeLast('.', file.name)
                if (id !in knownIds) {
                    if (runCatching { file.delete() }.getOrDefault(false)) removed++
                }
            }
        }
        removed
    }
}
