package com.opendays.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 动态照片（实况图）容器解析的单元测试：用合成的「静图 + 内嵌视频」文件验证
 * 解析出的偏移/长度、视频逐字节提取、以及各种非实况文件不会被误判。
 */
class MotionPhotoTest {

    @get:Rule
    val temp = TemporaryFolder()

    // ------------------------- 合成样本 -------------------------

    private fun jpegBlock(): ByteArray {
        // SOI + APP0 JFIF + 一些任意数据（模拟 JPEG 主体）
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        out.write(byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10))
        out.write("JFIF".toByteArray())
        repeat(200) { out.write(it and 0xFF) }
        return out.toByteArray()
    }

    private fun xmpApp1(xmp: String): ByteArray {
        val payload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.UTF_8) +
            xmp.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte()))
        val len = payload.size + 2
        out.write((len shr 8) and 0xFF)
        out.write(len and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    /** 一个最小的假 MP4：ftyp + mdat 两个 box，内容足够区分 */
    private fun fakeMp4(tag: String, bodySize: Int = 257): ByteArray {
        val out = ByteArrayOutputStream()
        // ftyp box: size 24, "ftyp" + major brand "mp42" + minor 0 + compat "mp42"
        out.write(byteArrayOf(0, 0, 0, 24))
        out.write("ftyp".toByteArray(Charsets.US_ASCII))
        out.write("mp42".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0, 0, 0, 0))
        out.write("mp42".toByteArray(Charsets.US_ASCII))
        out.write("isom".toByteArray(Charsets.US_ASCII))
        // mdat box
        val total = 8 + bodySize
        out.write(byteArrayOf(((total shr 24) and 0xFF).toByte(), ((total shr 16) and 0xFF).toByte(), ((total shr 8) and 0xFF).toByte(), (total and 0xFF).toByte()))
        out.write("mdat".toByteArray(Charsets.US_ASCII))
        val bytes = ByteArray(bodySize) { i -> ((i * 31 + tag.hashCode()) and 0xFF).toByte() }
        out.write(bytes)
        return out.toByteArray()
    }

    private fun write(name: String, bytes: ByteArray): File {
        val f = temp.newFile(name)
        f.writeBytes(bytes)
        return f
    }

    private fun googleXmp(videoLength: Long, mime: String = "video/mp4"): String =
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF><rdf:Description " +
            "xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\" " +
            "xmlns:Container=\"http://ns.google.com/photos/1.0/container/\" " +
            "xmlns:Item=\"http://ns.google.com/photos/1.0/container/item/\" " +
            "GCamera:MotionPhoto=\"1\" GCamera:MotionPhotoVersion=\"1\" " +
            "GCamera:MotionPhotoPresentationTimestampUs=\"0\">" +
            "<Container:Directory><rdf:Seq>" +
            "<rdf:li rdf:parseType=\"Resource\"><Container:Item Item:Mime=\"image/jpeg\" Item:Semantic=\"Primary\" Item:Length=\"0\" Item:Padding=\"0\"/></rdf:li>" +
            "<rdf:li rdf:parseType=\"Resource\"><Container:Item Item:Mime=\"$mime\" Item:Semantic=\"MotionPhoto\" Item:Length=\"$videoLength\" Item:Padding=\"0\"/></rdf:li>" +
            "</rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"

    private fun xiaomiLegacyXmp(videoLength: Long): String =
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF><rdf:Description " +
            "xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\" " +
            "GCamera:MicroVideo=\"1\" GCamera:MicroVideoVersion=\"1\" " +
            "GCamera:MicroVideoOffset=\"$videoLength\" GCamera:MicroVideoPresentationTimestampUs=\"0\" " +
            "/></rdf:RDF></x:xmpmeta>"

    private fun movingTail(videoLength: Long, version: String = "v6_f0", play: String = "0:30"): ByteArray {
        val tail = ByteArray(60) { 0x20 }
        fun put(offset: Int, s: String) {
            val b = s.toByteArray(Charsets.US_ASCII)
            assertTrue("段太长: $s", b.size <= 20)
            System.arraycopy(b, 0, tail, offset, b.size)
        }
        put(0, version)
        put(20, play)
        put(40, "LIVE_${videoLength + 20}")
        return tail
    }

    // ------------------------- Google Motion Photo -------------------------

    @Test
    fun `Google协议容器能按XMP长度定位并逐字节提取内嵌视频`() {
        val mp4 = fakeMp4("google")
        val still = jpegBlock() + xmpApp1(googleXmp(mp4.size.toLong()))
        val file = write("google_motion.jpg", still + mp4)

        val layout = MotionPhoto.detect(file)
        assertTrue(layout.isMotion)
        assertEquals(MotionPhoto.KIND_MOTION, layout.kind)
        assertEquals(still.size.toLong(), layout.stillLength)
        assertEquals(still.size.toLong(), layout.videoOffset)
        assertEquals(mp4.size.toLong(), layout.videoLength)

        val out = File(temp.root, "out/google.mp4")
        MotionPhoto.extractVideo(file, layout, out)
        assertArrayEquals(mp4, out.readBytes())
    }

    @Test
    fun `旧版小米MicroVideoOffset协议也能识别`() {
        val mp4 = fakeMp4("xiaomi")
        val still = jpegBlock() + xmpApp1(xiaomiLegacyXmp(mp4.size.toLong()))
        val file = write("xiaomi_motion.jpg", still + mp4)

        val layout = MotionPhoto.detect(file)
        assertTrue(layout.isMotion)
        assertEquals(MotionPhoto.KIND_MOTION, layout.kind)
        assertEquals(still.size.toLong(), layout.videoOffset)
        assertEquals(mp4.size.toLong(), layout.videoLength)

        val out = File(temp.root, "out/xiaomi.mp4")
        MotionPhoto.extractVideo(file, layout, out)
        assertArrayEquals(mp4, out.readBytes())
    }

    @Test
    fun `HEIC静图加XMP同样能识别为动态照片`() {
        val mp4 = fakeMp4("heic")
        // 伪造 HEIC 头：ftyp + heic 品牌 + 剩余字节
        val heicHead = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 24)); write("ftyp".toByteArray()); write("heic".toByteArray())
            write(byteArrayOf(0, 0, 0, 0)); write("mif1".toByteArray()); write("heic".toByteArray())
            repeat(300) { write(it and 0xFF) }
        }.toByteArray()
        val still = heicHead + xmpApp1(googleXmp(mp4.size.toLong(), "video/mp4"))
        val file = write("pixel_motion.heic", still + mp4)

        val layout = MotionPhoto.detect(file)
        assertTrue(layout.isMotion)
        assertEquals(still.size.toLong(), layout.videoOffset)
        assertEquals(mp4.size.toLong(), layout.videoLength)
    }

    @Test
    fun `XMP里视频长度与实际不符时不误判`() {
        val mp4 = fakeMp4("badoffset")
        val still = jpegBlock() + xmpApp1(googleXmp(999_999L))
        val file = write("bad_offset.jpg", still + mp4)
        val layout = MotionPhoto.detect(file)
        assertFalse(layout.isMotion)
    }

    // ------------------------- 华为 / 荣耀 LIVE_ 尾标 -------------------------

    @Test
    fun `华为荣耀LIVE尾标容器能定位视频并逐字节提取`() {
        val mp4 = fakeMp4("honor", bodySize = 1024)
        val still = jpegBlock()
        val file = write("honor_moving.jpg", still + mp4 + movingTail(mp4.size.toLong()))

        val layout = MotionPhoto.detect(file)
        assertTrue(layout.isMotion)
        assertEquals(MotionPhoto.KIND_MOVING, layout.kind)
        assertEquals(still.size.toLong(), layout.videoOffset)
        assertEquals(mp4.size.toLong(), layout.videoLength)

        val out = File(temp.root, "out/honor.mp4")
        MotionPhoto.extractVideo(file, layout, out)
        assertArrayEquals(mp4, out.readBytes())
    }

    @Test
    fun `尾标里的视频长度异常或视频头不是ftyp时不当实况处理`() {
        val mp4 = fakeMp4("honor-bad")
        val still = jpegBlock()
        // 视频长度写大了（超过文件）
        val wrongLen = write("wrong_len.jpg", still + mp4 + movingTail(mp4.size.toLong() + 5000))
        assertFalse(MotionPhoto.detect(wrongLen).isMotion)
        // LIVE_ 后面不是数字
        val garbageTail = ByteArray(60) { 0x20 }.also {
            "v6_f0".toByteArray().copyInto(it, 0)
            "LIVE_abcdef".toByteArray().copyInto(it, 40)
        }
        val badTag = write("bad_tag.jpg", still + mp4 + garbageTail)
        assertFalse(MotionPhoto.detect(badTag).isMotion)
        // 尾标长度正确但“视频区”不是 ftyp
        val notMp4 = ByteArray(mp4.size) { 0x11 }
        val badBody = write("bad_body.jpg", still + notMp4 + movingTail(mp4.size.toLong()))
        assertFalse(MotionPhoto.detect(badBody).isMotion)
    }

    // ------------------------- 普通文件 / 异常 -------------------------

    @Test
    fun `普通JPEG和普通视频不会被识别成实况`() {
        val plainJpeg = write("plain.jpg", jpegBlock())
        assertEquals(KindOf.NONE, KindOf.of(MotionPhoto.detect(plainJpeg)))

        val plainMp4 = write("plain.mp4", fakeMp4("plain"))
        val layout = MotionPhoto.detect(plainMp4)
        assertFalse(layout.isMotion)
        assertEquals(MotionPhoto.KIND_NONE, layout.kind)
    }

    @Test
    fun `空文件或随机字节不会抛异常`() {
        val empty = temp.newFile("empty.jpg")
        assertFalse(MotionPhoto.detect(empty).isMotion)
        val random = write("random.jpg", ByteArray(64) { 0x7A })
        assertFalse(MotionPhoto.detect(random).isMotion)
        val missing = File(temp.root, "no_such_file.jpg")
        assertFalse(MotionPhoto.detect(missing).isMotion)
    }

    @Test
    fun `提取时不存在的布局被拒绝`() {
        val plain = write("plain2.jpg", jpegBlock())
        val out = File(temp.root, "out/none.mp4")
        var threw = false
        try {
            MotionPhoto.extractVideo(plain, MotionPhoto.Layout.NONE, out)
        } catch (e: java.io.IOException) {
            threw = true
        }
        assertTrue(threw)
        assertFalse(out.exists())
    }

    /** 测试里的枚举小工具：把 kind 字符串转成可 assert 的枚举 */
    private enum class KindOf {
        NONE, MOTION, MOVING;

        companion object {
            fun of(layout: MotionPhoto.Layout): KindOf = when (layout.kind) {
                MotionPhoto.KIND_MOTION -> MOTION
                MotionPhoto.KIND_MOVING -> MOVING
                else -> NONE
            }
        }
    }
}
