package com.opendays.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 备份编解码测试：新增的 calendarOnly 字段要能往返，旧备份缺该字段时按倒数日事件处理。
 */
class BackupCodecTest {

    private fun event(
        id: String,
        name: String,
        calendarOnly: Boolean
    ) = EventEntity(
        eventId = id,
        name = name,
        dueDate = 1797955200000L,
        dueDateString = "2026-12-22",
        calendarOnly = calendarOnly
    )

    @Test
    fun `仅在日历显示的事件导出再导入后仍保持标记`() {
        val json = BackupCodec.encode(
            categories = emptyList(),
            events = listOf(
                event("a", "仅在日历的聚会", calendarOnly = true),
                event("b", "倒数日里的考试", calendarOnly = false)
            ),
            exportedAt = 1L
        )
        val decoded = BackupCodec.decode(json)
        assertTrue(decoded is BackupCodec.DecodeResult.Ok)
        val events = (decoded as BackupCodec.DecodeResult.Ok).events.associateBy { it.eventId }
        assertEquals(2, events.size)
        assertTrue(events.getValue("a").calendarOnly)
        assertFalse(events.getValue("b").calendarOnly)
        assertEquals("仅在日历的聚会", events.getValue("a").name)
    }

    @Test
    fun `旧备份没有 calendarOnly 字段时按倒数日事件处理`() {
        // 模拟 1.0.23 及更早版本导出的备份：没有 calendarOnly 字段
        val oldJson = """
            {
              "format": "opendays-backup",
              "version": 1,
              "exportedAt": 1790000000000,
              "categories": [],
              "events": [
                {
                  "eventId": "old-1",
                  "name": "旧事件",
                  "dueDate": 1797955200000,
                  "dueDateString": "2026-12-22",
                  "repeatType": 3,
                  "interval": 1,
                  "createAt": 1790000000000,
                  "lastModified": 1790000000000
                }
              ]
            }
        """.trimIndent()
        val decoded = BackupCodec.decode(oldJson)
        assertTrue(decoded is BackupCodec.DecodeResult.Ok)
        val event = (decoded as BackupCodec.DecodeResult.Ok).events.single()
        assertEquals("旧事件", event.name)
        assertFalse("旧事件升级后应同时出现在倒数日和日历中", event.calendarOnly)
    }

    @Test
    fun `实体默认不是仅日历事件`() {
        val e = EventEntity(eventId = "x", name = "普通事件", dueDate = 0L)
        assertFalse(e.calendarOnly)
    }
}
