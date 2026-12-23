package com.opendays.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * 动态照片（实况图 / Motion Photo / 华为・荣耀「动态照片」）容器解析与视频提取。
 *
 * 这类文件是「静图 + 内嵌视频」拼成的单个文件，文件管理器里看起来像一张普通 JPG。
 * 如果把整文件当普通图片解码，部分机型/解码器只能正确解出前半段（封面/列表下半变黑），
 * 直接丢给 VideoView 播放整文件也必然失败——必须按容器结构把静图和视频分开：
 *
 *  1. [KIND_MOTION] Google Motion Photo 协议（Pixel、小米、OPPO / 一加 / realme、vivo 等）：
 *     静图（JPEG / HEIC）之后追加 MP4，视频位置写在静图的 XMP 元数据里：
 *       - 新版：`Container:Directory` 里 `Item:Semantic="MotionPhoto"` 项的 `Item:Length`
 *         （视频字节数；视频位于文件末尾）；
 *       - 旧版（小米）：`GCamera:MicroVideo="1"` + `GCamera:MicroVideoOffset`
 *         （视频距文件末尾的字节数）。
 *  2. [KIND_MOVING] 华为 / 荣耀（HarmonyOS）动态照片：
 *     静图 + MP4 + 60 字节尾标；最后 20 字节是 ASCII 文本 `LIVE_<视频字节数+20>`，
 *     视频紧挨在 60 字节尾标之前。
 *
 * 本类只做「只读解析 + 字节搬运」，不重新编码静图，也不改写原文件；
 * 纯 JVM 实现，便于单元测试。
 */
object MotionPhoto {

    const val KIND_NONE = "none"
    const val KIND_MOTION = "motion"
    const val KIND_MOVING = "moving"

    /** 华为 / 荣耀动态照片的尾标总长度（3 段 × 20 字节） */
    private const val MOVING_TAIL_SIZE = 60L

    /** 尾标里第 3 段（最后 20 字节）：`LIVE_<视频字节数 + 20>`，不足 20 字节用空格补齐 */
    private const val MOVING_VIDEO_TAG_OFFSET = 40

    /** XMP 元数据探测窗口：相机写入的 XMP 紧跟文件头，远小于这个值 */
    private const val XMP_PROBE_LIMIT = 256 * 1024

    private const val COPY_BUFFER = 64 * 1024

    private val HEIF_BRANDS = setOf(
        "heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs", "mif1", "msf1", "avif", "avis"
    )

    /** `<Container:Item ... />` 片段（属性顺序厂商各不相同，逐个取出再判断） */
    private val ITEM_TAG = Regex("<Container:Item\\b[^>]*>")
    private val ITEM_SEMANTIC_MOTION = Regex("Item:Semantic\\s*=\\s*[\"']MotionPhoto[\"']")
    private val ITEM_LENGTH = Regex("Item:Length\\s*=\\s*[\"'](\\d+)[\"']")
    private val MICRO_VIDEO_ON = Regex("GCamera:MicroVideo\\s*=\\s*[\"']1[\"']")
    private val MICRO_VIDEO_OFFSET = Regex("GCamera:MicroVideoOffset\\s*=\\s*[\"'](\\d+)[\"']")

    /**
     * 解析结果。
     *
     * @param kind [KIND_NONE] / [KIND_MOTION] / [KIND_MOVING]
     * @param stillLength 静图（封面）字节数：文件 [0, stillLength) 是静图
     * @param videoOffset 内嵌视频在文件里的起始偏移
     * @param videoLength 内嵌视频字节数
     */
    data class Layout(
        val kind: String,
        val stillLength: Long,
        val videoOffset: Long,
        val videoLength: Long
    ) {
        /** 是否是一张可拆出视频的动态照片 */
        val isMotion: Boolean
            get() = kind != KIND_NONE && videoLength > 0L && videoOffset >= 0L && stillLength <= videoOffset

        companion object {
            val NONE = Layout(KIND_NONE, 0L, 0L, 0L)
        }
    }

    /**
     * 探测文件是否为动态照片；不是或解析失败返回 [Layout.NONE]，绝不抛出异常。
     */
    fun detect(file: File): Layout {
        val length = try {
            if (file.isFile) file.length() else 0L
        } catch (_: Exception) {
            0L
        }
        if (length < 16L) return Layout.NONE
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(12)
                raf.readFully(magic)
                if (!looksLikeStill(magic)) return Layout.NONE
                detectMoving(raf, length) ?: detectMotion(raf, length) ?: Layout.NONE
            }
        } catch (_: Exception) {
            Layout.NONE
        }
    }

    /**
     * 把内嵌视频原样复制到 [target]（逐字节搬运，不转码）。
     *
     * @throws IOException 布局无效、源文件被截断或写目标失败
     */
    fun extractVideo(source: File, layout: Layout, target: File) {
        if (!layout.isMotion) throw IOException("不是动态照片")
        if (!source.isFile) throw IOException("源文件不存在")
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        RandomAccessFile(source, "r").use { input ->
            input.seek(layout.videoOffset)
            target.outputStream().use { out ->
                val buffer = ByteArray(COPY_BUFFER)
                var remaining = layout.videoLength
                while (remaining > 0L) {
                    val want = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, want)
                    if (read < 0) throw IOException("视频数据不完整")
                    out.write(buffer, 0, read)
                    remaining -= read
                }
                out.flush()
            }
        }
    }

    // ------------------------------------------------------------------
    // 华为 / 荣耀：60 字节 LIVE_ 尾标
    // ------------------------------------------------------------------

    private fun detectMoving(raf: RandomAccessFile, length: Long): Layout? {
        if (length < MOVING_TAIL_SIZE + 16L) return null
        val tailStart = length - MOVING_TAIL_SIZE
        val tail = ByteArray(MOVING_TAIL_SIZE.toInt())
        raf.seek(tailStart)
        raf.readFully(tail)

        val tag = String(tail, MOVING_VIDEO_TAG_OFFSET, 20, Charsets.US_ASCII)
        if (!tag.startsWith("LIVE_")) return null
        // "LIVE_<数字>"，尾部空格补齐；不是纯数字就放弃（不当动态照片处理）
        val digits = tag.substring(5).trim().takeWhile { it in '0'..'9' }
        val declared = digits.toLongOrNull() ?: return null
        // 尾标数字 = 视频字节数 + 末尾 20 字节这一段的长度
        val videoLength = declared - 20L
        if (videoLength < 32L || videoLength > tailStart) return null

        val videoOffset = tailStart - videoLength
        if (videoOffset <= 0L) return null
        if (!looksLikeMp4(raf, videoOffset, length)) return null
        return Layout(KIND_MOVING, stillLength = videoOffset, videoOffset = videoOffset, videoLength = videoLength)
    }

    // ------------------------------------------------------------------
    // Google Motion Photo：XMP 描述视频位置
    // ------------------------------------------------------------------

    private fun detectMotion(raf: RandomAccessFile, length: Long): Layout? {
        val probeSize = minOf(length, XMP_PROBE_LIMIT.toLong()).toInt()
        val probe = ByteArray(probeSize)
        raf.seek(0L)
        raf.readFully(probe)
        // 只做 ASCII 关键字匹配：用 ISO-8859-1 一一映射字节，不会因编码问题抛异常
        val xmp = probe.toString(Charsets.ISO_8859_1)
        if (!xmp.contains("MotionPhoto") && !xmp.contains("MicroVideo")) return null

        // 旧版小米 GCamera 协议：MicroVideo="1" + MicroVideoOffset（距末尾的字节数）
        if (MICRO_VIDEO_ON.containsMatchIn(xmp)) {
            val offset = MICRO_VIDEO_OFFSET.find(xmp)?.groupValues?.get(1)?.toLongOrNull()
            if (offset != null && offset > 0L) {
                layoutAtEnd(raf, length, offset)?.let { return it }
            }
        }

        // 新版 Container Directory：语义为 MotionPhoto 的项给出视频长度（视频位于文件末尾）
        if (xmp.contains("Container:Item")) {
            for (tag in ITEM_TAG.findAll(xmp).map { it.value }) {
                if (!ITEM_SEMANTIC_MOTION.containsMatchIn(tag)) continue
                val videoLength = ITEM_LENGTH.find(tag)?.groupValues?.get(1)?.toLongOrNull() ?: continue
                if (videoLength <= 0L) continue
                layoutAtEnd(raf, length, videoLength)?.let { return it }
            }
        }
        return null
    }

    /** 视频位于文件末尾：偏移 = 文件长度 - 视频字节数；并校验该位置确实是一个 MP4 头 */
    private fun layoutAtEnd(raf: RandomAccessFile, length: Long, videoLength: Long): Layout? {
        if (videoLength < 32L || videoLength > length) return null
        val videoOffset = length - videoLength
        if (videoOffset <= 0L) return null
        if (!looksLikeMp4(raf, videoOffset, length)) return null
        return Layout(KIND_MOTION, stillLength = videoOffset, videoOffset = videoOffset, videoLength = videoLength)
    }

    // ------------------------------------------------------------------

    /** 文件头是否是「静图」：JPEG SOI，或 HEIF 家族（ftyp + heic/avif… 品牌）；普通 MP4 视频不算 */
    private fun looksLikeStill(head: ByteArray): Boolean {
        if (head.size >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()) return true
        if (head.size >= 12 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp") {
            return String(head, 8, 4, Charsets.US_ASCII).lowercase() in HEIF_BRANDS
        }
        return false
    }

    /** 校验 [offset] 处是一个 ISO-BMFF 视频头：第 5–8 字节为 "ftyp"，且 box 长度字段合法 */
    private fun looksLikeMp4(raf: RandomAccessFile, offset: Long, length: Long): Boolean {
        if (offset < 0L || offset + 8L > length) return false
        val head = ByteArray(8)
        raf.seek(offset)
        raf.readFully(head)
        if (String(head, 4, 4, Charsets.US_ASCII) != "ftyp") return false
        val boxSize = ((head[0].toLong() and 0xFF) shl 24) or
            ((head[1].toLong() and 0xFF) shl 16) or
            ((head[2].toLong() and 0xFF) shl 8) or
            (head[3].toLong() and 0xFF)
        return boxSize == 0L || boxSize == 1L || boxSize >= 16L
    }
}
