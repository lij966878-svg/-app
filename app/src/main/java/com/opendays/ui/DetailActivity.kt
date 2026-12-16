package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.DayTicker
import com.opendays.core.EventSchedule
import com.opendays.core.DurationFormat
import com.opendays.core.FormatHelper
import com.opendays.core.LunarCalendar
import com.opendays.core.RepeatResolver
import com.opendays.data.EventEntity
import com.opendays.data.dueCalendar
import com.opendays.data.endCalendar
import com.opendays.databinding.ActivityDetailBinding
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * 事件详情。
 *
 * 对应原版 DetailActivity，去掉：分享图、换背景、换颜色、海报生成。
 *
 * 精确时间事件会启动一个 1 秒刷新的倒计时，
 * onStop 里必须停掉，否则后台常驻耗电。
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

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.detail_title)

        binding.appBar.applyTopInset()
        binding.root.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = false)

        eventId = intent.getStringExtra(EXTRA_EVENT_ID).orEmpty()

        binding.btnEdit.setOnClickListener { openEdit() }
        binding.btnPin.setOnClickListener { togglePin() }
        binding.btnDelete.setOnClickListener { confirmDelete() }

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

    private fun render(e: EventEntity) {
        val today = DateHelper.todayZero()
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

        // 大数字 / 今天
        val isToday = state == FormatHelper.State.TODAY
        binding.tvDayCount.text = if (isToday) {
            getString(R.string.detail_today)
        } else {
            FormatHelper.dayCount(due, today, e.includeDueDate).toString()
        }
        binding.tvDayUnit.visibility = if (isToday) View.GONE else View.VISIBLE

        binding.tvHeadline.text = FormatHelper.headline(
            title = e.name,
            state = state,
            includeDueDate = e.includeDueDate
        )

        binding.tvDateLine.text = FormatHelper.dateLine(
            dueDate = due,
            endDate = end,
            hasEndDate = e.hasEndDate,
            lunar = e.lunarCalendar,
            today = today
        )

        // 农历行
        if (e.lunarCalendar) {
            binding.tvLunarLine.visibility = View.VISIBLE
            binding.tvLunarLine.text = String.format(
                Locale.CHINA,
                getString(R.string.detail_lunar_fmt),
                LunarCalendar.from(due).fullText()
            )
        } else {
            binding.tvLunarLine.visibility = View.GONE
        }

        // 重复行
        if (e.repeat != RepeatResolver.RepeatType.NONE) {
            binding.tvRepeatLine.visibility = View.VISIBLE
            binding.tvRepeatLine.text = repeatLabel(this, e.repeat, e.interval)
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
            DurationFormat.relative(e.createAt - System.currentTimeMillis()),
            DurationFormat.relative(e.lastModified - System.currentTimeMillis())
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
            DurationFormat.countdown(target)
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
            .setMessage(String.format(Locale.CHINA, getString(R.string.detail_delete_message_fmt), e.name))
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
