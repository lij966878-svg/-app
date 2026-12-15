package com.opendays.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 版本号比较测试。
 *
 * 这是「应用内更新」的判断核心：比错了会导致
 *   · 误报（每次都提示更新）
 *   · 漏更（新版本出来了却不提示）
 *   · 降级（把旧版本当成新版本推给用户）
 */
class SemanticVersionTest {

    // ---------------------------------------------------------------
    // 解析
    // ---------------------------------------------------------------

    @Test
    fun `解析标准三段版本`() {
        assertEquals(listOf(1, 2, 3), SemanticVersion.parse("1.2.3"))
    }

    @Test
    fun `解析带v前缀`() {
        assertEquals(listOf(1, 0, 1), SemanticVersion.parse("v1.0.1"))
        assertEquals(listOf(1, 0, 1), SemanticVersion.parse("V1.0.1"))
    }

    @Test
    fun `解析两段版本自动补齐`() {
        assertEquals(listOf(1, 0, 0), SemanticVersion.parse("1.0"))
        assertEquals(listOf(2, 0, 0), SemanticVersion.parse("2"))
    }

    @Test
    fun `截断预发布后缀`() {
        assertEquals(listOf(1, 2, 0), SemanticVersion.parse("1.2.0-beta"))
        assertEquals(listOf(1, 2, 3), SemanticVersion.parse("1.2.3-rc.1"))
        assertEquals(listOf(1, 0, 0), SemanticVersion.parse("1.0.0+meta"))
    }

    @Test
    fun `非法输入返回null`() {
        assertNull(SemanticVersion.parse(null))
        assertNull(SemanticVersion.parse(""))
        assertNull(SemanticVersion.parse("   "))
        assertNull(SemanticVersion.parse("abc"))
        assertNull(SemanticVersion.parse("v"))
    }

    // ---------------------------------------------------------------
    // 比较
    // ---------------------------------------------------------------

    @Test
    fun `补丁号更大是新版本`() {
        assertTrue(SemanticVersion.isNewer("1.0.1", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("1.0.0", "1.0.1"))
    }

    @Test
    fun `次版本号更大是新版本`() {
        assertTrue(SemanticVersion.isNewer("1.1.0", "1.0.9"))
    }

    @Test
    fun `主版本号更大是新版本`() {
        assertTrue(SemanticVersion.isNewer("2.0.0", "1.99.99"))
    }

    @Test
    fun `相同版本不算新`() {
        assertFalse(SemanticVersion.isNewer("1.0.0", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("v1.0.0", "1.0.0"))
        assertEquals(0, SemanticVersion.compare("1.0.0", "v1.0.0"))
    }

    @Test
    fun `多段补零后相同`() {
        assertFalse(SemanticVersion.isNewer("1.0", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("1", "1.0.0"))
    }

    @Test
    fun `数值比较而非字典序`() {
        // 字符串比较会认为 "1.9.0" > "1.10.0"，数值比较才是对的
        assertTrue(SemanticVersion.isNewer("1.10.0", "1.9.0"))
        assertFalse(SemanticVersion.isNewer("1.9.0", "1.10.0"))
    }

    @Test
    fun `大版本号不出错`() {
        assertTrue(SemanticVersion.isNewer("10.0.0", "9.99.99"))
        assertTrue(SemanticVersion.isNewer("1.0.100", "1.0.99"))
    }

    @Test
    fun `任一方无法解析时不提示更新`() {
        // 宁可漏更，也不要因为 tag 写错就反复提示
        assertFalse(SemanticVersion.isNewer("乱写", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("1.0.1", "乱写"))
        assertEquals(0, SemanticVersion.compare("乱写", "1.0.0"))
    }

    // ---------------------------------------------------------------
    // 规整
    // ---------------------------------------------------------------

    @Test
    fun `规整成三段`() {
        assertEquals("1.0.1", SemanticVersion.normalize("v1.0.1"))
        assertEquals("1.0.0", SemanticVersion.normalize("1.0"))
        assertEquals("2.0.0", SemanticVersion.normalize("2"))
        assertEquals("1.2.3", SemanticVersion.normalize("1.2.3-beta"))
    }

    @Test
    fun `规整非法输入原样返回`() {
        assertEquals("乱写", SemanticVersion.normalize("乱写"))
        assertEquals("", SemanticVersion.normalize(null))
    }

    // ---------------------------------------------------------------
    // 真实场景（发版时最容易踩的）
    // ---------------------------------------------------------------

    @Test
    fun `从100升级到101`() {
        assertTrue(SemanticVersion.isNewer("1.0.1", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("1.0.0", "1.0.0"))
    }

    @Test
    fun `tag写错成v前缀也能正确识别`() {
        // GitHub tag 常写成 v1.0.1，BuildConfig.VERSION_NAME 是 1.0.0
        assertTrue(SemanticVersion.isNewer("v1.0.1", "1.0.0"))
        // 同时带前缀和预发布后缀也认得
        assertTrue(SemanticVersion.isNewer("v1.0.1-rc.2", "1.0.0"))
    }

    @Test
    fun `beta版本号不会误判为更高`() {
        // 1.0.0-beta 的后缀被截断，等于 1.0.0，不应比 1.0.0 新
        assertFalse(SemanticVersion.isNewer("1.0.0-beta", "1.0.0"))
    }

    @Test
    fun `降级不会被提示`() {
        // 服务端 tag 比本地旧（例如回滚），不应提示用户"更新"
        assertFalse(SemanticVersion.isNewer("0.9.0", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("1.0.0", "1.0.1"))
    }
}
