package com.opendays.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.opendays.R
import com.opendays.core.CardText
import com.opendays.core.FormatHelper
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

/**
 * 「存为图片 / 分享」用的分享卡片海报渲染器。
 *
 * 版式对齐常见倒数日 App 的分享长图（1200×1329）：
 *
 *   ┌──────────────────────────────────────────┐
 *   │  粉色波点底 + 顶部品牌标题（衬线粗体）        │  ← 顶部区 252px
 *   │  ────  TODAY 2027 · 01 · 02  ────        │
 *   │  ┌────────────────────────────────────┐  │
 *   │  │  彩色标题条：在一起已经                  │  │  ← 卡片 252..1117
 *   │  ├────────────────────────────────────┤  │
 *   │  │                                    │  │
 *   │  │              41                    │  │  ← 超大天数（深灰）
 *   │  │                                    │  │
 *   │  │        起始日：2026-11-22 星期日      │  │  ← 灰色日期行
 *   │  └────────────────────────────────────┘  │
 *   │   [本应用图标] 倒数日 · OpenDays            │  ← 底部品牌区 212px
 *   └──────────────────────────────────────────┘
 *
 * 所有元素都用固定坐标 + 实测字体度量居中：上下留白接近对称（顶部 252px / 底部 212px），
 * 大数字在「标题条下沿 ~ 日期行上沿」之间垂直居中，不再出现字被卡片/水印盖住的问题。
 * 底部品牌使用本应用自己的图标（ic_launcher）与自己的名字（倒数日 · OpenDays）。
 */
object CardPosterRenderer {

    /** 输出图片宽高（与参考分享图一致：1200×1329） */
    const val WIDTH = 1200
    const val HEIGHT = 1329

    // 颜色（取自参考分享图）
    private const val COLOR_BG = 0xFFF4BFC5.toInt()
    private const val COLOR_DOT = 0xFFF6D3D9.toInt()
    private const val COLOR_BRAND_TITLE = 0xFFE37487.toInt()
    private const val COLOR_BAND = 0xFFF68191.toInt()
    private const val COLOR_NUMBER = 0xFF404040.toInt()
    private const val COLOR_DATE = 0xFF909090.toInt()

    // 布局尺寸（px，画布宽 1200）
    private const val CARD_LEFT = 94f
    private const val CARD_RIGHT = 1106f
    private const val CARD_TOP = 252f
    private const val CARD_BOTTOM = 1117f
    private const val CARD_RADIUS = 34f
    private const val BAND_HEIGHT = 175f
    private const val TITLE_CENTER_Y = 118f
    private const val SUBTITLE_CENTER_Y = 198f
    private const val SUBTITLE_LINE_LEFT = 175f
    private const val SUBTITLE_LINE_RIGHT = 1024f

    /** 本应用品牌（顶部英文名 / 底部中文名 · 英文名） */
    private const val BRAND_TITLE = "OpenDays"
    private const val BRAND_TEXT = "倒数日 · OpenDays"

    /** 卡片内容（纯数据，便于从事件构造） */
    data class PosterData(
        val headline: String,
        val numberText: String,
        val footer: String,
        /** 顶部日期行，如 `TODAY 2027 · 01 · 02`（保存当天） */
        val todayLine: String
    )

    /**
     * 把事件画成分享长图位图（在后台线程调用；调用方负责在保存/分享后 recycle）。
     *
     * @param context 用于读取本应用自己的桌面图标（ic_launcher）作为底部封面
     */
    fun render(context: Context, data: PosterData): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()

        // 1) 粉色底
        canvas.drawColor(COLOR_BG)

        // 2) 波点：两套行交错排列（行距 74.5，列距 136，奇数行错开 68），圆点半径 20.5
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_DOT }
        val dotRadius = 20.5f
        val colPitch = 136f
        val rowPitch = 74.5f
        var row = 0
        var cy = 22f
        while (cy - dotRadius < h) {
            val offset = if (row % 2 == 0) 22f else 22f + colPitch / 2f
            var cx = offset
            while (cx - dotRadius < w) {
                canvas.drawCircle(cx, cy, dotRadius, dotPaint)
                cx += colPitch
            }
            cy += rowPitch
            row++
        }

        // 3) 顶部品牌标题（衬线粗体，深粉）
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BRAND_TITLE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = 92f
        }
        fitTextSize(titlePaint, BRAND_TITLE, 880f, 92f, 48f)
        drawCenteredIn(canvas, BRAND_TITLE, w / 2f, TITLE_CENTER_Y, titlePaint)

        // 4) 顶部日期行：左右两条白线 + 中间白色衬线字
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = 40f
        }
        fitTextSize(subtitlePaint, data.todayLine, 640f, 40f, 26f)
        drawCenteredIn(canvas, data.todayLine, w / 2f, SUBTITLE_CENTER_Y, subtitlePaint)
        val halfText = subtitlePaint.measureText(data.todayLine) / 2f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
        }
        val gap = 36f
        val leftLineEnd = w / 2f - halfText - gap
        if (leftLineEnd > SUBTITLE_LINE_LEFT + 24f) {
            canvas.drawLine(SUBTITLE_LINE_LEFT, SUBTITLE_CENTER_Y, leftLineEnd, SUBTITLE_CENTER_Y, linePaint)
        }
        val rightLineStart = w / 2f + halfText + gap
        if (rightLineStart < SUBTITLE_LINE_RIGHT - 24f) {
            canvas.drawLine(rightLineStart, SUBTITLE_CENTER_Y, SUBTITLE_LINE_RIGHT, SUBTITLE_CENTER_Y, linePaint)
        }

        // 5) 白色大卡片 + 柔和投影（阴影只向下/向外扩散，不遮挡卡片内容）
        val cardRect = RectF(CARD_LEFT, CARD_TOP, CARD_RIGHT, CARD_BOTTOM)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 1..6) {
            shadowPaint.color = Color.argb(9, 150, 60, 75)
            val spread = i * 2.4f
            canvas.drawRoundRect(
                RectF(CARD_LEFT - spread * 0.5f, CARD_TOP + 6f, CARD_RIGHT + spread * 0.5f, CARD_BOTTOM + 8f + spread),
                CARD_RADIUS + spread, CARD_RADIUS + spread, shadowPaint
            )
        }
        val cardPath = Path().apply {
            addRoundRect(cardRect, CARD_RADIUS, CARD_RADIUS, Path.Direction.CW)
        }
        canvas.drawPath(cardPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

        // 6) 顶部彩色标题条（只圆上两角：用卡片路径裁切后画矩形）
        val bandBottom = CARD_TOP + BAND_HEIGHT
        canvas.save()
        canvas.clipPath(cardPath)
        canvas.drawRect(CARD_LEFT, CARD_TOP, CARD_RIGHT, bandBottom, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_BAND })
        canvas.restore()

        // 7) 标题条文字（白字粗体，自动缩放到卡片宽度内）
        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 62f
        }
        fitTextSize(headlinePaint, data.headline, CARD_RIGHT - CARD_LEFT - 96f, 62f, 32f)
        drawCenteredIn(canvas, data.headline, w / 2f, CARD_TOP + BAND_HEIGHT / 2f + 3f, headlinePaint)

        // 8) 大数字：在「标题条下沿 ~ 日期行」之间垂直居中（中心 y = 718，与参考图一致）
        val dateCenterY = CARD_BOTTOM - 92f
        val numberCenterY = (bandBottom + dateCenterY) / 2f - 8f
        val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_NUMBER
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = CardText.posterNumberSizePx(data.numberText)
        }
        fitTextSize(numberPaint, data.numberText, CARD_RIGHT - CARD_LEFT - 140f, numberPaint.textSize, 110f)
        drawCenteredIn(canvas, data.numberText, w / 2f, numberCenterY, numberPaint)

        // 9) 卡片底部灰色日期行（居中，自动缩放保证不超出卡片）
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_DATE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textSize = 40f
        }
        fitTextSize(datePaint, data.footer, CARD_RIGHT - CARD_LEFT - 100f, 40f, 24f)
        drawCenteredIn(canvas, data.footer, w / 2f, dateCenterY, datePaint)

        // 10) 底部品牌行：本应用自己的图标（桌面图标 ic_launcher） + 「倒数日 · OpenDays」
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 58f
            setShadowLayer(5f, 0f, 2f, Color.argb(55, 150, 70, 85))
        }
        fitTextSize(brandPaint, BRAND_TEXT, 760f, 58f, 34f)
        val textWidth = brandPaint.measureText(BRAND_TEXT)
        val iconSize = 118f
        val iconGap = 22f
        val totalWidth = iconSize + iconGap + textWidth
        val startX = (w - totalWidth) / 2f
        val brandCenterY = (CARD_BOTTOM + h) / 2f
        val icon = loadAppIcon(context, iconSize.toInt())
        canvas.drawBitmap(icon, startX, brandCenterY - iconSize / 2f - 2f, null)
        if (icon !== appIconCache) icon.recycle()
        val metrics = brandPaint.fontMetrics
        val baseline = brandCenterY - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(BRAND_TEXT, startX + iconSize + iconGap, baseline, brandPaint)

        return bitmap
    }

    /** 解码后的桌面图标缓存（按需缩放），避免每次保存都重新解码 */
    @Volatile
    private var appIconCache: Bitmap? = null

    /** 读取本应用自己的桌面图标（ic_launcher），inScaled=false 保证按原始像素取到最高清版本 */
    private fun loadAppIcon(context: Context, size: Int): Bitmap {
        val cached = appIconCache
        if (cached != null && !cached.isRecycled && cached.width == size) return cached
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val raw = BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher, opts)
            ?: return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val scaled = if (raw.width == size) raw else Bitmap.createScaledBitmap(raw, size, size, true).also {
            if (raw !== it) raw.recycle()
        }
        appIconCache = scaled
        return scaled
    }

    /** 根据文本长度收缩字号，保证单行放得下 */
    private fun fitTextSize(paint: Paint, text: String, maxWidth: Float, startSize: Float, minSize: Float) {
        var size = startSize
        paint.textSize = size
        while (size > minSize && paint.measureText(text) > maxWidth) {
            size -= 2f
            paint.textSize = size
        }
    }

    /** 以 (cx, cy) 为中心绘制单行文字（垂直按字形度量居中） */
    private fun drawCenteredIn(canvas: Canvas, text: String, cx: Float, cy: Float, paint: Paint) {
        val metrics = paint.fontMetrics
        val baseline = cy - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(text, cx, baseline, paint)
    }

    // ------------------------------------------------------------------
    // 保存到系统相册
    // ------------------------------------------------------------------

    /** 保存结果：相册里的 Uri（失败为 null）与错误信息 */
    data class SaveResult(val uri: Uri?, val error: String? = null)

    /**
     * 把位图保存到系统相册（Pictures/OpenDays），不依赖存储权限：
     *  - Android 10+（API 29+）走 MediaStore，无需任何权限；
     *  - Android 9 及以下写入公共 Pictures 目录后通知媒体库扫描。
     *
     * @param displayName 文件名（如 倒数日_在一起_20261229_162549.png）
     */
    fun saveToGallery(context: Context, bitmap: Bitmap, displayName: String): SaveResult {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/OpenDays")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val uri = resolver.insert(collection, values) ?: return SaveResult(null, "无法创建相册条目")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        out.flush()
                    } ?: throw IllegalStateException("无法打开输出流")
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                    SaveResult(uri)
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "OpenDays")
                if (!dir.exists() && !dir.mkdirs()) return SaveResult(null, "无法创建目录")
                val file = File(dir, displayName)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                }
                // 通知媒体扫描，让系统相册立刻能看到
                runCatching {
                    android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
                }
                SaveResult(android.net.Uri.fromFile(file))
            }
        } catch (e: Exception) {
            SaveResult(null, e.message ?: "未知错误")
        }
    }

    /**
     * 把「事件 + 今天」组装成分享图数据。
     *
     * @param today 保存当天（顶部 TODAY 日期行用）
     */
    fun buildPosterData(
        headline: String,
        state: FormatHelper.State,
        dayCount: Long,
        dueDate: Calendar,
        today: Calendar = Calendar.getInstance()
    ): PosterData = PosterData(
        headline = headline,
        numberText = CardText.numberText(state, dayCount),
        footer = CardText.footer(state, dueDate),
        todayLine = CardText.todayLine(today)
    )
}
