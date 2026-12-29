package com.opendays.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.opendays.core.CardText
import com.opendays.core.FormatHelper
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

/**
 * 「存为图片 / 分享」用的卡片海报渲染器：用 Canvas 直接画出和详情页一致的卡片
 * （深夜蓝渐变背景 + 顶部彩色标题条 + 大数字 + 日期行），输出高清 PNG。
 *
 * 为什么单独画而不是截屏 View：
 *  - 输出尺寸稳定（1080×1920 分享长图比例），不受当前屏幕分辨率/深色模式影响；
 *  - 包含完整卡片，不依赖界面测量；保存/分享都复用同一张图。
 */
object CardPosterRenderer {

    /** 输出图片宽高（9:16 长图，适合微信/朋友圈/小红书分享） */
    const val WIDTH = 1080
    const val HEIGHT = 1920

    /** 卡片内容（纯数据，便于从事件构造） */
    data class PosterData(
        val headline: String,
        val numberText: String,
        val footer: String,
        val bandColor: Int,
        val lunarLine: String? = null,
        val repeatLine: String? = null
    )

    /**
     * 把动态照片式「大卡片」画到一张位图。
     *
     * @param bandColor 标题条颜色：倒数/今天用蓝色，已过用橙色（与列表卡片一致）
     */
    fun render(data: PosterData): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()

        // 1) 深夜蓝渐变背景
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(Color.parseColor("#1D4268"), Color.parseColor("#173459"), Color.parseColor("#0E2238")),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        // 两个柔光圆
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(20, 255, 255, 255) }
        canvas.drawCircle(w - 40f, 160f, 230f, glow)
        canvas.drawCircle(120f, h - 80f, 300f, glow)

        // 2) 顶部小标题（品牌感，不是必需但让成品图更完整）
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 234, 242, 255)
            textSize = 44f
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("倒数日", w / 2f, 250f, brandPaint)

        // 3) 白色大卡片
        val cardLeft = 72f
        val cardRight = w - 72f
        val cardTop = 360f
        val cardBottom = 1290f
        val cardRect = RectF(cardLeft, cardTop, cardRight, cardBottom)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRoundRect(cardRect, 52f, 52f, cardPaint)

        // 4) 顶部彩色标题条（只圆上两角）
        val bandHeight = 190f
        val bandPath = Path().apply {
            addRoundRect(RectF(cardLeft, cardTop, cardRight, cardTop + bandHeight + 60f), 52f, 52f, Path.Direction.CW)
            // 把下沿拉直：再画一个矩形覆盖底部圆角
            addRect(cardLeft, cardTop + bandHeight, cardRight, cardTop + bandHeight + 60f, Path.Direction.CW)
        }
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = data.bandColor }
        canvas.save()
        canvas.clipRect(cardLeft, cardTop, cardRight, cardTop + bandHeight)
        canvas.drawPath(bandPath, bandPaint)
        canvas.restore()

        // 5) 标题条文字
        val headlineSize = fitTextSize(data.headline, cardRight - cardLeft - 80f, 72f, 40f)
        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = headlineSize
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        drawCenteredIn(canvas, data.headline, (cardLeft + cardRight) / 2f, cardTop + bandHeight / 2f, headlinePaint)

        // 6) 大数字
        val numberSize = CardText.numberTextSizeSp(data.numberText) * 3.4f
        val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1C1C1E")
            textSize = numberSize
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val numberCenterY = cardTop + bandHeight + (cardBottom - cardTop - bandHeight) * 0.42f
        drawCenteredIn(canvas, data.numberText, w / 2f, numberCenterY, numberPaint)

        // 7) 底部日期行
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A8A8E")
            textSize = 54f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        drawCenteredIn(canvas, data.footer, w / 2f, cardBottom - 96f, footerPaint)

        // 8) 附加信息（农历/重复）小字，在卡片下方居中
        val extraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 234, 242, 255)
            textSize = 46f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val extras = listOfNotNull(data.lunarLine, data.repeatLine).filter { it.isNotBlank() }
        extras.forEachIndexed { i, line ->
            canvas.drawText(line, w / 2f, cardBottom + 120f + i * 76f, extraPaint)
        }

        // 9) 底部水印
        val footerBrand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 234, 242, 255)
            textSize = 40f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("OpenDays · 倒数日", w / 2f, h - 150f, footerBrand)
        return bitmap
    }

    /** 根据文本长度收缩字号，保证标题条一行放得下 */
    private fun fitTextSize(text: String, maxWidth: Float, startSp: Float, minSp: Float): Float {
        val paint = Paint().apply { textSize = startSp }
        var size = startSp
        while (size > minSp && paint.measureText(text) > maxWidth) {
            size -= 2f
            paint.textSize = size
        }
        return size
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
     * 把「事件 + 今天」组装成海报数据。
     *
     * @param lunar 农历行文字（可空）
     * @param repeat 重复说明（可空）
     */
    fun buildPosterData(
        headline: String,
        state: FormatHelper.State,
        dayCount: Long,
        dueDate: Calendar,
        bandColor: Int,
        lunar: String?,
        repeat: String?
    ): PosterData = PosterData(
        headline = headline,
        numberText = CardText.numberText(state, dayCount),
        footer = CardText.footer(state, dueDate),
        bandColor = bandColor,
        lunarLine = lunar,
        repeatLine = repeat
    )
}
