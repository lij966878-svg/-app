package com.opendays.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.opendays.R
import com.opendays.databinding.ItemCalendarCellBinding
import com.opendays.databinding.ItemDayEventBinding

/**
 * 日历格子 Adapter（7 列）。
 *
 * 对应原版 CustomCalendarView 的绘制部分，这里拆成 RecyclerView：
 * 每一格是「公历日 + 农历小字 + 事件圆点」。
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
            val cell = item.cell
            val context = binding.root.context

            binding.tvDay.text = cell.day.toString()

            // 补位格（上/下月）弱化
            val alpha = if (cell.inCurrentMonth) 1f else 0.32f
            binding.tvDay.alpha = alpha
            binding.tvLunar.alpha = alpha
            binding.tvLunar.text = cell.lunarText

            // 节日：显示在农历下方，橙色小字
            val holiday = cell.holidayText
            if (holiday.isNullOrEmpty()) {
                binding.tvHoliday.visibility = android.view.View.GONE
            } else {
                binding.tvHoliday.visibility = android.view.View.VISIBLE
                binding.tvHoliday.alpha = alpha
                binding.tvHoliday.text = holiday
            }

            // 今天：主色加粗；选中：填充背景
            val isToday = cell.isToday
            binding.tvDay.setTextColor(
                androidx.core.content.ContextCompat.getColor(
                    context,
                    when {
                        isToday -> R.color.md_primary
                        cell.inCurrentMonth -> R.color.md_on_surface
                        else -> R.color.md_on_surface_variant
                    }
                )
            )
            binding.tvDay.setTypeface(null, if (isToday) android.graphics.Typeface.BOLD
            else android.graphics.Typeface.NORMAL)

            // 选中态背景
            binding.cellRoot.setBackgroundResource(
                if (item.selected) R.drawable.bg_calendar_selected else 0
            )

            // 事件圆点：有事件就显示，2 个以上加粗一点
            binding.dot.visibility =
                if (item.eventCount > 0 && cell.inCurrentMonth) android.view.View.VISIBLE
                else android.view.View.INVISIBLE

            binding.root.setOnClickListener { onClick(item) }
        }
    }

    private object CellDiff : DiffUtil.ItemCallback<CalendarViewModel.CellUi>() {
        override fun areItemsTheSame(
            oldItem: CalendarViewModel.CellUi,
            newItem: CalendarViewModel.CellUi
        ): Boolean = oldItem.cell.dayOfMonthIndex == newItem.cell.dayOfMonthIndex &&
                oldItem.cell.month == newItem.cell.month &&
                oldItem.cell.year == newItem.cell.year

        override fun areContentsTheSame(
            oldItem: CalendarViewModel.CellUi,
            newItem: CalendarViewModel.CellUi
        ): Boolean = oldItem == newItem
    }
}

/**
 * 选中日期下方的事件列表 Adapter。
 */
class DayEventAdapter(
    private val onClick: (CalendarViewModel.DayEventUi) -> Unit
) : ListAdapter<CalendarViewModel.DayEventUi, DayEventAdapter.Holder>(DayDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemDayEventBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(
        private val binding: ItemDayEventBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: CalendarViewModel.DayEventUi) {
            binding.tvName.text = item.headline
            binding.tvDate.text = item.dateLine
            binding.tvDays.text = item.dayCount.toString()

            binding.tvRepeat.text = item.repeatText.orEmpty()
            binding.tvRepeat.visibility =
                if (item.repeatText.isNullOrEmpty()) android.view.View.GONE
                else android.view.View.VISIBLE

            binding.root.setOnClickListener { onClick(item) }
        }
    }

    private object DayDiff : DiffUtil.ItemCallback<CalendarViewModel.DayEventUi>() {
        override fun areItemsTheSame(
            oldItem: CalendarViewModel.DayEventUi,
            newItem: CalendarViewModel.DayEventUi
        ): Boolean = oldItem.entity.eventId == newItem.entity.eventId

        override fun areContentsTheSame(
            oldItem: CalendarViewModel.DayEventUi,
            newItem: CalendarViewModel.DayEventUi
        ): Boolean = oldItem == newItem
    }
}
