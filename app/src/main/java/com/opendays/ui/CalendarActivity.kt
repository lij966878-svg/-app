package com.opendays.ui

import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.MonthGrid
import com.opendays.databinding.ActivityCalendarBinding
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 日历月视图。
 *
 * 对应原版 com.clover.daysmatter.p019ui.activity.CalendarActivity，但去掉：
 * 农历节日标记、节气、黄历、月相、日程拖拽 —— 只保留「看某天有什么事件」。
 */
class CalendarActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCalendarBinding
    private val viewModel: CalendarViewModel by viewModels()

    private val cellAdapter = CalendarAdapter { cell ->
        viewModel.selectDay(cell.cell.year, cell.cell.month, cell.cell.day)
    }
    private val dayAdapter = DayEventAdapter { item ->
        startActivity(DetailActivity.intent(this, item.entity.eventId))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCalendarBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.calendar_title)

        // 7 列固定，6 行由数据保证
        binding.gridDays.layoutManager = GridLayoutManager(this, MonthGrid.COLS)
        binding.gridDays.adapter = cellAdapter
        binding.gridDays.itemAnimator = null // 切月时不闪

        binding.listDayEvents.layoutManager = LinearLayoutManager(this)
        binding.listDayEvents.adapter = dayAdapter
        binding.listDayEvents.isNestedScrollingEnabled = false

        binding.btnPrevMonth.setOnClickListener { viewModel.previousMonth() }
        binding.btnNextMonth.setOnClickListener { viewModel.nextMonth() }
        binding.btnToday.setOnClickListener { viewModel.goToToday() }
        binding.fabAdd.setOnClickListener { openEdit(null) }
        binding.emptyDayHint.setOnClickListener { openEdit(null) }

        observe()
    }

    // ---------------------------------------------------------------

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    if (!state.loaded) return@collect

                    binding.tvMonthTitle.text = state.title
                    binding.tvMonthSummary.text = String.format(
                        Locale.CHINA,
                        getString(R.string.calendar_month_summary_fmt),
                        state.monthEventCount
                    )

                    cellAdapter.submitList(state.cells)

                    binding.tvSelectedDay.text = state.selectedDayLabel
                    dayAdapter.submitList(state.selectedDayEvents)

                    val empty = state.selectedDayEvents.isEmpty()
                    binding.emptyDayHint.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.listDayEvents.visibility = if (empty) View.GONE else View.VISIBLE
                }
            }
        }
    }

    private fun openEdit(eventId: String?) {
        startActivity(EditActivity.intent(this, eventId))
    }

    // ---------------------------------------------------------------

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onResume() {
        super.onResume()
        // 从编辑页返回后让日历回到今天，避免还停在旧月份
        if (intent.getBooleanExtra(EXTRA_REFRESH, false)) {
            viewModel.goToToday()
            intent.removeExtra(EXTRA_REFRESH)
        }
    }

    companion object {
        private const val EXTRA_REFRESH = "extra_refresh"

        fun intent(context: android.content.Context): Intent =
            Intent(context, CalendarActivity::class.java)
    }
}
