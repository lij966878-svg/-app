package com.opendays.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.R
import com.opendays.data.EventEntity
import com.opendays.databinding.ActivityMainBinding
import com.opendays.update.UpdateCheck
import com.opendays.update.UpdateManager
import kotlinx.coroutines.launch

/**
 * 主列表页。
 *
 * 对应原版 com.clover.daysmatter.p019ui.activity.MainActivity，但去掉了：
 * 底部 Tab（分类/相册/发现）、Pro 引导入口、广告位、换肤入口。
 *
 * 因为 [EventAdapter] 的点击回调都只传 [EventEntity]，
 * 长按菜单需要的 rest 数据（置顶态）直接从 entity 读，不再依赖行类型。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private val adapter = EventAdapter(
        onEventClick = { entity -> openEdit(entity.eventId) },
        onEventLongClick = { entity -> showRowActions(entity) },
        onTogglePin = { entity -> viewModel.setOnTop(entity.eventId, !entity.alwaysOnTop) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = getString(R.string.main_title)

        binding.recyclerEvents.layoutManager = LinearLayoutManager(this)
        binding.recyclerEvents.adapter = adapter

        binding.fab.setOnClickListener { openEdit(null) }

        setupSwipeToTrash()
        observeState()
        autoCheckUpdateIfDue()
    }

    // ---------------------------------------------------------------
    // 启动时静默检查更新（每天最多一次）
    // ---------------------------------------------------------------

    private fun autoCheckUpdateIfDue() {
        if (!UpdateManager.shouldAutoCheck(this)) return
        lifecycleScope.launch {
            val result = UpdateManager.check(this@MainActivity, manual = false)
            if (result is UpdateCheck.Available && !UpdateManager.isSkipped(this@MainActivity, result.version)) {
                // 不打断用户：只在底部给一条可点的提示
                Snackbar.make(
                    binding.root,
                    getString(R.string.update_available_title, result.version),
                    Snackbar.LENGTH_LONG
                ).setAction(R.string.update_download) {
                    UpdateSheet.newInstance(manual = true)
                        .show(supportFragmentManager, UpdateSheet.TAG)
                }.show()
            }
        }
    }

    // ---------------------------------------------------------------
    // 状态收集
    // ---------------------------------------------------------------

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    adapter.submitList(state.rows)

                    val empty = state.isEmpty
                    binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.recyclerEvents.visibility = if (empty) View.GONE else View.VISIBLE

                    renderCategories(state)
                }
            }
        }
    }

    /**
     * 分类 Chip 只在「分类列表或选中态」变化时重建。
     * 每次都 removeAllViews 会导致点击瞬间的按下态丢失，也会丢焦点。
     */
    private var lastCategorySignature: String? = null

    private fun renderCategories(state: MainUiState) {
        val signature = state.categories.joinToString("|") { "${it.id}:${it.labelRes}" } +
                "#" + state.selectedCategoryId
        if (signature == lastCategorySignature) return
        lastCategorySignature = signature

        binding.chipGroupCategories.removeAllViews()
        state.categories.forEach { item ->
            val label = item.label ?: item.labelRes?.let { getString(it) } ?: item.id.orEmpty()
            val chip = Chip(this).apply {
                text = label
                isCheckable = true
                isChecked = item.id == state.selectedCategoryId
                setOnClickListener { viewModel.setCategoryFilter(item.id) }
            }
            binding.chipGroupCategories.addView(chip)
        }
    }

    // ---------------------------------------------------------------
    // 滑动移到回收站
    // ---------------------------------------------------------------

    private fun setupSwipeToTrash() {
        val callback = object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.bindingAdapterPosition
                // 分组头不可滑，只有事件行会走到这里
                val row = adapter.currentList.getOrNull(position) as? ListRow.Event ?: return
                val eventId = row.row.entity.eventId
                moveToTrashWithUndo(eventId)
            }
        }
        ItemTouchHelper(callback).attachToRecyclerView(binding.recyclerEvents)
    }

    private fun moveToTrashWithUndo(eventId: String) {
        viewModel.moveToTrash(eventId)
        Snackbar.make(binding.root, R.string.snackbar_moved_to_trash, Snackbar.LENGTH_LONG)
            .setAction(R.string.action_undo) { viewModel.undoMoveToTrash(eventId) }
            .show()
    }

    // ---------------------------------------------------------------
    // 长按菜单
    // ---------------------------------------------------------------

    private fun showRowActions(entity: EventEntity) {
        val pinned = entity.alwaysOnTop
        val items = arrayOf(
            getString(if (pinned) R.string.action_unpin else R.string.action_pin),
            getString(R.string.action_edit),
            getString(R.string.action_move_to_trash)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(entity.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> viewModel.setOnTop(entity.eventId, !pinned)
                    1 -> openEdit(entity.eventId)
                    2 -> moveToTrashWithUndo(entity.eventId)
                }
            }
            .show()
    }

    // ---------------------------------------------------------------
    // 菜单
    // ---------------------------------------------------------------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_calendar -> {
            startActivity(CalendarActivity.intent(this)); true
        }
        R.id.action_settings -> {
            startActivity(Intent(this, SettingsActivity::class.java)); true
        }
        R.id.action_calculator -> {
            startActivity(Intent(this, CalculatorActivity::class.java)); true
        }
        R.id.action_trash -> {
            startActivity(Intent(this, TrashActivity::class.java)); true
        }
        R.id.action_import_export -> {
            ImportExportSheet().show(supportFragmentManager, ImportExportSheet.TAG); true
        }
        else -> super.onOptionsItemSelected(item)
    }

    // ---------------------------------------------------------------

    private fun openEdit(eventId: String?) {
        startActivity(EditActivity.intent(this, eventId))
    }
}
