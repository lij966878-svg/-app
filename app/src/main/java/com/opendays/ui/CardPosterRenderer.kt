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

        // 1) 暖木色背景：和详情页的 wood_texture 木纹底同色系（竖向渐变 + 木板拼缝 + 木纹细线）
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(Color.parseColor("#D6AD76"), Color.parseColor("#C99D63"), Color.parseColor("#B88A52")),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        // 木板拼缝（3 条竖缝，对应 360dp 宽里的 3 块木板）
        val seamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#33745430")
            strokeWidth = 6f
        }
        val plank = w / 3f
        for (i in 1..2) {
            val x = plank * i + (i - 1) * 22f
            canvas.drawLine(x, 0f, x, h, seamPaint)
        }
        // 木纹细线：每条木板内 3 条略微弯曲的深色纹路
        val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A6B4A24")
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        val grainPath = Path()
        for (board in 0 until 3) {
            for (g in 0 until 3) {
                val gx = board * plank + 46f + g * 82f
                grainPath.reset()
                grainPath.moveTo(gx, 0f)
                var y = 0f
                while (y < h) {
                    grainPath.quadTo(gx + 14f, y + h / 8f, gx, y + h / 4f)
                    y += h / 4f
                }
                canvas.drawPath(grainPath, grainPaint)
            }
        }

        // 2) 顶部小标题
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 255, 255)
            textSize = 46f
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.1f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("倒数日", w / 2f, 250f, brandPaint)

        // 3) 白色大卡片
        val cardLeft = 72f
        val cardRight = w - 72f
        val cardTop = 360f
        val cardBottom = 1310f
        val corner = 52f
        val cardRect = RectF(cardLeft, cardTop, cardRight, cardBottom)
        // 卡片投影（两层，手绘更接近真实 elevation）
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(38, 0, 0, 0) }
        canvas.drawRoundRect(RectF(cardLeft - 4f, cardTop + 12f, cardRight + 4f, cardBottom + 18f), corner + 6f, corner + 6f, shadow)
        val shadow2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(28, 0, 0, 0) }
        canvas.drawRoundRect(RectF(cardLeft - 10f, cardTop + 24f, cardRight + 10f, cardBottom + 40f), corner + 12f, corner + 12f, shadow2)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRoundRect(cardRect, corner, corner, cardPaint)

        // 4) 顶部彩色标题条（只圆上两角）
        val bandHeight = 196f
        val footHeight = 150f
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
        // 7) 底部浅灰日期条 + 日期行（和页面一样：浅灰底、灰字、圆角底边）
        val footRect = RectF(cardLeft, cardBottom - footHeight, cardRight, cardBottom)
        val footBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6F4F0") }
        canvas.save()
        canvas.clipRect(cardLeft, cardBottom - footHeight, cardRight, cardBottom)
        canvas.drawRoundRect(RectF(cardLeft, cardTop, cardRight, cardBottom), corner, corner, footBg)
        canvas.restore()
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D8CDBA")
            strokeWidth = 3f
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 10f), 0f)
        }
        canvas.drawLine(cardLeft + 36f, cardBottom - footHeight, cardRight - 36f, cardBottom - footHeight, dashPaint)
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A8A8E")
            textSize = 54f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        drawCenteredIn(canvas, data.footer, w / 2f, cardBottom - footHeight / 2f, footerPaint)

        // 8) 附加信息（农历/重复）小字，在卡片下方居中
        val extraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 255, 255)
            textSize = 46f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val extras = listOfNotNull(data.lunarLine, data.repeatLine).filter { it.isNotBlank() }
        extras.forEachIndexed { i, line ->
            canvas.drawText(line, w / 2f, cardBottom + 130f + i * 76f, extraPaint)
        }

        // 9) 底部水印
        val footerBrand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 255, 255, 255)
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
