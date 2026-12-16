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
}
