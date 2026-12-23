package com.opendays.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File
import java.io.FileOutputStream

/**
 * 动态照片（实况图）的 Android 侧解码工具：静图归一化、封面取帧。
 *
 * 所有方法都可能耗时（解码 / MediaMetadataRetriever），调用方需放在 IO 线程；
 * 失败一律返回 null，由调用方决定回退方案。
 */
object MotionExtractor {

    /** 归一化静图的最大边长：封面只需 720px 以内，省内存也避免超大图解码失败 */
    private const val STILL_MAX_SIDE = 720
    private const val COVER_MAX_SIDE = 480
    private const val STILL_JPEG_QUALITY = 90
    private const val COVER_JPEG_QUALITY = 82

    /**
     * 把动态照片的「静图区」解码成一张完整、正向的 JPEG：
     *  - 用区域解码（HEIC/HEIF 在 Android 8.0+ 支持）或截取到 EOI 的临时 JPEG 解码；
     *  - 用 [ExifInterface] 读方向并按需旋转 / 翻转；
     *  - 缩放并压成 JPEG。
     *
     * 这样封面/大图不再直接碰原始「静图 + 视频」的拼接文件，从根上避免只解出半张、下方变黑。
     *
     * @return 写出的 JPEG 文件；解码失败返回 null（调用方回退到原始封面提取）
     */
    fun normalizeStill(source: File, layout: MotionPhoto.Layout, target: File): File? {
        val head = readHead(source, 2)
        val isJpeg = head.size == 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()
        val bitmap: Bitmap = (if (isJpeg) {
            decodeJpegStill(source, layout.stillLength)
        } else {
            decodeHeifRegion(source, layout)
        }) ?: return null
        return try {
            val oriented = applyOrientation(source, bitmap)
            if (oriented !== bitmap) bitmap.recycle()
            val scaled = scaleDown(oriented, STILL_MAX_SIDE)
            if (scaled !== oriented) oriented.recycle()
            try {
                writeJpeg(scaled, target, STILL_JPEG_QUALITY)
                if (target.length() > 0L) target else null
            } finally {
                scaled.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 从动态照片内嵌视频里取一帧（默认封面时刻）做封面。
     * 优先 [MediaMetadataRetriever.setDataSource] 直接读原始容器 + 封面时间；
     * 失败再用已抽出的独立 MP4 取帧。
     *
     * @param videoFile 抽出的独立 MP4（可为 null）
     * @param preferTimeMs 首选取帧时刻（毫秒）；< 0 表示自动（优先封面帧时间，其次第 0 帧）
     * @return JPEG 文件；取帧失败返回 null
     */
    fun writeBestCover(
        source: File,
        videoFile: File?,
        preferTimeMs: Long,
        target: File,
        maxSide: Int = COVER_MAX_SIDE
    ): File? {
        val frame: Bitmap = frameFrom(source, preferTimeMs, maxSide)
            ?: videoFile?.let { frameFrom(it, preferTimeMs, maxSide) }
            ?: return null
        return try {
            writeJpeg(frame, target, COVER_JPEG_QUALITY)
            if (target.length() > 0L) target else null
        } catch (_: Exception) {
            null
        } finally {
            frame.recycle()
        }
    }

    // ------------------------------------------------------------------
    // 静图
    // ------------------------------------------------------------------

    private fun decodeJpegStill(source: File, stillLength: Long): Bitmap? {
        // 拼接文件没有结束标记，整文件喂给解码器不可靠：先截出静图区再解码
        val temp = File.createTempFile("motion_still_", ".jpg", targetDir(source))
        try {
            copyPrefix(source, stillLength, temp)
            val bounds = decodeBounds(temp)
            if (bounds.first <= 0 || bounds.second <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSizeFor(bounds.first, bounds.second, STILL_MAX_SIDE)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return runCatching { BitmapFactory.decodeFile(temp.absolutePath, options) }.getOrNull()
        } finally {
            runCatching { temp.delete() }
        }
    }

    private fun decodeHeifRegion(source: File, layout: MotionPhoto.Layout): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val width = layout.stillLength.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if (width <= 0) return null
            return runCatching {
                val decoder = android.graphics.BitmapRegionDecoder.newInstance(source.absolutePath, false)
                val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                val region = android.graphics.Rect(0, 0, width, 1)
                try {
                    decoder.decodeRegion(region, options)
                } finally {
                    decoder.recycle()
                }
            }.getOrNull()
        }
        return null
    }

    private fun applyOrientation(source: File, bitmap: Bitmap): Bitmap {
        val degrees = runCatching {
            when (ExifInterface(source.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    // ------------------------------------------------------------------
    // 视频取帧
    // ------------------------------------------------------------------

    private fun frameFrom(file: File, preferTimeMs: Long, maxSide: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val metaW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val metaH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0

            // 候选时间：显式指定 > 容器封面时间 > 0；再补 mid / 首帧兜底
            val times = ArrayList<Long>()
            if (preferTimeMs >= 0L) {
                times.add(preferTimeMs)
                // 封面元数据偶尔指向不可用帧：补一个稍后的时间点
                times.add(preferTimeMs + 150_000L)
            } else {
                // 实况封面通常就是视频第 0 帧；失败再补 150ms（覆盖首帧为黑的编码）
                times.add(0L)
                times.add(150_000L)
            }
            times.add(0L)

            for (timeMs in times.distinct()) {
                val frame = frameAt(retriever, timeMs * 1000L, metaW, metaH, maxSide) ?: continue
                return fitWithin(frame, maxSide)
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun frameAt(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        metaW: Int,
        metaH: Int,
        maxSide: Int
    ): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && metaW > 0 && metaH > 0) {
            val scale = minOf(1.0, maxSide.toDouble() / maxOf(metaW, metaH))
            val w = (metaW * scale).toInt().coerceAtLeast(1)
            val h = (metaH * scale).toInt().coerceAtLeast(1)
            // 逐级放大目标尺寸兜底：部分机型对过小的缩放帧返回 null
            for (factor in intArrayOf(1, 2, 4)) {
                val frame = runCatching {
                    retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w * factor, h * factor)
                }.getOrNull()
                if (frame != null && frame.width > 0 && frame.height > 0) return frame
            }
        }
        return runCatching {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull()
    }

    // ------------------------------------------------------------------
    // 通用
    // ------------------------------------------------------------------

    private fun fitWithin(bitmap: Bitmap, maxSide: Int): Bitmap = scaleDown(bitmap, maxSide)

    private fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim <= maxSide || maxDim <= 0) return bitmap
        val scale = maxSide.toDouble() / maxDim
        val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return runCatching { Bitmap.createScaledBitmap(bitmap, w, h, true) }.getOrDefault(bitmap)
    }

    private fun writeJpeg(bitmap: Bitmap, target: File, quality: Int) {
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.flush()
        }
    }

    private fun decodeBounds(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }
        return options.outWidth.coerceAtLeast(0) to options.outHeight.coerceAtLeast(0)
    }

    private fun sampleSizeFor(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    private fun readHead(file: File, count: Int): ByteArray {
        val head = ByteArray(count)
        return try {
            var read = 0
            file.inputStream().use { input ->
                while (read < count) {
                    val n = input.read(head, read, count - read)
                    if (n < 0) break
                    read += n
                }
            }
            if (read == count) head else ByteArray(0)
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    private fun copyPrefix(source: File, count: Long, target: File) {
        source.inputStream().use { input ->
            FileOutputStream(target).use { out ->
                val buffer = ByteArray(64 * 1024)
                var remaining = count
                while (remaining > 0L) {
                    val want = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, want)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    remaining -= read
                }
                out.flush()
            }
        }
    }

    private fun targetDir(source: File): File = source.parentFile ?: File(System.getProperty("java.io.tmpdir") ?: ".")
}
