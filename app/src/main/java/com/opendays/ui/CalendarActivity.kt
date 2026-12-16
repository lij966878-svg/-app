package com.opendays.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opendays.R
import com.opendays.core.Holidays
import com.opendays.databinding.ActivityCalendarBinding
import kotlinx.coroutines.launch

/**
 * 新版日历页：木纹背景 + 白色圆角面板 + 7 列月历块（上月 / 本月 / 下月）。
 *
 * 顶部有：返回、标题「倒数日 · 日历」、右上角设置（管理日历事件）；
 * 筛选行：来源（首页事件）、目标日、里程碑、重复；
 * 格子内展示：公历日、农历、周六/周日、阳历/阴历节日、我的事件胶囊。
 */
class CalendarActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCalendarBinding
    private val viewModel: CalendarViewModel by viewModels()

    private val monthAdapter = CalendarMonthAdapter { cell -> showDayDetail(cell) }
    private var scrolledToCurrent = false

    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // 从管理页返回后刷新筛选与显示
        refreshFilterUi()
        viewModel.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCalendarBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Android 15 edge-to-edge：给顶部加状态栏 inset
        ViewCompat.setOnApplyWindowInsetsListener(binding.content) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, bars.top, v.paddingRight, bars.bottom)
            insets
        }

        binding.listMonths.layoutManager = LinearLayoutManager(this)
        binding.listMonths.adapter = monthAdapter
        binding.listMonths.itemAnimator = null

        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.btnCalendarSettings.setOnClickListener {
            settingsLauncher.launch(CalendarSettingsActivity.intent(this))
        }
        binding.btnToday.setOnClickListener {
            viewModel.goToToday()
            scrolledToCurrent = false
        }

        binding.rowSource.setOnClickListener { showSourcePicker() }
        binding.rowFilterTarget.setOnClickListener {
            CalendarPrefs.setFilterTarget(this, !CalendarPrefs.filterTarget(this))
            refreshFilterUi()
            viewModel.refresh()
        }
        binding.rowFilterMilestone.setOnClickListener {
            CalendarPrefs.setFilterMilestone(this, !CalendarPrefs.filterMilestone(this))
            refreshFilterUi()
            viewModel.refresh()
        }
        binding.rowFilterRepeat.setOnClickListener {
            CalendarPrefs.setFilterRepeat(this, !CalendarPrefs.filterRepeat(this))
            refreshFilterUi()
            viewModel.refresh()
        }

        observe()
    }

    override fun onResume() {
        super.onResume()
        refreshFilterUi()
        viewModel.refresh()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    if (!state.loaded) return@collect
                    monthAdapter.submitList(state.months)
                    if (!scrolledToCurrent && state.months.isNotEmpty()) {
                        scrolledToCurrent = true
                        val lm = binding.listMonths.layoutManager as? LinearLayoutManager
                        lm?.scrollToPositionWithOffset(
                            state.currentIndex.coerceIn(0, state.months.lastIndex), 0
                        )
                    }
                    binding.tvSource.text = getString(
                        when (state.source) {
                            CalendarSource.HOME -> R.string.calendar_source_home
                            CalendarSource.PINNED -> R.string.calendar_source_pinned
                        }
                    )
                }
            }
        }
    }

    private fun refreshFilterUi() {
        binding.ivFilterTarget.setImageResource(
            if (CalendarPrefs.filterTarget(this)) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
        binding.ivFilterMilestone.setImageResource(
            if (CalendarPrefs.filterMilestone(this)) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
        binding.ivFilterRepeat.setImageResource(
            if (CalendarPrefs.filterRepeat(this)) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
        binding.tvSource.text = getString(
            when (CalendarPrefs.source(this)) {
                CalendarSource.HOME -> R.string.calendar_source_home
                CalendarSource.PINNED -> R.string.calendar_source_pinned
            }
        )
    }

    private fun showSourcePicker() {
        val current = CalendarPrefs.source(this)
        val labels = arrayOf(
            getString(R.string.calendar_source_home),
            getString(R.string.calendar_source_pinned)
        )
        val index = if (current == CalendarSource.HOME) 0 else 1
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.calendar_source_home)
            .setSingleChoiceItems(labels, index) { dialog, which ->
                CalendarPrefs.setSource(
                    this,
                    if (which == 0) CalendarSource.HOME else CalendarSource.PINNED
                )
                refreshFilterUi()
                viewModel.refresh()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showDayDetail(cell: CalendarViewModel.CellUi) {
        lifecycleScope.launch {
            val detail = viewModel.dayDetail(cell.year, cell.month, cell.day)
            val message = buildString {
                append(detail.dateLabel).append("\n")
                append(detail.lunarLabel).append("\n")
                detail.solarFestival?.let { append("阳历节日：").append(it).append("\n") }
                detail.lunarFestival?.let { append("农历节日：").append(it).append("\n") }
                append("\n")
                if (detail.events.isEmpty()) {
                    append(getString(R.string.calendar_day_dialog_no_events))
                } else {
                    detail.events.forEach { append("· ").append(it).append("\n") }
                }
            }
            MaterialAlertDialogBuilder(this@CalendarActivity)
                .setTitle("${cell.month}月${cell.day}日")
                .setMessage(message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.fab_add) { _, _ -> openEdit(null) }
                .show()
        }
    }

    private fun openEdit(eventId: String?) {
        startActivity(EditActivity.intent(this, eventId))
    }

    companion object {
        fun intent(context: android.content.Context): Intent =
            Intent(context, CalendarActivity::class.java)
    }
}
