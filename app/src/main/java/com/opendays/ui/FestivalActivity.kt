package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.DayTicker
import com.opendays.core.FestivalMatcher
import com.opendays.core.Holidays
import com.opendays.core.RepeatResolver
import com.opendays.data.EventEntity
import com.opendays.databinding.ActivityFestivalBinding
import com.opendays.databinding.ItemFestivalBinding
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * 节日推荐页：按距离今天由近到远列出即将到来的节日。
 *
 *  - 点击未加入的节日：一键添加为每年重复的事件；
 *  - 已经在倒数日/日历里存在的同名节日显示「已加入」，不会重复添加；
 *  - 页面打开期间跨过零点，剩余天数自动刷新。
 */
class FestivalActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFestivalBinding
    private val repository by lazy { (application as App).repository }

    data class Row(
        val occurrence: Holidays.Occurrence,
        val added: Boolean
    )

    private val adapter = FestivalAdapter { item -> addFestivalEvent(item) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFestivalBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = getString(R.string.festival_title)
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // 顶栏避开状态栏/系统胶囊，列表底部避开导航栏
        binding.appBar.applyTopInset()
        binding.listFestivals.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = true)

        binding.listFestivals.layoutManager = LinearLayoutManager(this)
        binding.listFestivals.adapter = adapter

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            combine(
                repository.observeActive(),
                DayTicker.todayStarts()
            ) { events, dayStartMillis ->
                val today = DayTicker.toCalendar(dayStartMillis)
                Holidays.upcoming(today).take(30).map { occurrence ->
                    val added = events.any { e ->
                        FestivalMatcher.isSameFestival(
                            existingName = e.name,
                            existingLunar = e.lunarCalendar,
                            existingDueDate = Calendar.getInstance().apply { timeInMillis = e.dueDate },
                            existingRepeatType = e.repeatType,
                            festivalName = occurrence.name,
                            festivalLunar = occurrence.lunar,
                            festivalDate = occurrence.date
                        )
                    }
                    Row(occurrence = occurrence, added = added)
                }
            }.collect { rows ->
                adapter.submitList(rows)
            }
        }
    }

    private fun addFestivalEvent(row: Row) {
        if (row.added) {
            Snackbar.make(
                binding.root,
                getString(R.string.festival_already_added, row.occurrence.name),
                Snackbar.LENGTH_SHORT
            ).show()
            return
        }
        val item = row.occurrence
        lifecycleScope.launch {
            val due = item.date.timeInMillis

            // 再查一次当前数据，避免连续点击/页面数据未刷新时重复写入
            val events = repository.activeSnapshot()
            val existing = events.firstOrNull { e ->
                FestivalMatcher.isSameFestival(
                    existingName = e.name,
                    existingLunar = e.lunarCalendar,
                    existingDueDate = Calendar.getInstance().apply { timeInMillis = e.dueDate },
                    existingRepeatType = e.repeatType,
                    festivalName = item.name,
                    festivalLunar = item.lunar,
                    festivalDate = item.date
                )
            }
            if (existing != null) {
                Snackbar.make(
                    binding.root,
                    getString(R.string.festival_already_added, item.name),
                    Snackbar.LENGTH_SHORT
                ).show()
                return@launch
            }

            val entity = EventEntity(
                eventId = "",
                name = item.name,
                categoryId = null,
                dueDate = due,
                dueDateString = DateHelper.format(item.date, DateHelper.DateStyle.ISO),
                hasEndDate = false,
                endDate = null,
                endDateString = null,
                lunarCalendar = item.lunar,
                repeatType = RepeatResolver.RepeatType.YEARLY.code,
                interval = 1,
                createAt = System.currentTimeMillis(),
                lastModified = System.currentTimeMillis()
            )
            repository.save(entity)
            Snackbar.make(
                binding.root,
                getString(R.string.festival_added, item.name, item.daysUntil),
                Snackbar.LENGTH_LONG
            ).show()
        }
    }

    private class FestivalAdapter(
        private val onClick: (Row) -> Unit
    ) : ListAdapter<Row, FestivalAdapter.Holder>(Diff) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemFestivalBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(getItem(position))
        }

        inner class Holder(
            private val binding: ItemFestivalBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(row: Row) {
                val ctx = binding.root.context
                val item = row.occurrence
                binding.tvFestivalName.text = item.name
                binding.tvFestivalDate.text = String.format(
                    Locale.CHINA, "%d-%02d-%02d %s · %s",
                    item.date.get(Calendar.YEAR),
                    item.date.get(Calendar.MONTH) + 1,
                    item.date.get(Calendar.DAY_OF_MONTH),
                    DateHelper.weekdayName(item.date),
                    ctx.getString(
                        if (item.lunar) R.string.festival_kind_lunar
                        else R.string.festival_kind_solar
                    )
                )
                binding.tvFestivalDays.text = if (item.daysUntil == 0L) {
                    ctx.getString(R.string.festival_today)
                } else {
                    ctx.getString(R.string.festival_days_until, item.daysUntil)
                }
                binding.tvFestivalAction.text = ctx.getString(
                    if (row.added) R.string.festival_added_action
                    else R.string.festival_add_action
                )
                binding.tvFestivalAction.alpha = if (row.added) 0.55f else 1f
                binding.root.setOnClickListener { onClick(row) }
            }
        }

        private object Diff : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean =
                oldItem.occurrence.name == newItem.occurrence.name &&
                        oldItem.occurrence.date == newItem.occurrence.date

            override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean =
                oldItem == newItem
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, FestivalActivity::class.java)
    }
}
