package com.opendays.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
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
import com.opendays.databinding.ItemHomeHeroBinding

class EventAdapter(
    private val onEventClick: (EventEntity) -> Unit,
    private val onEventLongClick: (EventEntity) -> Unit,
    private val onTogglePin: (EventEntity) -> Unit,
    private val onHeroClick: (String) -> Unit = {}
) : ListAdapter<ListRow, RecyclerView.ViewHolder>(RowDiff) {

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is ListRow.Hero -> TYPE_HERO
        is ListRow.Header -> TYPE_HEADER
        is ListRow.Event -> TYPE_EVENT
    }

    /** 给 GridLayoutManager 用：撕页大卡与分组头占满两列，事件卡片仍是一列一张（原版双列网格）。 */
    fun spanSizeOf(position: Int): Int =
        if (position in 0 until itemCount && getItemViewType(position) == TYPE_EVENT) 1 else SPAN_FULL

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HERO -> HeroViewHolder(ItemHomeHeroBinding.inflate(inflater, parent, false))
            TYPE_HEADER -> HeaderViewHolder(ItemEventHeaderBinding.inflate(inflater, parent, false))
            else -> EventViewHolder(ItemEventBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is ListRow.Hero -> (holder as HeroViewHolder).bind(item.hero)
            is ListRow.Header -> (holder as HeaderViewHolder).bind(item.title)
            is ListRow.Event -> (holder as EventViewHolder).bind(item.row)
        }
    }

    /** 首页顶部「撕页」大卡（保留的第二张图样式） */
    private inner class HeroViewHolder(
        private val binding: ItemHomeHeroBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(hero: HomeHeroUi) {
            val context = binding.root.context
            binding.tvHeroHeadline.text = hero.headline
            binding.tvHeroSeal.text = hero.sealText
            if (hero.isToday) {
                binding.tvHeroNumber.text = context.getString(R.string.day_count_today)
                binding.tvHeroNumber.setTextSize(TypedValue.COMPLEX_UNIT_SP, 56f)
                binding.tvHeroUnit.visibility = View.GONE
            } else {
                val numberText = hero.days.toString()
                binding.tvHeroNumber.text = numberText
                // 数字贴着「天」排，位数变多时自动缩一档字号，避免挤掉右侧日期
                val textSize = when {
                    numberText.length <= 2 -> 84f
                    numberText.length == 3 -> 72f
                    numberText.length == 4 -> 58f
                    else -> 46f
                }
                binding.tvHeroNumber.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize)
                binding.tvHeroUnit.text = context.getString(R.string.day_unit)
                binding.tvHeroUnit.visibility = View.VISIBLE
            }
            binding.tvHeroDate.text = hero.dateText
            binding.tvHeroLunar.text = hero.lunarText
            binding.tvHeroToday.text = hero.todayFooter
            if (hero.nextFestivalText.isBlank()) {
                binding.tvHeroFestival.visibility = View.GONE
            } else {
                binding.tvHeroFestival.visibility = View.VISIBLE
                binding.tvHeroFestival.text = hero.nextFestivalText
            }
            binding.root.setOnClickListener { onHeroClick(hero.eventId) }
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

            binding.textHeader.text = row.headerText

            val headerColorRes = when (row.state) {
                FormatHelper.State.UPCOMING, FormatHelper.State.TODAY -> R.color.card_header_upcoming
                FormatHelper.State.PASSED, FormatHelper.State.ACCUMULATED -> R.color.card_header_past
            }
            binding.textHeader.setBackgroundResource(R.drawable.bg_card_header)
            (binding.textHeader.background as? GradientDrawable)?.let { gd ->
                gd.setColor(ContextCompat.getColor(context, headerColorRes))
            }

            binding.textDayCount.text = if (row.isToday) {
                context.getString(R.string.day_count_today)
            } else {
                row.dayCount.toString()
            }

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
            oldItem is ListRow.Hero && newItem is ListRow.Hero -> true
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
        const val TYPE_HERO = 2
        const val SPAN_FULL = 2
    }
}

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
        RepeatResolver.RepeatType.SOLAR_TERM ->
            context.getString(R.string.repeat_solar_term)
        RepeatResolver.RepeatType.FLOATING_SOLAR ->
            context.getString(R.string.repeat_floating_solar)
    }
