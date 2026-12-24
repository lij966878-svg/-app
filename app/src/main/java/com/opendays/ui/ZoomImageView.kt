package com.opendays.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import com.opendays.core.ZoomMath
import java.io.File
import java.util.concurrent.Executors

/**
 * 图片 / 长图查看控件（替代原来的 ImageView + fitCenter）。
 *
 * 功能（对齐系统相册的看图手势）：
 *  - 双指捏合缩放（以两指中心为焦点）；
 *  - 单指拖动平移（放大后才生效，图片边缘不会被拖进屏幕内部）；
 *  - 双击：整图适配时放大到「铺满宽度」或 2.5 倍；已放大时还原成整张完整显示；
 *  - 放大后快速滑动带惯性（fling）；
 *  - 长图高清：放大到超过底图清晰度后，从原文件用 [BitmapRegionDecoder] 按 2 的幂采样率、
 *    512px 瓦片分块解码（LRU 缓存 8–32MB），永远不会把 1080×20000 这种长图整张解码进内存；
 *  - 任意图片（无论长图、横图、带 EXIF 旋转/镜像的照片）都走同一套缩放逻辑。
 *
 * 坐标约定（与 [ZoomMath] 一致）：
 *  - 内容坐标 = 原始图片「按 EXIF 方向摆正后」的像素坐标，宽高为 [Spec.contentWidth] × [Spec.contentHeight]；
 *  - 视图坐标 = 本控件像素坐标；
 *  - 显示变换：viewX = contentX * scale + transX，viewY = contentY * scale + transY。
 *
 * EXIF 方向处理：解码出的像素位图统一经 [bakeOrientation] 烘焙成「摆正后」的位图（整图底图与高清瓦片都适用）；
 * 瓦片解码时先把「摆正后的显示矩形」反推回原始像素矩形交给 RegionDecoder，再旋正回来。
 */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /**
     * 图片信息。
     *
     * @param rotationDegrees 顺时针旋转角度：0 / 90 / 180 / 270（对应 EXIF ORIENTATION_ROTATE_*）
     * @param flipHorizontal 摆正时是否先做水平翻转（对应 EXIF FLIP_HORIZONTAL / TRANSPOSE / TRANSVERSE）
     */
    data class Spec(
        val file: File,
        val rawWidth: Int,
        val rawHeight: Int,
        val rotationDegrees: Int = 0,
        val flipHorizontal: Boolean = false
    ) {
        /** 摆正后的显示宽度 */
        val contentWidth: Int
            get() = if (rotationDegrees == 90 || rotationDegrees == 270) rawHeight else rawWidth

        /** 摆正后的显示高度 */
        val contentHeight: Int
            get() = if (rotationDegrees == 90 || rotationDegrees == 270) rawWidth else rawHeight

        val hasOrientation: Boolean get() = rotationDegrees != 0 || flipHorizontal
    }

    /**
     * 一块已解码到内存的高清瓦片。
     * [left] [top] [right] [bottom] 是它在「摆正后的内容坐标」里覆盖的矩形（未乘 scale）。
     */
    private class Tile(
        val bitmap: Bitmap,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    /** 相对初始适配比例的缩放倍数变化（主线程）；整图适配时为 1 */
    var onZoomChanged: ((Float) -> Unit)? = null

    /** 单击回调（实况图：点一下暂停/继续） */
    var onTap: (() -> Unit)? = null

    private var spec: Spec? = null
    private var fitScale = 1f
    private var fitWidthScale = 1f
    private var maxScale = 4f
    private var scale = 1f
    private var transX = 0f
    private var transY = 0f
    private var baseSample = 1
    /** 是否已按当前 spec 在正确尺寸下算过适配比例（未算好前不响应缩放/双击） */
    private var layoutReady = false
    private var baseBitmap: Bitmap? = null
    private var regionDecoder: BitmapRegionDecoder? = null
    private var decoderReady = false

    // 瓦片缓存：key 由 sample 与「显示坐标」瓦片序号组成
    private val tileCache: LruCache<Long, Tile> = object : LruCache<Long, Tile>(tileCacheBytes()) {
        override fun sizeOf(key: Long, value: Tile): Int = maxOf(1, value.bitmap.byteCount)
    }
    private val loadingTiles = HashSet<Long>()
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    // 手势
    private val scaleDetector: ScaleGestureDetector
    private val gestureDetector: GestureDetector
    private val scroller = OverScroller(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var velocityTracker: VelocityTracker? = null
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var inScaleGesture = false
    private var flingBaseX = 0f
    private var flingBaseY = 0f

    init {
        isClickable = true
        isFocusable = true
        scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                if (!zoomReady()) return false
                scroller.forceFinished(true)
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val s = spec ?: return false
                val old = scale
                val target = (old * detector.scaleFactor).coerceIn(fitScale, maxScale)
                if (target == old) return true
                transX = ZoomMath.focusOffset(transX, detector.focusX, old, target)
                transY = ZoomMath.focusOffset(transY, detector.focusY, old, target)
                scale = target
                clampOffsets(s)
                invalidate()
                notifyZoom()
                return true
            }
        })
        gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onTap?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                handleDoubleTap(e.x, e.y)
                return true
            }
        })
    }

    // ------------------------------------------------------------------
    // 对外接口
    // ------------------------------------------------------------------

    /** 打开一张图片；释放上一张的缓存与底图，从 [newSpec] 重新解码。 */
    fun setImage(newSpec: Spec) {
        generation++
        tileCache.evictAll()
        loadingTiles.clear()
        baseBitmap?.let { if (!it.isRecycled) it.recycle() }
        baseBitmap = null
        regionDecoder = null
        decoderReady = false
        layoutReady = false
        spec = newSpec
        if (width <= 0 || height <= 0) {
            // 还没布局：等 onSizeChanged 里按控件尺寸算好适配比例后再解码，避免先按 1:1 解超长图
            invalidate()
            return
        }
        computeFit()
        resetToFitInternal()
        val gen = generation
        val sample = baseSample
        executor.execute {
            val decoder = newSpec.takeIf { !it.hasOrientation }?.let { s ->
                runCatching { BitmapRegionDecoder.newInstance(s.file.absolutePath, false) }.getOrNull()
            }
            val base = runCatching { decodeBase(newSpec, sample) }.getOrNull()
            notifyMain {
                if (gen != generation) {
                    base?.recycle()
                    return@notifyMain
                }
                regionDecoder = decoder
                decoderReady = true
                if (base != null) {
                    baseBitmap?.let { if (!it.isRecycled) it.recycle() }
                    baseBitmap = base
                }
                invalidate()
            }
        }
        invalidate()
    }

    /** 释放资源（Activity onDestroy 调用） */
    fun release() {
        generation++
        layoutReady = false
        executor.shutdownNow()
        tileCache.evictAll()
        loadingTiles.clear()
        baseBitmap?.let { if (!it.isRecycled) it.recycle() }
        baseBitmap = null
        regionDecoder = null
        decoderReady = false
        velocityTracker?.recycle()
        velocityTracker = null
        scroller.forceFinished(true)
        spec = null
    }

    /** 回到整张完整显示（不改变图片） */
    fun resetToFit() {
        if (spec == null) return
        scroller.forceFinished(true)
        resetToFitInternal()
        invalidate()
    }

    // ------------------------------------------------------------------
    // 适配 / 布局
    // ------------------------------------------------------------------

    private fun computeFit() {
        val s = spec ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f || s.contentWidth <= 0 || s.contentHeight <= 0) {
            layoutReady = false
            return
        }
        fitScale = ZoomMath.fitScale(vw, vh, s.contentWidth.toFloat(), s.contentHeight.toFloat())
        fitWidthScale = ZoomMath.fitWidthScale(vw, s.contentWidth.toFloat())
        maxScale = ZoomMath.maxScale(fitScale).coerceAtLeast(fitScale)
        baseSample = ZoomMath.baseSampleFor(fitScale)
        layoutReady = true
    }

    private fun resetToFitInternal() {
        val s = spec ?: return
        scale = fitScale
        transX = (width - s.contentWidth * scale) / 2f
        transY = (height - s.contentHeight * scale) / 2f
        notifyZoom()
    }

    private fun notifyZoom() {
        onZoomChanged?.invoke(ZoomMath.relativeZoom(scale, fitScale))
    }

    private fun clampOffsets(s: Spec) {
        transX = ZoomMath.clampOffset(transX, s.contentWidth.toFloat(), width.toFloat(), scale)
        transY = ZoomMath.clampOffset(transY, s.contentHeight.toFloat(), height.toFloat(), scale)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (spec == null || w <= 0 || h <= 0) return
        // 尺寸变化后重新算适配并重新解码（底图采样率与控件尺寸相关）
        setImage(spec!!)
    }

    // ------------------------------------------------------------------
    // 解码
    // ------------------------------------------------------------------

    /** 整图预览底图：按 [sample] 采样解码，再把 EXIF 方向烘焙进像素位图 → 摆正后的位图。 */
    private fun decodeBase(s: Spec, sample: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = runCatching { BitmapFactory.decodeFile(s.file.absolutePath, opts) }.getOrNull() ?: return null
        return runCatching { bakeOrientation(raw, s) }.getOrElse { raw }
    }

    /**
     * 把「原始像素位图」按 Spec 的翻转 + 旋转烘焙成摆正后的位图（90/270 时宽高互换）。
     * 变换顺序：先水平翻转（原始坐标系内），再顺时针旋转。
     */
    private fun bakeOrientation(raw: Bitmap, s: Spec): Bitmap {
        if (!s.hasOrientation) return raw
        val matrix = Matrix()
        if (s.flipHorizontal) matrix.postScale(-1f, 1f)
        if (s.rotationDegrees != 0) matrix.postRotate(s.rotationDegrees.toFloat())
        val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (out !== raw) raw.recycle()
        return out
    }

    /**
     * 把「摆正后的显示矩形」（内容坐标，整数、半开区间）反推回原始像素矩形。
     * 返回 intArrayOf(left, top, right, bottom)，均为 [0, raw] 内的整数。
     */
    private fun displayRectToRaw(s: Spec, dx0: Int, dy0: Int, dx1: Int, dy1: Int): IntArray {
        // 反旋转：display -> 翻转后坐标 (x', y')
        var x0: Int
        var x1: Int
        var y0: Int
        var y1: Int
        when (s.rotationDegrees) {
            90 -> { // dx = rawH - y', dy = x'
                x0 = dy0; x1 = dy1
                y0 = s.rawHeight - dx1; y1 = s.rawHeight - dx0
            }
            180 -> {
                x0 = s.rawWidth - dx1; x1 = s.rawWidth - dx0
                y0 = s.rawHeight - dy1; y1 = s.rawHeight - dy0
            }
            270 -> { // dx = y', dy = rawW - x'
                y0 = dx0; y1 = dx1
                x0 = s.rawWidth - dy1; x1 = s.rawWidth - dy0
            }
            else -> { x0 = dx0; x1 = dx1; y0 = dy0; y1 = dy1 }
        }
        // 反翻转：x' = rawW - rawX → rawX ∈ [rawW - x1, rawW - x0]
        if (s.flipHorizontal) {
            val n0 = s.rawWidth - x1
            val n1 = s.rawWidth - x0
            x0 = n0; x1 = n1
        }
        return intArrayOf(
            x0.coerceIn(0, s.rawWidth), y0.coerceIn(0, s.rawHeight),
            x1.coerceIn(0, s.rawWidth), y1.coerceIn(0, s.rawHeight)
        )
    }

    /**
     * 把「原始像素矩形」正向映射回摆正后的显示矩形（与 [displayRectToRaw] 互逆）。
     */
    private fun rawRectToDisplay(s: Spec, l: Int, t: Int, r: Int, b: Int): IntArray {
        var x0 = l; var x1 = r; var y0 = t; var y1 = b
        if (s.flipHorizontal) {
            val n0 = s.rawWidth - x1
            val n1 = s.rawWidth - x0
            x0 = n0; x1 = n1
        }
        return when (s.rotationDegrees) {
            90 -> intArrayOf(s.rawHeight - y1, x0, s.rawHeight - y0, x1)
            180 -> intArrayOf(s.rawWidth - x1, s.rawHeight - y1, s.rawWidth - x0, s.rawHeight - y0)
            270 -> intArrayOf(y0, s.rawWidth - x1, y1, s.rawWidth - x0)
            else -> intArrayOf(x0, y0, x1, y1)
        }
    }

    /**
     * 解码一个高清瓦片（后台线程）。
     *
     * @param displayX/displayY/displaySize 瓦片在「摆正后的内容坐标」下的矩形（未采样像素，已对齐到 displaySize 网格）
     * @return 摆正后的瓦片（位图 + 它实际覆盖的内容矩形）；失败返回 null
     */
    private fun decodeTile(
        s: Spec,
        decoder: BitmapRegionDecoder,
        sample: Int,
        displayX: Int,
        displayY: Int,
        displaySize: Int
    ): Tile? {
        // 1) 显示矩形 → 原始像素矩形（并夹到图片范围内）
        val rawRect = displayRectToRaw(s, displayX, displayY, displayX + displaySize, displayY + displaySize)
        var l = rawRect[0]; var t = rawRect[1]; var r = rawRect[2]; var b = rawRect[3]
        if (r <= l || b <= t) return null
        if (r <= l || b <= t) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = runCatching {
            decoder.decodeRegion(Rect(l, t, r, b), opts)
        }.getOrNull() ?: return null
        val baked = runCatching { bakeOrientation(raw, s) }.getOrElse { raw }
        // 3) 实际解码的原始矩形 → 显示矩形：位图按采样缩小的倍数 = 实际原始宽 / 位图宽（通常就是 sample），
        //    用解码前的精确原始矩形反推显示矩形，再映射到位图自身像素，确保不同方向都能对齐且不拉伸。
        val d = rawRectToDisplay(s, l, t, r, b)
        // 位图实际大小可能因 Odd 尺寸与采样取整略小于理论值：缩放系数取宽高各自的实际比例
        val dispW = (d[2] - d[0]).toFloat()
        val dispH = (d[3] - d[1]).toFloat()
        if (dispW <= 0f || dispH <= 0f) return null
        return Tile(baked, d[0].toFloat(), d[1].toFloat(), d[2].toFloat(), d[3].toFloat())
    }

    private fun requestTile(s: Spec, gen: Int, decoder: BitmapRegionDecoder, sample: Int, tileIndexX: Int, tileIndexY: Int) {
        val key = tileKey(sample, tileIndexX, tileIndexY)
        if (tileCache.get(key) != null || key in loadingTiles) return
        loadingTiles.add(key)
        val displaySize = TILE_PX * sample
        val displayX = tileIndexX * displaySize
        val displayY = tileIndexY * displaySize
        executor.execute {
            val tile = runCatching { decodeTile(s, decoder, sample, displayX, displayY, displaySize) }.getOrNull()
            notifyMain {
                loadingTiles.remove(key)
                if (gen == generation && tile != null && !tile.bitmap.isRecycled) {
                    tileCache.put(key, tile)
                    invalidate()
                } else {
                    tile?.bitmap?.recycle()
                }
            }
        }
    }

    private fun tileKey(sample: Int, indexX: Int, indexY: Int): Long {
        val ix = indexX.toLong() and 0xFFFFF
        val iy = indexY.toLong() and 0xFFFFF
        return (sample.toLong() shl 44) or (ix shl 22) or iy
    }

    private fun notifyMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        val s = spec ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()

        // 1) 整图底图（已摆正；覆盖整个内容矩形）
        val base = baseBitmap
        if (base != null && !base.isRecycled) {
            val dst = RectF(transX, transY, transX + s.contentWidth * scale, transY + s.contentHeight * scale)
            canvas.drawBitmap(base, null, dst, paint)
        }

        // 2) 底图清晰度不够时（放大到超过底图分辨率），按可见区域加载高清瓦片
        if (ZoomMath.canUseBase(scale, baseSample)) return
        val decoder = regionDecoder
        if (decoder == null || !decoderReady) return
        val sample = ZoomMath.tileSample(scale)
        val displayTile = TILE_PX * sample
        val left = ((0f - transX) / scale).coerceIn(0f, s.contentWidth.toFloat())
        val top = ((0f - transY) / scale).coerceIn(0f, s.contentHeight.toFloat())
        val right = ((vw - transX) / scale).coerceIn(0f, s.contentWidth.toFloat())
        val bottom = ((vh - transY) / scale).coerceIn(0f, s.contentHeight.toFloat())
        if (right <= left || bottom <= top) return
        val gen = generation
        val maxTx = (s.contentWidth - 1) / displayTile
        val maxTy = (s.contentHeight - 1) / displayTile
        var ty = (top / displayTile).toInt().coerceAtLeast(0)
        while (ty <= maxTy) {
            val rectY = ty * displayTile
            if (rectY >= bottom) break
            var tx = (left / displayTile).toInt().coerceAtLeast(0)
            while (tx <= maxTx) {
                val rectX = tx * displayTile
                if (rectX >= right) break
                val key = tileKey(sample, tx, ty)
                val tile = tileCache.get(key)
                if (tile != null && !tile.bitmap.isRecycled) {
                    val dst = RectF(
                        tile.left * scale + transX,
                        tile.top * scale + transY,
                        tile.right * scale + transX,
                        tile.bottom * scale + transY
                    )
                    canvas.drawBitmap(tile.bitmap, null, dst, paint)
                } else {
                    requestTile(s, gen, decoder, sample, tx, ty)
                }
                tx++
            }
            ty++
        }
    }

    // ------------------------------------------------------------------
    // 手势
    // ------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val s = spec ?: return false
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                inScaleGesture = false
                dragging = false
                scroller.forceFinished(true)
                lastX = event.x
                lastY = event.y
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain()
                velocityTracker?.addMovement(event)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                inScaleGesture = true
                dragging = false
                scroller.forceFinished(true)
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                if (!inScaleGesture && event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (!dragging && kotlin.math.abs(dx) + kotlin.math.abs(dy) > touchSlop) dragging = true
                    if (dragging && scale > fitScale) {
                        transX += dx
                        transY += dy
                        clampOffsets(s)
                        invalidate()
                    }
                }
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_UP -> {
                velocityTracker?.let { vt ->
                    vt.addMovement(event)
                    if (dragging && scale > fitScale) {
                        vt.computeCurrentVelocity(1000)
                        val vx = vt.xVelocity
                        val vy = vt.yVelocity
                        if (kotlin.math.abs(vx) > MIN_FLING_VELOCITY || kotlin.math.abs(vy) > MIN_FLING_VELOCITY) {
                            startFling(s, vx, vy)
                        }
                    }
                }
                dragging = false
                velocityTracker?.recycle()
                velocityTracker = null
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun startFling(s: Spec, vx: Float, vy: Float) {
        val minX = (width - s.contentWidth * scale).coerceAtMost(0f)
        val minY = (height - s.contentHeight * scale).coerceAtMost(0f)
        if (minX >= 0f && minY >= 0f) return
        flingBaseX = transX
        flingBaseY = transY
        scroller.fling(0, 0, vx.toInt(), vy.toInt(), minX.toInt(), 0, minY.toInt(), 0)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            val s = spec
            if (s != null) {
                transX = flingBaseX + scroller.currX
                transY = flingBaseY + scroller.currY
                clampOffsets(s)
                invalidate()
            }
            postInvalidateOnAnimation()
        }
    }

    private fun handleDoubleTap(x: Float, y: Float) {
        val s = spec ?: return
        if (!zoomReady()) return
        val target = ZoomMath.doubleTapScale(scale, fitScale, fitWidthScale, maxScale)
        if (target <= fitScale * 1.001f) {
            resetToFitInternal()
            invalidate()
            return
        }
        val old = scale
        transX = ZoomMath.focusOffset(transX, x, old, target)
        transY = ZoomMath.focusOffset(transY, y, old, target)
        scale = target
        clampOffsets(s)
        invalidate()
        notifyZoom()
    }

    /** 控件已有尺寸，且适配比例已按当前 spec 算好 */
    private fun zoomReady(): Boolean {
        val s = spec ?: return false
        return layoutReady && width > 0 && height > 0 && fitScale > 0f && s.contentWidth > 0 && s.contentHeight > 0
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        release()
    }

    private companion object {
        const val TILE_PX = 512
        const val MIN_FLING_VELOCITY = 250f

        fun tileCacheBytes(): Int =
            (Runtime.getRuntime().maxMemory() / 10).toInt().coerceIn(8 * 1024 * 1024, 32 * 1024 * 1024)
    }
}
