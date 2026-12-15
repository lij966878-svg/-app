package com.opendays.ui

import android.os.Bundle
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.tabs.TabLayout
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.LunarCalendar
import com.opendays.databinding.ActivityCalculatorBinding
import java.util.Calendar
import java.util.Locale

/**
 * 日期计算器。
 *
 * 两种模式（对应原版 DateCalculateActivity）：
 *   1. 日期间隔 —— 两个日期差多少天，附带年月周天拆分
 *   2. 日期推算 —— 某日期 +N 天 / -N 天
 */
class CalculatorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCalculatorBinding

    private var startDate: Calendar = DateHelper.todayZero()
    private var endDate: Calendar = DateHelper.todayZero()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCalculatorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.calculator_title)

        startDate = DateHelper.todayZero()
        endDate = (DateHelper.todayZero().clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 100) }

        setupTabs()
        setupPickers()
        setupOffset()
        recompute()
    }

    private fun setupTabs() {
        binding.tabMode.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val interval = tab.position == 0
                binding.groupInterval.visibility = if (interval) android.view.View.VISIBLE else android.view.View.GONE
                binding.groupOffset.visibility = if (interval) android.view.View.GONE else android.view.View.VISIBLE
                recompute()
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    private fun setupPickers() {
        binding.btnStartDate.setOnClickListener { pick(isStart = true) }
        binding.btnEndDate.setOnClickListener { pick(isStart = false) }

        binding.btnBaseDate.setOnClickListener {
            val picker = MaterialDatePicker.Builder.datePicker()
                .setTitleText(R.string.calculator_pick_base)
                .setSelection(startDate.timeInMillis)
                .build()
            picker.addOnPositiveButtonClickListener { millis ->
                startDate = Calendar.getInstance().apply {
                    timeInMillis = millis
                    DateHelper.zeroTime(this)
                }
                recompute()
            }
            picker.show(supportFragmentManager, "base_date")
        }
    }

    private fun pick(isStart: Boolean) {
        val current = if (isStart) startDate else endDate
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(if (isStart) R.string.calculator_pick_start else R.string.calculator_pick_end)
            .setSelection(current.timeInMillis)
            .build()
        picker.addOnPositiveButtonClickListener { millis ->
            val cal = Calendar.getInstance().apply {
                timeInMillis = millis
                DateHelper.zeroTime(this)
            }
            if (isStart) startDate = cal else endDate = cal
            recompute()
        }
        picker.show(supportFragmentManager, if (isStart) "start_date" else "end_date")
    }

    private fun setupOffset() {
        binding.btnOffsetMinus.setOnClickListener {
            binding.etOffsetDays.setText(
                ((binding.etOffsetDays.text?.toString()?.toIntOrNull() ?: 0) - 1).toString()
            )
            recompute()
        }
        binding.btnOffsetPlus.setOnClickListener {
            binding.etOffsetDays.setText(
                ((binding.etOffsetDays.text?.toString()?.toIntOrNull() ?: 0) + 1).toString()
            )
            recompute()
        }
        binding.etOffsetDays.addTextChangedListener(
            object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = recompute()
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            }
        )
    }

    // ---------------------------------------------------------------

    private fun recompute() {
        if (!::binding.isInitialized) return

        val intervalMode = binding.tabMode.selectedTabPosition == 0

        if (intervalMode) {
            binding.btnStartDate.text = DateHelper.format(startDate, DateHelper.DateStyle.CN_FULL)
            binding.btnEndDate.text = DateHelper.format(endDate, DateHelper.DateStyle.CN_FULL)

            val days = DateHelper.daysBetween(startDate, endDate)
            val absDays = kotlin.math.abs(days)
            val direction = when {
                days > 0 -> getString(R.string.calculator_after)
                days < 0 -> getString(R.string.calculator_before)
                else -> getString(R.string.calculator_same_day)
            }

            binding.tvIntervalResult.text = String.format(
                Locale.CHINA, getString(R.string.calculator_interval_fmt), absDays, direction
            )

            // 年月周天拆分（原版 DateHelper.breakdown 的能力）
            val breakdown = DateHelper.breakdown(startDate, endDate)
            binding.tvIntervalBreakdown.text = breakdown.firstOrNull().orEmpty()
            binding.tvIntervalBreakdown.visibility =
                if (breakdown.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE

            binding.tvIntervalLunar.text = String.format(
                Locale.CHINA,
                getString(R.string.calculator_lunar_fmt),
                LunarCalendar.from(startDate).shortText(),
                LunarCalendar.from(endDate).shortText()
            )
        } else {
            binding.btnBaseDate.text = DateHelper.format(startDate, DateHelper.DateStyle.CN_FULL)
            val offset = binding.etOffsetDays.text?.toString()?.toIntOrNull() ?: 0
            val result = (startDate.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }

            binding.tvOffsetResult.text = String.format(
                Locale.CHINA,
                getString(R.string.calculator_offset_fmt),
                DateHelper.format(result, DateHelper.DateStyle.CN_FULL),
                DateHelper.weekdayName(result)
            )
            binding.tvOffsetLunar.text = String.format(
                Locale.CHINA,
                getString(R.string.calculator_lunar_single_fmt),
                LunarCalendar.from(result).fullText()
            )
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
