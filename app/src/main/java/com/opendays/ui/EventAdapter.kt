package com.opendays.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.opendays.R
import com.opendays.core.FormatHelper
import com.opendays.core.RepeatResolver
import com.opendays.data.EventEntity
import com.opendays.databinding.ItemEventBinding
import com.opendays.databinding.ItemEventHeaderBinding

/**
 * 主列表 Adapter —— 双列卡片（对应参考界面的 Days Matter 风格）。
 *
 * 卡片结构：顶部彩色标题条（事件名 + 还有/已经）→ 中间大号天数 → 底部灰色日期条。
 */
class EventAdapter(
    private val onEventClick: (EventEntity) -> Unit,
    private val onEventLongClick: (EventEntity) -> Unit,
    private val onTogglePin: (EventEntity) -> Unit
) : ListAdapter<ListRow, RecyclerView.ViewHolder>(RowDiff) {

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is ListRow.Header -> TYPE_HEADER
        is ListRow.Event -> TYPE_EVENT
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderViewHolder(ItemEventHeaderBinding.inflate(inflater, parent, false))
        } else {
            EventViewHolder(ItemEventBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is ListRow.Header -> (holder as HeaderViewHolder).bind(item.title)
            is ListRow.Event -> (holder as EventViewHolder).bind(item.row)
        }
    }

    private inner class EventViewHolder(
        private val binding: ItemEventBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(row: EventRow) {
            val context = binding.root.context
            val entity = row.entity

            binding.root.setOnClickListener { onEventClick(entity) }
            binding.root.setOnLongClickListener {
                onEventLongClick(entity)
                true
            }

            // 顶部标题条：事件名 + 还有/已经/就是今天
            binding.textHeader.text = row.headerText

            // 倒数/今天=蓝，正数/累计=橙
            val headerColorRes = when (row.state) {
                FormatHelper.State.UPCOMING, FormatHelper.State.TODAY -> R.color.card_header_upcoming
                FormatHelper.State.PASSED, FormatHelper.State.ACCUMULATED -> R.color.card_header_past
            }
            binding.textHeader.setBackgroundResource(R.drawable.bg_card_header)
            (binding.textHeader.background as? GradientDrawable)?.let { gd ->
                gd.setColor(ContextCompat.getColor(context, headerColorRes))
            }

            // 大号天数：今天显示「今天」，否则显示天数
            binding.textDayCount.text = if (row.isToday) {
                context.getString(R.string.day_count_today)
            } else {
                row.dayCount.toString()
            }

            // 底部日期：yyyy-MM-dd 星期X
            binding.textDateLine.text = row.dateText
        }
    }

    private class HeaderViewHolder(
        private val binding: ItemEventHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(title: HeaderTitle) {
            binding.root.text = binding.root.context.getString(
                when (title) {
                    HeaderTitle.PINNED -> R.string.header_pinned
                    HeaderTitle.OTHERS -> R.string.header_others
                }
            )
        }
    }

    private object RowDiff : DiffUtil.ItemCallback<ListRow>() {

        override fun areItemsTheSame(oldItem: ListRow, newItem: ListRow): Boolean = when {
            oldItem is ListRow.Header && newItem is ListRow.Header -> oldItem.title == newItem.title
            oldItem is ListRow.Event && newItem is ListRow.Event ->
                oldItem.row.entity.eventId == newItem.row.entity.eventId
            else -> false
        }

        override fun areContentsTheSame(oldItem: ListRow, newItem: ListRow): Boolean =
            oldItem == newItem
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_EVENT = 1
    }
}

/** 重复标签文案；返回 null 表示不显示标签。放在顶层，供 CalendarViewModel / DetailActivity 复用 */
internal fun repeatLabel(context: Context, type: RepeatResolver.RepeatType, interval: Int): String? =
    when (type) {
        RepeatResolver.RepeatType.NONE -> null
        RepeatResolver.RepeatType.WEEKLY -> if (interval > 1) {
            context.getString(R.string.repeat_every_n_weeks, interval)
        } else {
            context.getString(R.string.repeat_weekly)
        }
        RepeatResolver.RepeatType.MONTHLY -> if (interval > 1) {
            context.getString(R.string.repeat_every_n_months, interval)
        } else {
            context.getString(R.string.repeat_monthly)
        }
        RepeatResolver.RepeatType.YEARLY -> if (interval > 1) {
            context.getString(R.string.repeat_every_n_years, interval)
        } else {
            context.getString(R.string.repeat_yearly)
        }
        RepeatResolver.RepeatType.EVERY_N_DAYS ->
            context.getString(R.string.repeat_every_n_days, interval)
    }
