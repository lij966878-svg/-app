package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.R
import com.opendays.core.CardText
import com.opendays.core.DateHelper
import com.opendays.core.DayTicker
import com.opendays.core.EventSchedule
import com.opendays.core.FormatHelper
import com.opendays.core.LunarCalendar
import com.opendays.core.RepeatResolver
import com.opendays.data.EventEntity
import com.opendays.data.dueCalendar
import com.opendays.data.endCalendar
import com.opendays.databinding.ActivityDetailBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 事件卡片详情页（点击倒数日列表里的卡片 / 首页大卡 / 日历里事件条目进入）。
 *
 * 参考常见倒数日应用的大卡片样式：
 *   顶部彩色标题条（在一起已经 / 距离考试 / 今天是…）
 *   + 中间超大天数数字
 *   + 底部「起始日：2026-11-22 星期日」
 * 背景用本应用自己的深夜蓝渐变（bg_record_page），没有照搬木纹。
 *
 * 功能：存为图片（把卡片生成 PNG 保存到系统相册 Pictures/OpenDays）、分享、编辑、移入回收站、置顶。
 * 精确时间事件会启动一个 1 秒刷新的倒计时，onStop 里停掉。
 */
class DetailActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_EVENT_ID = "com.opendays.ui.extra.DETAIL_EVENT_ID"
        private const val TICK_MS = 1000L

        fun intent(context: Context, eventId: String): Intent =
            Intent(context, DetailActivity::class.java).putExtra(EXTRA_EVENT_ID, eventId)
    }

    private lateinit var binding: ActivityDetailBinding
    private val repository by lazy { (application as App).repository }
    private val handler = Handler(Looper.getMainLooper())

    private var event: EventEntity? = null
    private var eventId: String = ""
    private var saving = false

    /** 精确时间事件的实时倒计时；非精确事件为 null */
    private val ticker = object : Runnable {
        override fun run() {
            renderCountdown()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.root.applyVerticalInsets()
        applySystemBarIcons(whiteOnTopBar = true)

        eventId = intent.getStringExtra(EXTRA_EVENT_ID).orEmpty()

        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.btnEdit.setOnClickListener { openEdit() }
        binding.btnPin.setOnClickListener { togglePin() }
        binding.btnDelete.setOnClickListener { confirmDelete() }
        binding.btnSaveImage.setOnClickListener { saveImage() }
        binding.btnShare.setOnClickListener { shareImage() }

        load()
        observeDayChange()
    }

    /** 页面停留跨过零点时，自动重算天数（过去 +1、未来 -1） */
    private fun observeDayChange() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DayTicker.todayStarts().collect { _ ->
                    event?.let { render(it) }
                }
            }
        }
    }

    // ---------------------------------------------------------------

    private fun load() {
        if (eventId.isEmpty()) {
            Snackbar.make(binding.root, R.string.detail_not_found, Snackbar.LENGTH_LONG).show()
            finish()
            return
        }
        lifecycleScope.launch {
            val loaded = runCatching { repository.get(eventId) }.getOrNull()
            if (loaded == null) {
                Snackbar.make(binding.root, R.string.detail_not_found, Snackbar.LENGTH_LONG).show()
                finish()
                return@launch
            }
            event = loaded
            render(loaded)
        }
    }

    /** 当前应展示的「due / end / state」三元组（跨零点、重复事件都用它重算） */
    private class Snapshot(
        val due: Calendar,
        val end: Calendar?,
        val state: FormatHelper.State,
        val dayCount: Long
    )

    private fun snapshot(e: EventEntity, today: Calendar = DateHelper.todayZero()): Snapshot {
        val due = EventSchedule.displayDue(
            dueDate = e.dueCalendar(),
            type = e.repeat,
            interval = e.interval,
            lunar = e.lunarCalendar,
            today = today
        )
        val end = EventSchedule.displayEnd(
            dueDate = e.dueCalendar(),
            endDate = e.endCalendar(),
            hasEndDate = e.hasEndDate,
            type = e.repeat,
            displayDue = due
        )
        val state = FormatHelper.resolveState(
            dueDate = due,
            endDate = end,
            hasEndDate = e.hasEndDate,
            today = today
        )
        val days = FormatHelper.dayCount(due, today, e.includeDueDate)
        return Snapshot(due, end, state, days)
    }

    private fun render(e: EventEntity) {
        val snap = snapshot(e)

        // 标题条：距离X / X已经 / 今天是X / 累计X（沿用既有文案，保证与列表/小组件一致）
        val headline = FormatHelper.headline(
            title = e.name,
            state = snap.state,
            includeDueDate = e.includeDueDate
        )
        binding.tvHeadline.text = headline

        // 标题条颜色：倒数/今天 = 蓝；已过/累计 = 橙（与列表卡片头部一致）
        val bandColorRes = when (snap.state) {
            FormatHelper.State.UPCOMING, FormatHelper.State.TODAY -> R.color.card_header_upcoming
            FormatHelper.State.PASSED, FormatHelper.State.ACCUMULATED -> R.color.card_header_past
        }
        (binding.tvHeadline.background as? GradientDrawable)?.let { gd ->
            gd.setColor(ContextCompat.getColor(this, bandColorRes))
        }

        // 大数字 / 今天
        binding.tvDayCount.text = CardText.numberText(snap.state, snap.dayCount)
        binding.tvDayCount.setTextSize(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            CardText.numberTextSizeSp(binding.tvDayCount.text.toString())
        )
        binding.tvDayCount.setTextColor(
            if (snap.state == FormatHelper.State.TODAY) ContextCompat.getColor(this, bandColorRes)
            else android.graphics.Color.parseColor("#FF1C1C1E")
        )

        // 底部日期行：起始日：2026-11-22 星期日
        binding.tvDateLine.text = CardText.footer(snap.state, snap.due)

        // 区间事件的结束日
        if (e.hasEndDate && snap.end != null) {
            binding.tvEndLine.visibility = View.VISIBLE
            binding.tvEndLine.text = CardText.endDateLine(snap.end)
        } else {
            binding.tvEndLine.visibility = View.GONE
        }

        // 农历胶囊
        if (e.lunarCalendar) {
            binding.tvLunarLine.visibility = View.VISIBLE
            binding.tvLunarLine.text = String.format(
                Locale.CHINA,
                getString(R.string.detail_lunar_fmt),
                LunarCalendar.from(snap.due).fullText()
            )
        } else {
            binding.tvLunarLine.visibility = View.GONE
        }

        // 重复胶囊
        val repeatText = repeatLabel(this, e.repeat, e.interval)
        if (e.repeat != RepeatResolver.RepeatType.NONE && !repeatText.isNullOrBlank()) {
            binding.tvRepeatLine.visibility = View.VISIBLE
            binding.tvRepeatLine.text = repeatText
        } else {
            binding.tvRepeatLine.visibility = View.GONE
        }

        // 精确时间倒计时
        binding.tvCountdown.visibility = if (e.isPrecise) View.VISIBLE else View.GONE
        if (e.isPrecise) startTicker() else stopTicker()

        // 元信息
        binding.tvMeta.text = String.format(
            Locale.CHINA,
            getString(R.string.detail_meta_fmt),
            com.opendays.core.DurationFormat.relative(e.createAt - System.currentTimeMillis()),
            com.opendays.core.DurationFormat.relative(e.lastModified - System.currentTimeMillis())
        )

        binding.btnPin.text = getString(
            if (e.alwaysOnTop) R.string.detail_action_unpin else R.string.detail_action_pin
        )
    }

    private fun renderCountdown() {
        val e = event ?: return
        if (!e.isPrecise) return
        val due = EventSchedule.displayDue(
            dueDate = e.dueCalendar(),
            type = e.repeat,
            interval = e.interval,
            lunar = e.lunarCalendar
        )
        // 目标时刻 = 当天 0 点 + 精确偏移
        val target = due.timeInMillis + e.preciseTimeOffset
        binding.tvCountdown.text = String.format(
            Locale.CHINA,
            getString(R.string.detail_countdown_fmt),
            com.opendays.core.DurationFormat.countdown(target)
        )
    }

    // ---------------------------------------------------------------

    private fun startTicker() {
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun stopTicker() {
        handler.removeCallbacks(ticker)
    }

    private fun openEdit() {
        event?.let { startActivity(EditActivity.intent(this, it.eventId)) }
    }

    private fun togglePin() {
        val e = event ?: return
        val next = !e.alwaysOnTop
        lifecycleScope.launch {
            runCatching { repository.setOnTop(e.eventId, next) }
                .onSuccess {
                    event = e.copy(alwaysOnTop = next)
                    binding.btnPin.text = getString(
                        if (next) R.string.detail_action_unpin else R.string.detail_action_pin
                    )
                }
                .onFailure {
                    Snackbar.make(binding.root, R.string.detail_save_failed, Snackbar.LENGTH_LONG).show()
                }
        }
    }

    private fun confirmDelete() {
        val e = event ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.detail_delete_title)
            .setMessage(String.format(Locale.CHINA, getString(R.string.detail_delete_message_fmt), 30))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.detail_action_delete) { _, _ ->
                lifecycleScope.launch {
                    runCatching { repository.moveToTrash(e.eventId) }
                        .onSuccess { finish() }
                        .onFailure {
                            Snackbar.make(binding.root, R.string.detail_save_failed, Snackbar.LENGTH_LONG).show()
                        }
                }
            }
            .show()
    }

    // ------------------------------------------------------------------
    // 存为图片 / 分享
    // ------------------------------------------------------------------

    /**
     * 把当前事件卡片渲染成 PNG 并保存到系统相册（Pictures/OpenDays）。
     * Android 10+ 走 MediaStore 不需要任何存储权限；Android 9 及以下写公共目录 + 媒体扫描。
     */
    private fun saveImage() {
        val e = event ?: return
        if (saving) return
        saving = true
        Snackbar.make(binding.root, R.string.detail_saving_image, Snackbar.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = renderPoster(e)
                    try {
                        val fileName = CardText.exportFileName(e.name)
                        CardPosterRenderer.saveToGallery(this@DetailActivity, bitmap, fileName)
                    } finally {
                        bitmap.recycle()
                    }
                }.getOrElse { CardPosterRenderer.SaveResult(null, it.message) }
            }
            saving = false
            if (result.uri != null) {
                Snackbar.make(binding.root, R.string.detail_saved_to_gallery, Snackbar.LENGTH_LONG).show()
            } else {
                Snackbar.make(
                    binding.root,
                    getString(R.string.detail_save_image_failed) + (result.error?.let { "：$it" } ?: ""),
                    Snackbar.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * 分享：生成卡片 PNG 到 cacheDir/share，经 FileProvider 以 content:// 分享给其它应用（微信/QQ/相册等）。
     */
    private fun shareImage() {
        val e = event ?: return
        if (saving) return
        saving = true
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(cacheDir, "share").apply { mkdirs() }
                    val out = File(dir, "opendays-card-${e.eventId.take(8)}.png")
                    val bitmap = renderPoster(e)
                    try {
                        FileOutputStream(out).use { stream ->
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                            stream.flush()
                        }
                    } finally {
                        bitmap.recycle()
                    }
                    out
                }.getOrNull()
            }
            saving = false
            if (file == null || !file.exists()) {
                Snackbar.make(binding.root, R.string.detail_save_image_failed, Snackbar.LENGTH_LONG).show()
                return@launch
            }
            val uri = runCatching {
                FileProvider.getUriForFile(this@DetailActivity, "$packageName.fileprovider", file)
            }.getOrNull()
            if (uri == null) {
                Snackbar.make(binding.root, R.string.detail_share_unavailable, Snackbar.LENGTH_LONG).show()
                return@launch
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching {
                startActivity(Intent.createChooser(send, getString(R.string.detail_share_chooser_title)))
            }.onFailure {
                Snackbar.make(binding.root, R.string.detail_share_unavailable, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    /** 按当前事件生成与页面一致的海报位图（在后台线程调用） */
    private fun renderPoster(e: EventEntity): Bitmap {
        val today = DateHelper.todayZero()
        val snap = snapshot(e, today)
        val headline = FormatHelper.headline(
            title = e.name,
            state = snap.state,
            includeDueDate = e.includeDueDate
        )
        val bandColor = ContextCompat.getColor(
            this,
            when (snap.state) {
                FormatHelper.State.UPCOMING, FormatHelper.State.TODAY -> R.color.card_header_upcoming
                FormatHelper.State.PASSED, FormatHelper.State.ACCUMULATED -> R.color.card_header_past
            }
        )
        val lunar = if (e.lunarCalendar) {
            String.format(Locale.CHINA, getString(R.string.detail_lunar_fmt), LunarCalendar.from(snap.due).fullText())
        } else null
        val repeat = if (e.repeat != RepeatResolver.RepeatType.NONE) repeatLabel(this, e.repeat, e.interval) else null
        val data = CardPosterRenderer.buildPosterData(
            headline = headline,
            state = snap.state,
            dayCount = snap.dayCount,
            dueDate = snap.due,
            bandColor = bandColor,
            lunar = lunar,
            repeat = repeat
        )
        return CardPosterRenderer.render(data)
    }

    // ---------------------------------------------------------------

    override fun onResume() {
        super.onResume()
        // 从编辑页返回时重新拉一次
        if (::binding.isInitialized && event != null) load()
    }

    override fun onStop() {
        super.onStop()
        stopTicker()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
