package com.opendays.core

/**
 * 图片缩放/平移的纯数学规则（不依赖 Android，便于单元测试）。
 *
 * 约定：
 *  - 内容坐标 = 图片像素坐标（长图原生分辨率或解码位图像素）；
 *  - 视图坐标 = View 的像素坐标；
 *  - 显示变换：viewX = contentX * scale + transX，viewY = contentY * scale + transY；
 *  - fitScale：整张图刚好完整显示在视图内的缩放比例（初始比例，也就是最小比例）；
 *  - 相对缩放倍数 = scale / fitScale（界面角标显示的就是它）。
 */
object ZoomMath {

    /** 相对初始适配比例，最多可放大到几倍（普通图片） */
    const val MAX_RELATIVE_ZOOM = 4f

    /** 整张图刚好完整显示在视图内时的缩放比例 */
    fun fitScale(viewW: Float, viewH: Float, contentW: Float, contentH: Float): Float {
        if (viewW <= 0f || viewH <= 0f || contentW <= 0f || contentH <= 0f) return 1f
        return minOf(viewW / contentW, viewH / contentH)
    }

    /** 放大到宽度刚好铺满视图时的比例：长图双击时一次到「铺满宽度」，文字才看得清 */
    fun fitWidthScale(viewW: Float, contentW: Float): Float {
        if (viewW <= 0f || contentW <= 0f) return 1f
        return viewW / contentW
    }

    /**
     * 最大缩放比例：
     *  - 普通照片：至少能放大到初始适配比例的 4 倍；
     *  - 长图：初始适配比例很小，允许一直放大到原生像素 1:1（scale = 1）附近，方便看清细节；
     *  - 小图：最多 4 倍，避免毫无意义地放大很多倍。
     */
    fun maxScale(fitScale: Float): Float {
        if (fitScale <= 0f) return 1f
        return maxOf(fitScale * MAX_RELATIVE_ZOOM, minOf(1f, fitScale * 16f))
    }

    /** 双击后的目标比例：未放大时放大到「铺满宽度」或 2.5 倍；已放大时回到整图适配 */
    fun doubleTapScale(current: Float, fitScale: Float, widthFitScale: Float, maxScale: Float): Float {
        if (current > fitScale * 1.15f) return fitScale
        val mid = if (widthFitScale > fitScale * 1.2f) widthFitScale else fitScale * 2.5f
        return mid.coerceIn(fitScale, maxScale)
    }

    /**
     * 把某一轴上的平移量夹在合法范围内：
     *  - 内容比视图小：居中；
     *  - 内容比视图大：内容边缘不能进入视图内部（不能拖出黑边）。
     */
    fun clampOffset(offset: Float, contentSize: Float, viewSize: Float, scale: Float): Float {
        val display = contentSize * scale
        return if (display <= viewSize) {
            (viewSize - display) / 2f
        } else {
            offset.coerceIn(viewSize - display, 0f)
        }
    }

    /**
     * 以视图上的 [focusX] 为焦点缩放：缩放前后焦点下的同一个内容点保持在焦点位置。
     * @return 新的平移量（尚未 clamp）
     */
    fun focusOffset(offset: Float, focusX: Float, oldScale: Float, newScale: Float): Float {
        if (oldScale <= 0f || oldScale == newScale) return offset
        val contentAtFocus = (focusX - offset) / oldScale
        return focusX - contentAtFocus * newScale
    }

    /** 相对初始适配比例的缩放倍数（UI 角标用） */
    fun relativeZoom(scale: Float, fitScale: Float): Float {
        if (fitScale <= 0f) return 1f
        return scale / fitScale
    }

    /**
     * 长图分块解码：根据当前 scale 选择 2 的幂采样率，让每个 512px 瓦片在屏幕上的显示尺寸约等于 512px，
     * 既不会过度解码（内存小），也不会糊。
     */
    fun tileSample(scale: Float, maxSample: Int = 16): Int {
        var sample = 1
        while (sample < maxSample && scale * sample < 0.9f) sample *= 2
        return sample
    }

    /** 当前 scale 下是否直接画低分辨率底图就够清晰（否则画原生分辨率瓦片） */
    fun canUseBase(scale: Float, baseSample: Int): Boolean {
        if (baseSample <= 0) return false
        return scale <= 1f / baseSample * 1.05f
    }

    /**
     * 整图适配时底图的采样率：取满足 `fitScale * sample <= 1.1` 的最大 2 的幂采样率。
     *
     * 含义：底图在「整图适配」的显示尺寸下不被放大（每个位图像素最多对应 1.1 个屏幕像素），
     * 既清晰又省内存——长图 1080×12000 在手机上适配显示时底图只有 270×3000 左右，而不是整张解码。
     */
    fun baseSampleFor(fitScale: Float): Int {
        if (fitScale <= 0f) return 1
        var sample = 1
        while (sample < 16 && fitScale * (sample * 2) <= 1.1f) sample *= 2
        return sample
    }
}
