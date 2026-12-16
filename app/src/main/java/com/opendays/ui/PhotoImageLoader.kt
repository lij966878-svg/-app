package com.opendays.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

/**
 * 照片加载器（无第三方图片库依赖）。
 *
 * 大量照片场景下必须避免在主线程解码原图，也不能把原图直接读进内存：
 *  - 列表优先读 480px 缩略图；缩略图不存在时对原图做采样解码；
 *  - 解码结果进内存 LRU 缓存（上限约为可用内存的 1/8，最多 24MB）；
 *  - 后台线程解码，回到主线程设置；View 复用时通过 tag 判断是否还是同一请求。
 */
object PhotoImageLoader {

    private const val MAX_MEMORY_BYTES = 24 * 1024 * 1024

    private val cache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtMost(MAX_MEMORY_BYTES)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val executor = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    /**
     * 加载缩略图到 [imageView]。
     *
     * @param key 稳定的缓存键（使用 fileName）
     * @param source 原图文件
     * @param thumb 缩略图文件（可为 null 或不存在）
     * @param targetPx 目标解码尺寸（像素，用于采样计算）
     */
    fun loadThumb(
        imageView: ImageView,
        key: String,
        source: File,
        thumb: File?,
        targetPx: Int = 360
    ) = load(imageView, key, source, thumb, targetPx)

    /** 加载大图到查看页 */
    fun loadFull(
        imageView: ImageView,
        key: String,
        source: File,
        targetPx: Int
    ) = load(imageView, key, source, null, targetPx)

    private fun load(
        imageView: ImageView,
        key: String,
        source: File,
        thumb: File?,
        targetPx: Int
    ) {
        val cacheKey = "$key@$targetPx"
        val cached = cache.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            imageView.tag = cacheKey
            imageView.setImageBitmap(cached)
            return
        }

        imageView.tag = cacheKey
        imageView.setImageDrawable(null)
        executor.execute {
            val bitmap = runCatching {
                val file = if (thumb != null && thumb.exists() && thumb.length() > 0) thumb else source
                if (!file.exists()) return@runCatching null
                decodeSampled(file, targetPx)
            }.getOrNull()
            if (bitmap != null) cache.put(cacheKey, bitmap)
            main.post {
                if (imageView.tag == cacheKey && bitmap != null) {
                    imageView.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun decodeSampled(file: File, targetPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var sample = 1
        val maxSide = maxOf(w, h)
        while (maxSide / (sample * 2) >= targetPx) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }.getOrNull()
    }
}
