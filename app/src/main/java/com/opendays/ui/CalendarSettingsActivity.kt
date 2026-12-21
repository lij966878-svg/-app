package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.opendays.App
import com.opendays.R
import com.opendays.core.FormatHelper
import com.opendays.core.DayTicker
import com.opendays.core.EventSchedule
import com.opendays.databinding.ActivityCalendarSettingsBinding
import com.opendays.databinding.ItemCalendarManageBinding
import com.opendays.data.dueCalendar
import com.opendays.data.endCalendar
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 管理日历事件（对应参考图一）。
 *
 * 每行：勾选圆点 + 事件名（还有/已经）+ 右侧蓝色/橙色「N 天」块。
 * 取消勾选的事件不再显示在日历格子里；底部「全选」一键全选。
 */
class CalendarSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCalendarSettingsBinding
    private val adapter = ManageAdapter { item -> toggle(item) }

    private var items: List<ManageItem> = emptyList()

    data class ManageItem(
        val eventId: String,
        val label: String,
        val days: Long,
        /** true = 未来（蓝色），false = 已过（橙色） */
        val upcoming: Boolean,
        val checked: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCalendarSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.content.applyVerticalInsets()
        applySystemBarIcons(whiteOnTopBar = true)

        binding.listManageEvents.layoutManager = LinearLayoutManager(this)
        binding.listManageEvents.adapter = adapter

        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.btnDone.setOnClickListener { finish() }
        binding.rowSelectAll.setOnClickListener { selectAll() }

        loadItems()
    }

    private fun loadItems() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    // 管理页同时列出倒数日事件和在日历里新建的「仅日历」事件
                    (application as App).repository.observeCalendarActive(),
                    DayTicker.todayStarts()
                ) { events, dayStartMillis ->
                    events to DayTicker.toCalendar(dayStartMillis)
                }.collectLatest { (events, today) ->
                    val hidden = CalendarPrefs.hiddenIds(this@CalendarSettingsActivity)
                    items = events.map { e ->
                        val due = EventSchedule.displayDue(
                            dueDate = e.dueCalendar(),
                            type = e.repeat,
                            interval = e.interval,
                            lunar = e.lunarCalendar,
                            today = today
                        )
                        val state = FormatHelper.resolveState(
                            dueDate = due,
                            endDate = EventSchedule.displayEnd(
                                dueDate = e.dueCalendar(),
                                endDate = e.endCalendar(),
                                hasEndDate = e.hasEndDate,
                                type = e.repeat,
                                displayDue = due
                            ),
                            hasEndDate = e.hasEndDate,
                            today = today
                        )
                        val suffix = when (state) {
                            FormatHelper.State.TODAY -> getString(R.string.calendar_suffix_today)
                            FormatHelper.State.UPCOMING -> getString(R.string.calendar_suffix_upcoming)
                            FormatHelper.State.PASSED,
                            FormatHelper.State.ACCUMULATED -> getString(R.string.calendar_suffix_passed)
                        }
                        val days = FormatHelper.dayCount(due, today, e.includeDueDate)
                        ManageItem(
                            eventId = e.eventId,
                            label = if (e.calendarOnly) {
                                getString(R.string.calendar_manage_calendar_only_label, e.name)
                            } else {
                                e.name + suffix
                            },
                            days = days,
                            upcoming = state == FormatHelper.State.UPCOMING ||
                                    state == FormatHelper.State.TODAY,
                            checked = e.eventId !in hidden
                        )
                    }
                    adapter.submitList(items)
                    updateSelectAllIcon()
                }
            }
        }
    }

    private fun toggle(item: ManageItem) {
        val hidden = CalendarPrefs.hiddenIds(this).toMutableSet()
        if (item.eventId in hidden) hidden.remove(item.eventId) else hidden.add(item.eventId)
        CalendarPrefs.setHiddenIds(this, hidden)
        items = items.map {
            if (it.eventId == item.eventId) it.copy(checked = item.eventId !in hidden) else it
        }
        adapter.submitList(items)
        updateSelectAllIcon()
    }

    private fun selectAll() {
        val allChecked = items.isNotEmpty() && items.all { it.checked }
        val hidden = if (allChecked) items.map { it.eventId }.toSet() else emptySet()
        CalendarPrefs.setHiddenIds(this, hidden)
        items = items.map { it.copy(checked = !allChecked) }
        adapter.submitList(items)
        updateSelectAllIcon()
    }

    private fun updateSelectAllIcon() {
        val allChecked = items.isNotEmpty() && items.all { it.checked }
        binding.ivSelectAll.setImageResource(
            if (allChecked) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
    }

    private class ManageAdapter(
        private val onToggle: (ManageItem) -> Unit
    ) : ListAdapter<ManageItem, ManageAdapter.Holder>(Diff) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemCalendarManageBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(getItem(position))
        }

        inner class Holder(
            private val binding: ItemCalendarManageBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(item: ManageItem) {
                binding.ivCheck.setImageResource(
                    if (item.checked) R.drawable.ic_check_on else R.drawable.ic_check_off
                )
                binding.tvManageName.text = item.label
                binding.tvDaysNumber.text = item.days.toString()
                binding.tvDaysNumber.setBackgroundResource(
                    if (item.upcoming) R.drawable.bg_days_blue_start
                    else R.drawable.bg_days_orange_start
                )
                binding.tvDaysUnit.setBackgroundResource(
                    if (item.upcoming) R.drawable.bg_days_blue_end
                    else R.drawable.bg_days_orange_end
                )
                binding.root.setOnClickListener { onToggle(item) }
            }
        }

        private object Diff : DiffUtil.ItemCallback<ManageItem>() {
            override fun areItemsTheSame(oldItem: ManageItem, newItem: ManageItem): Boolean =
                oldItem.eventId == newItem.eventId

            override fun areContentsTheSame(oldItem: ManageItem, newItem: ManageItem): Boolean =
                oldItem == newItem
        }
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, CalendarSettingsActivity::class.java)
    }
}
