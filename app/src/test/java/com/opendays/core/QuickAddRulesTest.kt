package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickAddRulesTest {

    @Test
    fun `空名称或纯空白不允许添加`() {
        assertEquals(QuickAddRules.NameError.EMPTY, QuickAddRules.validateName(""))
        assertEquals(QuickAddRules.NameError.EMPTY, QuickAddRules.validateName("   \t "))
    }

    @Test
    fun `正常名称校验通过并去掉首尾空白`() {
        assertNull(QuickAddRules.validateName("朋友聚会"))
        assertNull(QuickAddRules.validateName("  朋友聚会  "))
        assertEquals("朋友聚会", QuickAddRules.normalizeName("  朋友聚会  "))
    }

    @Test
    fun `名称超过上限给出过长错误`() {
        val ok = "a".repeat(QuickAddRules.MAX_NAME_LENGTH)
        val tooLong = "a".repeat(QuickAddRules.MAX_NAME_LENGTH + 1)
        assertNull(QuickAddRules.validateName(ok))
        assertEquals(QuickAddRules.NameError.TOO_LONG, QuickAddRules.validateName(tooLong))
        // 首尾空白不计入长度
        assertEquals(QuickAddRules.NameError.TOO_LONG, QuickAddRules.validateName("  $tooLong  "))
        assertNull(QuickAddRules.validateName("  $ok  "))
    }
}
