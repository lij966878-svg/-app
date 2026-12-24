package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomMathTest {

    @Test
    fun `普通竖图适配比例取宽高比例较小者`() {
        // 视图 1080×1920，图片 3000×4000（竖图）：整图完整显示要按高适配
        val fit = ZoomMath.fitScale(1080f, 1920f, 3000f, 4000f)
        assertEquals(1080f / 3000f, fit, 0.0001f)
        // 横图则按宽适配
        val fitWide = ZoomMath.fitScale(1080f, 1920f, 4000f, 3000f)
        assertEquals(1080f / 4000f, fitWide, 0.0001f)
    }

    @Test
    fun `长图适配比例很小但最大可放大到原生一比一以上`() {
        // 1080×12000 长图放进 1080×2400 的视图：fit = 0.2
        val fit = ZoomMath.fitScale(1080f, 2400f, 1080f, 12000f)
        assertEquals(0.2f, fit, 0.0001f)
        val max = ZoomMath.maxScale(fit)
        // 必须能放大到 1:1（scale=1）看清细节
        assertTrue("长图最大缩放应 >= 1:1，实际 $max", max >= 1f)
        assertTrue(max <= 4f)
        // 放大后相对初始比例是 5 倍左右
        assertTrue(ZoomMath.relativeZoom(max, fit) >= 4f)
    }

    @Test
    fun `小图和普通图最多放大四倍`() {
        val fitSmall = 0.2f // 4000px 小图放大显示：fit>1
        val max = ZoomMath.maxScale(2f)
        assertEquals(8f, max, 0.0001f) // 2 * 4
        assertEquals(4f, ZoomMath.maxScale(1f), 0.0001f)
        // 极大图 fit 极小（0.05）：最多 16 倍 fit，但不超过 1:1 标准
        assertEquals(0.8f, ZoomMath.maxScale(0.05f), 0.0001f)
    }

    @Test
    fun `长图双击放大到铺满宽度或二点五倍，再双击还原`() {
        val fit = 0.2f
        val widthFit = ZoomMath.fitWidthScale(1080f, 1080f) // 1.0
        val max = ZoomMath.maxScale(fit)
        val zoomed = ZoomMath.doubleTapScale(fit, fit, widthFit, max)
        assertEquals(1f, zoomed, 0.0001f) // 铺满宽度
        // 已放大后再双击 → 还原为整图适配
        assertEquals(fit, ZoomMath.doubleTapScale(zoomed, fit, widthFit, max), 0.0001f)
    }

    @Test
    fun `普通照片双击放大至少二点五倍`() {
        val fit = 0.5f
        val widthFit = ZoomMath.fitWidthScale(1080f, 2000f) // 0.54，略大于 fit
        // widthFit 没比 fit 大很多时用 2.5 倍
        val zoomed = ZoomMath.doubleTapScale(fit, fit, 0.54f, ZoomMath.maxScale(fit))
        assertEquals(1.25f, zoomed, 0.0001f)
        val zoomed2 = ZoomMath.doubleTapScale(0.54f, 0.5f, 0.54f, 3f)
        assertEquals(1.25f, zoomed2, 0.0001f)
    }

    @Test
    fun `内容比视图小时居中`() {
        // 内容显示宽 800 < 视图 1000 → 居中偏移 (1000-800)/2 = 100
        assertEquals(100f, ZoomMath.clampOffset(999f, 800f, 1000f, 1f), 0.001f)
        assertEquals(100f, ZoomMath.clampOffset(-500f, 800f, 1000f, 1f), 0.001f)
    }

    @Test
    fun `内容比视图大时不能拖出黑边`() {
        // 显示宽 2000 > 视图 1000：偏移只能落在 [-1000, 0]
        assertEquals(0f, ZoomMath.clampOffset(300f, 2000f, 1000f, 1f), 0.001f)
        assertEquals(-1000f, ZoomMath.clampOffset(-5000f, 2000f, 1000f, 1f), 0.001f)
        assertEquals(-400f, ZoomMath.clampOffset(-400f, 2000f, 1000f, 1f), 0.001f)
    }

    @Test
    fun `以焦点缩放时焦点下的内容点保持不动`() {
        // 原 scale=1, offset=0；焦点 x=300；放大到 2 倍后 offset 应为 -300（内容点 300 仍在视图 300 处）
        val newOffset = ZoomMath.focusOffset(0f, 300f, 1f, 2f)
        assertEquals(-300f, newOffset, 0.001f)
        // 验证：内容坐标 300 在视图上的位置 = 300*2 + (-300) = 300，不变
        assertEquals(300f, 300f * 2f + newOffset, 0.001f)
        // 缩小时对称
        val back = ZoomMath.focusOffset(-300f, 300f, 2f, 1f)
        assertEquals(0f, back, 0.001f)
    }

    @Test
    fun `相对缩放倍数与瓦片采样率`() {
        assertEquals(1f, ZoomMath.relativeZoom(0.2f, 0.2f), 0.001f)
        assertEquals(5f, ZoomMath.relativeZoom(1f, 0.2f), 0.001f)
        // 长图 fit=0.2：适配时底图采样率应让底图在适配尺寸下不放大：0.2*4=0.8<=1.1 → sample=4
        assertEquals(4, ZoomMath.baseSampleFor(0.2f))
        // 普通照片 fit=0.5：0.5*2=1.0<=1.1 → sample=2
        assertEquals(2, ZoomMath.baseSampleFor(0.5f))
        // fit=1（小图放大显示）：sample=1
        assertEquals(1, ZoomMath.baseSampleFor(1f))
        // 瓦片采样率：scale 很小时用大采样(低清)，放大后用 1（原生）
        assertEquals(1, ZoomMath.tileSample(1f))
        assertEquals(1, ZoomMath.tileSample(0.95f))
        assertEquals(2, ZoomMath.tileSample(0.5f))
        assertEquals(4, ZoomMath.tileSample(0.25f))
        // 适配尺寸（0.2）时底图已够清晰，不加载瓦片
        assertTrue(ZoomMath.canUseBase(0.2f, 4))
        // 放大到 1:1 时底图不够清晰，需要瓦片
        assertTrue(!ZoomMath.canUseBase(1f, 4))
    }
}
