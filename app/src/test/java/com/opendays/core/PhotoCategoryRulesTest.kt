package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoCategoryRulesTest {

    @Test
    fun `分类名去空白并压缩连续空格`() {
        assertEquals("自拍", PhotoCategoryRules.normalizeName("  自拍  "))
        assertEquals("my trip", PhotoCategoryRules.normalizeName(" my   trip "))
    }

    @Test
    fun `空分类名被拒绝`() {
        assertEquals(PhotoCategoryRules.NameError.EMPTY, PhotoCategoryRules.validateName("   ", emptyList()))
    }

    @Test
    fun `超长分类名被拒绝`() {
        val name = "一".repeat(PhotoCategoryRules.MAX_NAME_LENGTH + 1)
        assertEquals(PhotoCategoryRules.NameError.TOO_LONG, PhotoCategoryRules.validateName(name, emptyList()))
    }

    @Test
    fun `重名分类（忽略大小写与空白）被拒绝`() {
        assertEquals(
            PhotoCategoryRules.NameError.DUPLICATE,
            PhotoCategoryRules.validateName(" selfie ", listOf("Selfie"))
        )
        assertEquals(
            PhotoCategoryRules.NameError.DUPLICATE,
            PhotoCategoryRules.validateName("自拍", listOf(" 自拍 "))
        )
    }

    @Test
    fun `合法分类名通过`() {
        assertNull(PhotoCategoryRules.validateName("散步", listOf("自拍")))
    }

    @Test
    fun `根据MIME推断扩展名`() {
        assertEquals("png", PhotoCategoryRules.extensionFor("image/png", "x.jpg"))
        assertEquals("jpg", PhotoCategoryRules.extensionFor("image/jpeg", null))
        assertEquals("webp", PhotoCategoryRules.extensionFor("image/webp", null))
        assertEquals("heic", PhotoCategoryRules.extensionFor("image/heic", null))
    }

    @Test
    fun `未知MIME回退到文件名扩展名或jpg`() {
        assertEquals("png", PhotoCategoryRules.extensionFor(null, "IMG_001.PNG"))
        assertEquals("jpg", PhotoCategoryRules.extensionFor(null, "IMG_001"))
        assertEquals("jpg", PhotoCategoryRules.extensionFor(null, "file.exe"))
    }

    @Test
    fun `规范化MIME`() {
        assertEquals("image/png", PhotoCategoryRules.normalizeMime("image/png", "png"))
        assertEquals("image/png", PhotoCategoryRules.normalizeMime("application/octet-stream", "png"))
        assertTrue(PhotoCategoryRules.normalizeMime(null, "jpg").startsWith("image/"))
    }

    @Test
    fun `视频MIME推断扩展名与类型`() {
        assertEquals("mp4", PhotoCategoryRules.extensionFor("video/mp4", null))
        assertEquals("mov", PhotoCategoryRules.extensionFor("video/quicktime", null))
        assertEquals("webm", PhotoCategoryRules.extensionFor("video/webm", null))
        assertTrue(PhotoCategoryRules.isVideo("video/mp4", null))
        assertTrue(PhotoCategoryRules.isVideo(null, "clip.MOV"))
        assertTrue(PhotoCategoryRules.isVideo(null, "movie.mp4"))
        assertEquals("video", PhotoCategoryRules.mediaTypeFor("video/mp4", null))
        assertEquals("image", PhotoCategoryRules.mediaTypeFor("image/jpeg", null))
    }

    @Test
    fun `视频MIME规范化`() {
        assertEquals("video/mp4", PhotoCategoryRules.normalizeMime("video/mp4", "mp4"))
        assertEquals("video/quicktime", PhotoCategoryRules.normalizeMime("application/octet-stream", "mov"))
        assertEquals("video/webm", PhotoCategoryRules.normalizeMime(null, "webm"))
        assertTrue(PhotoCategoryRules.normalizeMime(null, "mp4").startsWith("video/"))
    }

    @Test
    fun `视频时长格式化`() {
        assertEquals("", PhotoCategoryRules.formatDuration(0L))
        assertEquals("00:00", PhotoCategoryRules.formatDuration(500L))
        assertEquals("00:05", PhotoCategoryRules.formatDuration(5_000L))
        assertEquals("01:05", PhotoCategoryRules.formatDuration(65_000L))
        assertEquals("1:02:03", PhotoCategoryRules.formatDuration(3_723_000L))
        assertEquals("", PhotoCategoryRules.formatDuration(-1L))
    }

    @Test
    fun `实况秒数格式化`() {
        assertEquals("", PhotoCategoryRules.formatMotionSeconds(0L))
        assertEquals("", PhotoCategoryRules.formatMotionSeconds(-5L))
        assertEquals("1s", PhotoCategoryRules.formatMotionSeconds(1_000L))
        assertEquals("3s", PhotoCategoryRules.formatMotionSeconds(3_000L))
        assertEquals("2s", PhotoCategoryRules.formatMotionSeconds(2_040L))
        assertEquals("3.5s", PhotoCategoryRules.formatMotionSeconds(3_500L))
        assertEquals("0.4s", PhotoCategoryRules.formatMotionSeconds(360L))
    }
}
