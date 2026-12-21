package com.opendays.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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
import com.opendays.data.EventEntity
import com.opendays.data.dueCalendar
import com.opendays.databinding.ActivityFestivalBinding
import com.opendays.databinding.ItemFestivalBinding
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * 节日推荐页（底部导航内的页面，不再单独开 Activity）。
 *
 * 复用原有 activity_festival 布局与节日添加逻辑；顶栏去掉返回箭头。
 */
class FestivalFragment : Fragment() {

    private var _binding: ActivityFestivalBinding? = null
    private val binding get() = _binding!!
    private val repository by lazy { (requireContext().applicationContext as App).repository }

    data class Row(
        val occurrence: Holidays.Occurrence,
        val added: Boolean
    )

    private val adapter = FestivalAdapter { item -> addFestivalEvent(item) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = ActivityFestivalBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.appBar.applyTopInset()
        // 在底部导航里切换，不需要返回箭头
        binding.toolbar.navigationIcon = null
        binding.toolbar.setNavigationOnClickListener(null)

        binding.listFestivals.layoutManager = LinearLayoutManager(requireContext())
        binding.listFestivals.adapter = adapter

        observe()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.listFestivals.adapter = null
        _binding = null
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    repository.observeActive(),
                    DayTicker.todayStarts()
                ) { events, dayStartMillis ->
                    val today = DayTicker.toCalendar(dayStartMillis)
                    // 列出今天及未来一年内全部节日与节气（不截断，冬至等较远的节日也会显示）；
                    // upcoming 只返回 daysUntil >= 0 的项，已经过去的节日不会出现在这里。
                    Holidays.upcoming(today).map { occurrence ->
                        val added = events.any { e ->
                            FestivalMatcher.isSameFestival(
                                existingName = e.name,
                                existingLunar = e.lunarCalendar,
                                existingDueDate = e.dueCalendar(),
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
        viewLifecycleOwner.lifecycleScope.launch {
            val due = item.date.timeInMillis

            // 再查一次当前数据，避免连续点击/页面数据未刷新时重复写入
            val events = repository.activeSnapshot()
            val existing = events.firstOrNull { e ->
                FestivalMatcher.isSameFestival(
                    existingName = e.name,
                    existingLunar = e.lunarCalendar,
                    existingDueDate = e.dueCalendar(),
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
                // 节气按真实节气日期逐年推进、母亲节/父亲节/感恩节按真实星期日期逐年推进
                repeatType = Holidays.repeatTypeOf(item).code,
                interval = 1,
                createAt = System.currentTimeMillis(),
                lastModified = System.currentTimeMillis()
            )
            repository.save(entity)
            Snackbar.make(
                binding.root,
                if (item.daysUntil == 0L) {
                    getString(R.string.festival_added_today, item.name)
                } else {
                    getString(R.string.festival_added, item.name, item.daysUntil)
                },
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
                        when {
                            item.solarTerm -> R.string.festival_kind_term
                            item.lunar -> R.string.festival_kind_lunar
                            else -> R.string.festival_kind_solar
                        }
                    )
                )
                // 仅今天及未来才会进入列表，这里永远只显示「就是今天」或「还有 N 天」
                binding.tvFestivalDays.text = when {
                    item.daysUntil == 0L -> ctx.getString(R.string.festival_today)
                    else -> ctx.getString(R.string.festival_days_until, item.daysUntil.coerceAtLeast(0L))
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
}
