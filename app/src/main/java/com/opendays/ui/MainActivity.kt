package com.opendays.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.R
import com.opendays.data.EventEntity
import com.opendays.databinding.ActivityMainBinding
import com.opendays.update.UpdateCheck
import com.opendays.update.UpdateManager
import com.opendays.reminder.ReminderScheduler
import com.opendays.widget.CountdownWidget
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 用户选择即可，提醒仍可在系统设置中开启 */ }

    private val adapter = EventAdapter(
        onEventClick = { entity -> openEdit(entity.eventId) },
        onHeroClick = { eventId -> openEdit(eventId) },
        onEventLongClick = { entity -> showRowActions(entity) },
        onTogglePin = { entity -> viewModel.setOnTop(entity.eventId, !entity.alwaysOnTop) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = getString(R.string.main_title)
        // 纸色顶栏的溢出菜单图标换成纸墨色
        binding.toolbar.overflowIcon = ContextCompat.getDrawable(this, R.drawable.ic_overflow_paper)

        // Android 15 (targetSdk 35) 强制 edge-to-edge：给顶栏和底栏补上系统栏 insets，
        // 否则标题会和状态栏时间/挖孔胶囊重叠。
        binding.appBar.applyTopInset()
        binding.bottomNav.applyBottomInset()
        // 方向A 纸本年历：顶栏与底栏都是暖纸底色，状态栏用深色图标
        applySystemBarIcons(whiteOnTopBar = false)

        binding.recyclerEvents.layoutManager = LinearLayoutManager(this)
        binding.recyclerEvents.adapter = adapter

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_events -> true
                R.id.nav_calendar -> {
                    startActivity(CalendarActivity.intent(this)); true
                }
                R.id.nav_festival -> {
                    startActivity(FestivalActivity.intent(this)); true
                }
                R.id.nav_photo -> {
                    startActivity(PhotoCategoriesActivity.intent(this)); true
                }
                R.id.nav_more -> {
                    showMoreMenu(); true
                }
                else -> false
            }
        }
        binding.bottomNav.selectedItemId = R.id.nav_events

        setupSwipeToTrash()
        observeState()
        autoCheckUpdateIfDue()
        requestNotificationPermissionIfNeeded()
    }

    /** Android 13+ 发通知需要运行时权限；首次启动时请求一次，否则到期提醒不会显示 */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = getSharedPreferences("permission_prefs", MODE_PRIVATE)
        if (prefs.getBoolean(KEY_NOTIFICATION_ASKED, false)) return
        prefs.edit().putBoolean(KEY_NOTIFICATION_ASKED, true).apply()
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onResume() {
        super.onResume()
        // 回到前台时按「今天」重排提醒与小组件，处理跨天/跨时区的情况
        ReminderScheduler.rescheduleAll(this)
        CountdownWidget.refreshAll(this)
    }

    private fun autoCheckUpdateIfDue() {
        if (!UpdateManager.shouldAutoCheck(this)) return
        if (checkingUpdate) return
        checkingUpdate = true
        lifecycleScope.launch {
            val result = try {
                UpdateManager.check(this@MainActivity, manual = false)
            } finally {
                checkingUpdate = false
            }
            if (result is UpdateCheck.Available && !UpdateManager.isSkipped(this@MainActivity, result.version)) {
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

    private var checkingUpdate = false

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    adapter.submitList(state.rows)
                    val empty = state.isEmpty
                    binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.recyclerEvents.visibility = if (empty) View.GONE else View.VISIBLE
                }
            }
        }
    }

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

            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                val item = adapter.currentList.getOrNull(viewHolder.bindingAdapterPosition)
                return if (item is ListRow.Event) {
                    makeMovementFlags(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT)
                } else {
                    0
                }
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.bindingAdapterPosition
                val row = adapter.currentList.getOrNull(position) as? ListRow.Event ?: run {
                    adapter.notifyItemChanged(position)
                    return
                }
                moveToTrashWithUndo(row.row.entity.eventId)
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

    private fun showMoreMenu() {
        val items = arrayOf(
            getString(R.string.menu_trash),
            getString(R.string.menu_import_export),
            getString(R.string.menu_check_update),
            getString(R.string.menu_settings)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.main_title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> startActivity(Intent(this, TrashActivity::class.java))
                    1 -> ImportExportSheet().show(supportFragmentManager, ImportExportSheet.TAG)
                    2 -> UpdateSheet.newInstance(manual = true)
                        .show(supportFragmentManager, UpdateSheet.TAG)
                    3 -> startActivity(Intent(this, SettingsActivity::class.java))
                }
            }
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        // 纸色顶栏上的加号用纸墨色，避免白图标落在亮纸上
        menu.findItem(R.id.action_add)?.icon?.mutate()?.setTint(
            ContextCompat.getColor(this, R.color.paper_ink)
        )
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_add -> {
            openEdit(null); true
        }
        R.id.action_calendar -> {
            startActivity(CalendarActivity.intent(this)); true
        }
        R.id.action_settings -> {
            startActivity(Intent(this, SettingsActivity::class.java)); true
        }
        R.id.action_trash -> {
            startActivity(Intent(this, TrashActivity::class.java)); true
        }
        R.id.action_import_export -> {
            ImportExportSheet().show(supportFragmentManager, ImportExportSheet.TAG); true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun openEdit(eventId: String?) {
        startActivity(EditActivity.intent(this, eventId))
    }

    private companion object {
        const val KEY_NOTIFICATION_ASKED = "notification_asked"
    }

    // ---------------------------------------------------------------
    // 主界面下滑添加日子
    // ---------------------------------------------------------------

    private var swipeStartY = 0f
    private var swipeHandled = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeStartY = ev.rawY
                swipeHandled = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swipeHandled && ev.rawY - swipeStartY > 120f &&
                    !binding.recyclerEvents.canScrollVertically(-1)
                ) {
                    swipeHandled = true
                    openEdit(null)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> swipeHandled = false
        }
        return super.dispatchTouchEvent(ev)
    }
}
