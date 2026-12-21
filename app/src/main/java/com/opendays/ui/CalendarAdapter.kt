package com.opendays.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.opendays.databinding.ItemCalendarCellBinding
import com.opendays.databinding.ItemCalendarMonthBinding

/**
 * 新版日历：每个月一个卡片块（标题 + 7 列格子）。
 * 首列周一；格子内展示公历日、农历、周六/周日、节日与事件胶囊。
 */
class CalendarMonthAdapter(
    private val onDayClick: (CalendarViewModel.CellUi) -> Unit
) : ListAdapter<CalendarViewModel.MonthUi, CalendarMonthAdapter.MonthHolder>(MonthDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MonthHolder {
        val binding = ItemCalendarMonthBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return MonthHolder(binding)
    }

    override fun onBindViewHolder(holder: MonthHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class MonthHolder(
        private val binding: ItemCalendarMonthBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private val cellAdapter = CellAdapter(onDayClick)

        init {
            binding.gridMonthCells.layoutManager = GridLayoutManager(binding.root.context, 7)
            binding.gridMonthCells.adapter = cellAdapter
            binding.gridMonthCells.itemAnimator = null
        }

        fun bind(month: CalendarViewModel.MonthUi) {
            binding.tvMonthNumber.text = month.titleNumber
            binding.tvMonthEnglish.text = month.titleEnglish
            binding.tvMonthYear.text = month.yearText
            binding.tvMonthEventCount.text = String.format(
                java.util.Locale.CHINA, "%d 事件", month.eventCount
            )
            cellAdapter.submitList(month.cells)
        }
    }

    private class CellAdapter(
        private val onDayClick: (CalendarViewModel.CellUi) -> Unit
    ) : ListAdapter<CalendarViewModel.CellUi, CellAdapter.CellHolder>(CellDiff) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CellHolder {
            val binding = ItemCalendarCellBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return CellHolder(binding)
        }

        override fun onBindViewHolder(holder: CellHolder, position: Int) {
            holder.bind(getItem(position))
        }

        inner class CellHolder(
            private val binding: ItemCalendarCellBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(item: CalendarViewModel.CellUi) {
                val ctx = binding.root.context

                if (!item.inCurrentMonth) {
                    // 不属于本月的格子隐藏内容，仅保留网格线
                    binding.tvDay.text = ""
                    binding.tvLunar.text = ""
                    binding.tvWeekend.visibility = View.GONE
                    binding.tagContainer.visibility = View.GONE
                    binding.tagContainer.removeAllViews()
                    binding.tvDay.setTypeface(null, Typeface.NORMAL)
                    binding.root.setOnClickListener(null)
                    binding.root.isClickable = false
                    return
                }

                binding.root.isClickable = true
                binding.tagContainer.visibility = View.VISIBLE
                binding.tvDay.text = item.day.toString()
                binding.tvLunar.text = item.lunarText

                // 今天：蓝色
                if (item.isToday) {
                    binding.tvDay.setTextColor(0xFF3B8DE8.toInt())
                    binding.tvDay.setTypeface(null, Typeface.BOLD)
                } else {
                    binding.tvDay.setTextColor(0xFF333333.toInt())
                    binding.tvDay.setTypeface(null, Typeface.NORMAL)
                }

                // 周六/周日小胶囊
                if (item.weekendText != null) {
                    binding.tvWeekend.visibility = View.VISIBLE
                    binding.tvWeekend.text = item.weekendText
                } else {
                    binding.tvWeekend.visibility = View.GONE
                }

                // 节日 / 节气 / 事件胶囊：全部按顺序自上而下排列（同一天多个事件时后加的在下面）
                bindTags(binding.tagContainer, item.tags)

                binding.root.setOnClickListener { onDayClick(item) }
            }

            private fun bindTags(container: LinearLayout, tags: List<CalendarViewModel.TagUi>) {
                val inflater = LayoutInflater.from(container.context)
                // 复用已有子 View，避免滚动时频繁 inflate
                while (container.childCount > tags.size) {
                    container.removeViewAt(container.childCount - 1)
                }
                while (container.childCount < tags.size) {
                    val view = inflater.inflate(
                        com.opendays.R.layout.view_calendar_tag, container, false
                    ) as TextView
                    container.addView(view)
                }
                tags.forEachIndexed { index, tag ->
                    val view = container.getChildAt(index) as TextView
                    view.visibility = View.VISIBLE
                    view.text = tag.text
                    view.setBackgroundResource(
                        if (tag.style == CalendarViewModel.TagStyle.ORANGE) {
                            com.opendays.R.drawable.bg_calendar_tag_orange
                        } else {
                            com.opendays.R.drawable.bg_calendar_tag_blue
                        }
                    )
                }
            }
        }

        private object CellDiff : DiffUtil.ItemCallback<CalendarViewModel.CellUi>() {
            override fun areItemsTheSame(
                oldItem: CalendarViewModel.CellUi,
                newItem: CalendarViewModel.CellUi
            ): Boolean = oldItem.year == newItem.year &&
                    oldItem.month == newItem.month &&
                    oldItem.day == newItem.day

            override fun areContentsTheSame(
                oldItem: CalendarViewModel.CellUi,
                newItem: CalendarViewModel.CellUi
            ): Boolean = oldItem == newItem
        }
    }

    private object MonthDiff : DiffUtil.ItemCallback<CalendarViewModel.MonthUi>() {
        override fun areItemsTheSame(
            oldItem: CalendarViewModel.MonthUi,
            newItem: CalendarViewModel.MonthUi
        ): Boolean = oldItem.year == newItem.year && oldItem.month == newItem.month

        override fun areContentsTheSame(
            oldItem: CalendarViewModel.MonthUi,
            newItem: CalendarViewModel.MonthUi
        ): Boolean = oldItem == newItem
    }
}

/**
 * 兼容旧接口：单月 42 格 Adapter（当前新版界面未使用，保留给旧调用/迁移）。
 */
class CalendarAdapter(
    private val onClick: (CalendarViewModel.CellUi) -> Unit
) : ListAdapter<CalendarViewModel.CellUi, CalendarAdapter.CellHolder>(CellDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CellHolder {
        val binding = ItemCalendarCellBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return CellHolder(binding)
    }

    override fun onBindViewHolder(holder: CellHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class CellHolder(
        private val binding: ItemCalendarCellBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: CalendarViewModel.CellUi) {
            binding.tvDay.text = if (item.inCurrentMonth) item.day.toString() else ""
            binding.tvLunar.text = if (item.inCurrentMonth) item.lunarText else ""
            binding.tvWeekend.visibility =
                if (item.weekendText != null) View.VISIBLE else View.GONE
            binding.tvWeekend.text = item.weekendText.orEmpty()
            binding.tagContainer.visibility = View.GONE
            binding.tagContainer.removeAllViews()
            binding.root.setOnClickListener { onClick(item) }
        }
    }

    private object CellDiff : DiffUtil.ItemCallback<CalendarViewModel.CellUi>() {
        override fun areItemsTheSame(
            oldItem: CalendarViewModel.CellUi,
            newItem: CalendarViewModel.CellUi
        ): Boolean = oldItem.year == newItem.year &&
                oldItem.month == newItem.month &&
                oldItem.day == newItem.day

        override fun areContentsTheSame(
            oldItem: CalendarViewModel.CellUi,
            newItem: CalendarViewModel.CellUi
        ): Boolean = oldItem == newItem
    }
}
