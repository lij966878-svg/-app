package com.opendays.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.opendays.R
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

    /** 首页顶部「撕页」大卡（方向A 纸本年历） */
    private inner class HeroViewHolder(
        private val binding: ItemHomeHeroBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(hero: HomeHeroUi) {
            val context = binding.root.context
            binding.tvHeroHeadline.text = hero.headline
            binding.tvHeroSeal.text = hero.sealText
            if (hero.isToday) {
                binding.tvHeroNumber.text = context.getString(R.string.day_count_today)
                binding.tvHeroUnit.visibility = View.GONE
            } else {
                binding.tvHeroNumber.text = hero.days.toString()
                binding.tvHeroUnit.text = context.getString(R.string.day_unit)
                binding.tvHeroUnit.visibility = View.VISIBLE
            }
            binding.tvHeroDate.text = hero.dateText
            binding.tvHeroMeta.text = hero.metaText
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

            // 纸本列表：左侧序号（从 1 开始），置顶过的行在日期后带「置顶」
            binding.tvPosition.text = if (row.position > 0) row.position.toString() else ""
            binding.tvEventName.text = entity.name
            val dateText = row.dateText
            binding.tvEventDate.text = if (entity.alwaysOnTop) {
                context.getString(R.string.event_pinned_date_fmt, dateText)
            } else {
                dateText
            }

            if (row.isToday) {
                binding.tvCountPrefix.visibility = View.GONE
                binding.tvCountNumber.text = context.getString(R.string.day_count_today)
                binding.tvCountUnit.visibility = View.GONE
            } else {
                if (row.countPrefix.isBlank()) {
                    binding.tvCountPrefix.visibility = View.GONE
                } else {
                    binding.tvCountPrefix.visibility = View.VISIBLE
                    binding.tvCountPrefix.text = row.countPrefix
                }
                binding.tvCountNumber.text = row.dayCount.toString()
                binding.tvCountUnit.text = context.getString(R.string.day_unit)
                binding.tvCountUnit.visibility = View.VISIBLE
            }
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
        const val TYPE_HERO = 2
        const val TYPE_HEADER = 0
        const val TYPE_EVENT = 1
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
    }
