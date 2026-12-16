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
import com.opendays.core.Holidays
import com.opendays.data.EventEntity
import com.opendays.databinding.ActivityFestivalBinding
import com.opendays.databinding.ItemFestivalBinding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * 节日推荐页：按距离今天由近到远列出即将到来的节日。
 * 点击某一行即可把该节日添加为一条每年重复的事件，无需手动输入名称和日期。
 */
class FestivalActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFestivalBinding
    private val adapter = FestivalAdapter { item -> addFestivalEvent(item) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFestivalBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = getString(R.string.festival_title)

        binding.listFestivals.layoutManager = LinearLayoutManager(this)
        binding.listFestivals.adapter = adapter

        adapter.submitList(Holidays.upcoming(DateHelper.todayZero()).take(30))
    }

    private fun addFestivalEvent(item: Holidays.Occurrence) {
        lifecycleScope.launch {
            val repo = (application as App).repository
            val due = item.date.timeInMillis
            val end = item.date.timeInMillis

            // 若已有同名同日期的节日事件，直接提示，避免重复添加
            val existing = repo.observeActive().first()
                .firstOrNull { it.name == item.name && it.dueDate == due }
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
                repeatType = com.opendays.core.RepeatResolver.RepeatType.YEARLY.code,
                interval = 1,
                createAt = System.currentTimeMillis(),
                lastModified = System.currentTimeMillis()
            )
            repo.save(entity)
            Snackbar.make(
                binding.root,
                getString(R.string.festival_added, item.name, item.daysUntil),
                Snackbar.LENGTH_LONG
            ).show()
        }
    }

    private class FestivalAdapter(
        private val onClick: (Holidays.Occurrence) -> Unit
    ) : ListAdapter<Holidays.Occurrence, FestivalAdapter.Holder>(Diff) {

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

            fun bind(item: Holidays.Occurrence) {
                val ctx = binding.root.context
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
                binding.root.setOnClickListener { onClick(item) }
            }
        }

        private object Diff : DiffUtil.ItemCallback<Holidays.Occurrence>() {
            override fun areItemsTheSame(
                oldItem: Holidays.Occurrence,
                newItem: Holidays.Occurrence
            ): Boolean = oldItem.name == newItem.name && oldItem.date == newItem.date

            override fun areContentsTheSame(
                oldItem: Holidays.Occurrence,
                newItem: Holidays.Occurrence
            ): Boolean = oldItem == newItem
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, FestivalActivity::class.java)
    }
}
