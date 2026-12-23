package com.opendays.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.opendays.core.MotionExtractor
import com.opendays.core.MotionPhoto
import com.opendays.core.PhotoCategoryRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * 照片与视频仓库。
 *
 * 存储策略（为「后面要加很多照片」设计）：
 *  - **图片/视频二进制存文件**：`filesDir/photos/<photoId>.<ext>`；
 *  - **缩略图也存文件**：`filesDir/photos/thumbs/<photoId>.jpg`（列表只加载缩略图，
 *    避免每屏解码原图导致内存飙升/卡顿）；
 *  - **数据库只存元数据**：分类、文件名、MIME、媒体类型、宽高、时长、大小、添加时间。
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

    /**
     * 动态照片（实况图）的派生文件目录：`filesDir/photos/motion/`。
     *
     *  - `<id>.mp4`：从实况图里原样抽出的内嵌视频，供查看页播放「实况」；
     *  - `<id>.jpg`：实况大图封面（视频封面帧或归一化后的静图）。
     */
    fun motionDir(): File = File(photosDir(), "motion").apply { mkdirs() }

    /** 实况图抽出/归一化后的独立视频文件 */
    fun motionVideoForName(fileName: String): File {
        val id = fileName.substringBeforeLast('.', fileName)
        return File(motionDir(), "$id.mp4")
    }

    /** 实况大图封面（查看页用）；与列表缩略图分开，避免互相覆盖 */
    fun motionCoverForName(fileName: String): File {
        val id = fileName.substringBeforeLast('.', fileName)
        return File(motionDir(), "$id.jpg")
    }

    /**
     * 确保某条动态照片记录已经有抽出的独立实况视频，返回该文件；不是动态照片或提取失败返回 null。
     *
     * 动态照片在导入时已经抽过视频；这里只做「文件被清理/丢失时」的按需补齐，
     * 并且只读应用私有目录里的原始文件，绝不修改它。
     */
    suspend fun ensureMotionVideo(photo: PhotoEntity): File? = withContext(Dispatchers.IO) {
        if (!photo.isMotionPhoto) return@withContext null
        val out = motionVideoForName(photo.fileName)
        if (out.isFile && out.length() > 0L) return@withContext out
        val source = fileFor(photo)
        if (!source.isFile) return@withContext null
        val layout = MotionPhoto.detect(source)
        if (!layout.isMotion) return@withContext null
        runCatching {
            MotionPhoto.extractVideo(source, layout, out)
            out
        }.getOrNull()
    }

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
            deleteMotionFiles(photo.fileName)
        }
    }

    /** 删除某条记录对应的实况派生文件（抽出的视频与大图封面） */
    private fun deleteMotionFiles(fileName: String) {
        runCatching { motionVideoForName(fileName).delete() }
        runCatching { motionCoverForName(fileName).delete() }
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
        val video = PhotoCategoryRules.isVideo(mime, displayName)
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
            throw IOException("无法读取所选文件")
        }

        // 先看是不是动态照片（实况图）：系统相册选中它时给的 MIME 可能是 image/* 也可能是 video/*，
        // 但文件本身是「静图 + 内嵌视频」的拼接容器，必须按文件内容而不是 MIME 来识别。
        val motion: MotionPhoto.Layout = MotionPhoto.detect(target)

        // 动态照片：先把派生文件全部落到应用私有目录，再写数据库——
        //   1) motion/<id>.mp4：原样抽出的内嵌实况视频（播放实况就靠它）；
        //   2) thumbs/<id>.jpg：归一化后的静图（列表/分类封面）；
        //   3) motion/<id>.jpg：视频封面帧（查看页大图封面）。
        // Room 流一发出，界面就能读到完整封面与可播放的实况，不会出现「半张黑图」。
        var extractedVideo: File? = null
        var motionDurationMs = 0L
        var motionCoverOk = false
        if (motion.isMotion) {
            val videoOut = motionVideoForName(target.name)
            extractedVideo = runCatching { MotionPhoto.extractVideo(target, motion, videoOut); videoOut }.getOrNull()
            if (extractedVideo == null) runCatching { videoOut.delete() }
            motionDurationMs = extractedVideo?.let { readVideoInfo(it).third } ?: 0L
            motionCoverOk = runCatching { generateMotionCover(target, motion, extractedVideo) }.getOrDefault(false)
        }

        val bounds: Pair<Int, Int>
        var durationMs = 0L
        if (motion.isMotion) {
            // 优先从归一化封面拿宽高；没有封面时退回视频宽高
            val fromCover = if (motionCoverOk) decodeBounds(thumbForFileName(target.name)) else (0 to 0)
            bounds = if (fromCover.first > 0 && fromCover.second > 0) {
                fromCover
            } else {
                readVideoInfo(extractedVideo ?: target).let { it.first to it.second }
            }
            durationMs = motionDurationMs
        } else if (video) {
            val info = readVideoInfo(target)
            bounds = info.first to info.second
            durationMs = info.third
        } else {
            bounds = decodeBounds(target)
        }
        // 动态照片记录一律归为图片：封面走归一化静图 / 视频封面帧，点开查看时播放内嵌实况视频
        val entityMediaType = if (motion.isMotion) PhotoEntity.MEDIA_TYPE_IMAGE
            else if (video) PhotoEntity.MEDIA_TYPE_VIDEO else PhotoEntity.MEDIA_TYPE_IMAGE
        val entityMime = when {
            !motion.isMotion -> PhotoCategoryRules.normalizeMime(mime, ext)
            mime != null && mime.trim().lowercase().startsWith("image/") -> mime.trim().lowercase()
            else -> "image/jpeg"
        }
        val entity = PhotoEntity(
            photoId = photoId,
            categoryId = categoryId,
            fileName = target.name,
            mimeType = entityMime,
            mediaType = entityMediaType,
            width = bounds.first,
            height = bounds.second,
            durationMs = durationMs,
            sizeBytes = target.length(),
            addedAt = System.currentTimeMillis(),
            motionKind = motion.kind,
            motionVideoLength = motion.videoLength,
            motionDurationMs = motionDurationMs
        )

        try {
            photoDao.upsertPhoto(entity)
        } catch (e: Exception) {
            target.delete()
            deleteMotionFiles(target.name)
            throw e
        }
        // 缩略图生成失败不影响文件本身：列表会显示占位或退回读取原图/视频首帧
        if (!motion.isMotion) {
            runCatching {
                if (video) generateVideoThumbnail(target, photoId) else generateThumbnail(target, photoId)
            }
        }
    }

    /**
     * 为动态照片生成封面：
     *  - 列表缩略图 `<photoId>.jpg`：归一化后的静图（退而求其次用视频封面帧），480px 以内；
     *  - 查看页大图封面 `motion/<photoId>.jpg`：优先视频封面帧，其次归一化静图。
     *
     * 无论哪条路径，都绝不会把「静图 + 内嵌 MP4」的拼接文件整个交给图片解码器。
     *
     * @return 是否至少写出了列表缩略图
     */
    private fun generateMotionCover(
        source: File,
        layout: MotionPhoto.Layout,
        videoFile: File?
    ): Boolean {
        val thumbFile = thumbForFileName(source.name)
        val coverFile = motionCoverForName(source.name)
        // 1) 列表缩略图：优先归一化静图（静态封面最准确）；失败则用视频封面帧
        val stillThumb = MotionExtractor.normalizeStill(source, layout, thumbFile)
        if (stillThumb == null) {
            MotionExtractor.writeBestCover(source, videoFile, -1L, thumbFile)
        }
        // 2) 查看页大图封面：优先视频封面帧；失败则归一化静图（720px 以内）
        val videoCover = MotionExtractor.writeBestCover(source, videoFile, -1L, coverFile)
        if (videoCover == null) {
            MotionExtractor.normalizeStill(source, layout, coverFile)
        }
        return thumbFile.exists() && thumbFile.length() > 0L
    }

    /** 读取视频宽、高与时长（毫秒）；失败时返回 (0,0,0)，不阻断导入 */
    private fun readVideoInfo(file: File): Triple<Int, Int, Long> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val d = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            Triple(w, h, d)
        } catch (_: Exception) {
            Triple(0, 0, 0L)
        } finally {
            runCatching { retriever.release() }
        }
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

    /** 取视频首帧并压成 480px 以内缩略图（列表用） */
    private fun generateVideoThumbnail(source: File, photoId: String) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source.absolutePath)
            val metaW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val metaH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && metaW > 0 && metaH > 0) {
                // Android 8+ 直接按目标尺寸取帧，避免 4K 视频整帧解码占内存
                val scale = minOf(1.0, THUMB_MAX_SIZE.toDouble() / maxOf(metaW, metaH))
                retriever.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    (metaW * scale).toInt().coerceAtLeast(1),
                    (metaH * scale).toInt().coerceAtLeast(1)
                )
            } else {
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } ?: return
            val w = frame.width
            val h = frame.height
            if (w <= 0 || h <= 0) {
                frame.recycle()
                return
            }
            val scale = minOf(1.0, THUMB_MAX_SIZE.toDouble() / maxOf(w, h))
            val outBitmap = if (scale < 1.0) {
                Bitmap.createScaledBitmap(
                    frame, (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1), true
                ).also { if (it !== frame) frame.recycle() }
            } else {
                frame
            }
            try {
                val out = File(thumbsDir(), "$photoId.jpg")
                out.outputStream().use { stream ->
                    outBitmap.compress(Bitmap.CompressFormat.JPEG, THUMB_JPEG_QUALITY, stream)
                }
            } finally {
                outBitmap.recycle()
            }
        } catch (_: Exception) {
            // 忽略：缩略图只是加速；没有缩略图时列表会显示占位图标
        } finally {
            runCatching { retriever.release() }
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
        deleteMotionFiles(photo.fileName)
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
        motionDir().listFiles()?.forEach { file ->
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
