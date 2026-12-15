package com.opendays.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.opendays.R
import com.opendays.core.FormatHelper
import com.opendays.core.RepeatResolver
import com.opendays.data.EventEntity
import com.opendays.databinding.ItemEventBinding
import com.opendays.databinding.ItemEventHeaderBinding

/**
 * 主列表 Adapter。
 *
 * 混合两种行：分组头（[ListRow.Header]）和事件卡片（[ListRow.Event]）。
 * 用 [ListAdapter] + [DiffUtil]，业务数据全是现成的，这里只做「往 View 上写」，
 * 没有任何日期计算 —— 所以深色模式、字体缩放都只是布局的事。
 *
 * @param onEventClick 点卡片
 * @param onEventLongClick 长按卡片（返回 true 表示已消费）
 * @param onTogglePin 点星标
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

    // ------------------------------------------------------------------
    // 事件卡片
    // ------------------------------------------------------------------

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

            // 左侧大号天数：今天只显示「今天」，其余显示格式化后的天数
            binding.textDayCount.text = if (row.isToday) {
                context.getString(R.string.day_count_today)
            } else {
                row.dayCount.toString()
            }
            binding.textDayCount.setTextColor(statusColor(binding.textDayCount, row.state))

            // 中间：标题 + 日期行
            binding.textHeadline.text = row.headline
            binding.textDateLine.text = row.dateLine

            // 重复标签
            val repeatText = repeatLabel(context, row.repeat, row.repeatInterval)
            binding.textRepeatTag.isVisible = repeatText != null
            binding.textRepeatTag.text = repeatText.orEmpty()

            // 右侧星标：entity.unStar 表示用户主动去掉了星标，那就别显示
            binding.btnStar.isVisible = !entity.unStar
            binding.btnStar.setImageResource(
                if (entity.alwaysOnTop) R.drawable.ic_star_filled else R.drawable.ic_star_outline
            )
            binding.btnStar.contentDescription = context.getString(
                if (entity.alwaysOnTop) R.string.action_unpin else R.string.action_pin
            )
            binding.btnStar.setOnClickListener { onTogglePin(entity) }
        }

        /**
         * 状态色：倒数用主色、今天用强调色、已过与累计用灰色。
         * 全部从主题里取，深色模式自动跟随。
         */
        private fun statusColor(view: View, state: FormatHelper.State): Int = when (state) {
            FormatHelper.State.UPCOMING -> MaterialColors.getColor(view, com.google.android.material.R.attr.colorPrimary)
            FormatHelper.State.TODAY -> MaterialColors.getColor(view, com.google.android.material.R.attr.colorTertiary)
            FormatHelper.State.PASSED,
            FormatHelper.State.ACCUMULATED -> MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant)
        }
    }

    // ------------------------------------------------------------------
    // 分组头
    // ------------------------------------------------------------------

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

    // ------------------------------------------------------------------
    // DiffUtil
    // ------------------------------------------------------------------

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

        /** 重复标签文案；返回 null 表示不显示标签 */
        fun repeatLabel(context: Context, type: RepeatResolver.RepeatType, interval: Int): String? =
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
    }
}
