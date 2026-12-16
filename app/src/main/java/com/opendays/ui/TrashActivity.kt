package com.opendays.ui

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.DayTicker
import com.opendays.core.EventSchedule
import com.opendays.core.FormatHelper
import com.opendays.data.TrashPolicy
import com.opendays.data.dueCalendar
import com.opendays.data.endCalendar
import com.opendays.databinding.ActivityTrashBinding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * 回收站。
 *
 * 对应原版 TrashActivity：软删除的事件保留 [TrashPolicy.RETENTION_DAYS] 天，
 * 期间可恢复；超期由设置页的「清理回收站」处理。
 */
class TrashActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTrashBinding
    private val repository by lazy { (application as App).repository }
    private lateinit var adapter: EventAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTrashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.trash_title)

        binding.appBar.applyTopInset()
        binding.root.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = false)

        adapter = EventAdapter(
            onEventClick = { entity -> showItemActions(entity.eventId, entity.name) },
            onEventLongClick = { entity -> showItemActions(entity.eventId, entity.name) },
            onTogglePin = { }
        )

        binding.recyclerTrash.layoutManager = LinearLayoutManager(this)
        binding.recyclerTrash.adapter = adapter

        reload()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DayTicker.todayStarts().collect { reload() }
            }
        }
    }

    // ---------------------------------------------------------------

    private fun reload() {
        lifecycleScope.launch {
            val items = runCatching { repository.observeTrash().first() }.getOrDefault(emptyList())
            val today = DateHelper.todayZero()

            val rows = items.map { entity ->
                val due = EventSchedule.displayDue(
                    dueDate = entity.dueCalendar(),
                    type = entity.repeat,
                    interval = entity.interval,
                    lunar = entity.lunarCalendar,
                    today = today
                )
                val end = EventSchedule.displayEnd(
                    dueDate = entity.dueCalendar(),
                    endDate = entity.endCalendar(),
                    hasEndDate = entity.hasEndDate,
                    type = entity.repeat,
                    displayDue = due
                )
                val state = FormatHelper.resolveState(
                    dueDate = due,
                    endDate = end,
                    hasEndDate = entity.hasEndDate,
                    today = today
                )
                ListRow.Event(
                    EventRow(
                        entity = entity,
                        state = state,
                        headline = FormatHelper.headline(entity.name, state, entity.includeDueDate),
                        dateLine = FormatHelper.dateLine(due, end, entity.hasEndDate, entity.lunarCalendar, today = today),
                        dayCount = FormatHelper.dayCount(due, today, entity.includeDueDate),
                        isToday = state == FormatHelper.State.TODAY,
                        repeat = entity.repeat,
                        repeatInterval = entity.interval,
                        dayOffset = DateHelper.daysBetween(due, today)
                    )
                )
            }

            adapter.submitList(rows)
            val empty = rows.isEmpty()
            binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
            binding.recyclerTrash.visibility = if (empty) View.GONE else View.VISIBLE

            supportActionBar?.subtitle = String.format(
                Locale.CHINA, getString(R.string.trash_subtitle_fmt), rows.size, TrashPolicy.RETENTION_DAYS
            )
        }
    }

    // ---------------------------------------------------------------

    private fun showItemActions(eventId: String, name: String) {
        val items = arrayOf(
            getString(R.string.trash_restore),
            getString(R.string.trash_delete_forever)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> restore(eventId)
                    1 -> confirmDeleteForever(eventId, name)
                }
            }
            .show()
    }

    private fun restore(eventId: String) {
        lifecycleScope.launch {
            runCatching { repository.restore(eventId) }
                .onSuccess {
                    Snackbar.make(binding.root, R.string.trash_restored, Snackbar.LENGTH_SHORT).show()
                    reload()
                }
                .onFailure {
                    Snackbar.make(binding.root, R.string.trash_action_failed, Snackbar.LENGTH_LONG).show()
                }
        }
    }

    private fun confirmDeleteForever(eventId: String, name: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.trash_delete_forever)
            .setMessage(String.format(Locale.CHINA, getString(R.string.trash_delete_confirm_fmt), name))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.trash_delete_forever) { _, _ ->
                lifecycleScope.launch {
                    runCatching { repository.deleteHard(eventId) }
                        .onSuccess { reload() }
                        .onFailure {
                            Snackbar.make(binding.root, R.string.trash_action_failed, Snackbar.LENGTH_LONG).show()
                        }
                }
            }
            .show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
