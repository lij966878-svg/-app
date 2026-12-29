package com.opendays.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.opendays.R
import com.opendays.databinding.ActivityMainBinding
import com.opendays.reminder.ReminderScheduler
import com.opendays.update.UpdateCheck
import com.opendays.update.UpdateManager
import com.opendays.widget.CountdownWidget
import kotlinx.coroutines.launch

/**
 * 主容器：底部导航 5 个页面（倒数日 / 日历 / 节日 / 照片 / 更多）都在本 Activity 内切换，
 * 只替换 pageContainer 里的 Fragment，不再新开 Activity。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var currentTabId: Int = R.id.nav_events

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 用户选择即可，提醒仍可在系统设置中开启 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.bottomNav.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = true)

        currentTabId = savedInstanceState?.getInt(KEY_TAB, R.id.nav_events) ?: R.id.nav_events
        // 先恢复选中项（此时还没挂监听器，不会触发切页），再挂监听器
        binding.bottomNav.selectedItemId = currentTabId
        binding.bottomNav.setOnItemSelectedListener { item ->
            // 注意：监听器里绝不能再调 setSelectedItemId，否则会在这里递归调用自己
            // 导致 StackOverflowError。返回 true 后 BottomNavigationView 会自行把选中态
            // 更新到新条目，并对齐 selectedItemId。
            showTab(item.itemId)
            true
        }
        // 首次进入添加首页；进程重建时把各页显隐对齐到当前 tab
        showTab(currentTabId)

        // 在其它 tab 按返回键时先回到「倒数日」，再按一次才退出
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentTabId != R.id.nav_events) {
                    selectTab(R.id.nav_events)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        autoCheckUpdateIfDue()
        requestNotificationPermissionIfNeeded()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, currentTabId)
    }

    /** 供 Fragment（例如首页菜单里的「日历」）切页用 */
    fun selectTab(itemId: Int) {
        if (binding.bottomNav.selectedItemId != itemId) {
            // 由 BottomNavigationView 回调监听器切页，避免重复触发
            binding.bottomNav.selectedItemId = itemId
        } else {
            showTab(itemId)
        }
    }

    private fun showTab(itemId: Int) {
        val tag = tagFor(itemId) ?: return
        currentTabId = itemId

        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        val target = fm.findFragmentByTag(tag) ?: createFragment(tag)
        if (fm.findFragmentByTag(tag) == null) {
            tx.add(R.id.pageContainer, target, tag)
        }
        // 只处理 5 个 tab 页面，避免误伤对话框等其它 Fragment
        TAB_TAGS.forEach { otherTag ->
            val other = fm.findFragmentByTag(otherTag) ?: return@forEach
            if (other !== target && !other.isHidden) tx.hide(other)
        }
        if (target.isHidden) tx.show(target)
        tx.commitNowAllowingStateLoss()
    }

    private fun createFragment(tag: String): Fragment = when (tag) {
        TAG_EVENTS -> EventsFragment()
        TAG_CALENDAR -> CalendarFragment()
        TAG_FESTIVAL -> FestivalFragment()
        TAG_PHOTO -> PhotoCategoriesFragment()
        TAG_NOTES -> NotesFragment()
        else -> MoreFragment()
    }

    private fun tagFor(itemId: Int): String? = when (itemId) {
        R.id.nav_events -> TAG_EVENTS
        R.id.nav_calendar -> TAG_CALENDAR
        R.id.nav_festival -> TAG_FESTIVAL
        R.id.nav_photo -> TAG_PHOTO
        R.id.nav_notes -> TAG_NOTES
        R.id.nav_more -> TAG_MORE
        else -> null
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

    private var checkingUpdate = false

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

    // ---------------------------------------------------------------
    // 倒数日页「从顶部下滑新建事件」
    // ---------------------------------------------------------------

    private var swipeStartY = 0f
    private var swipeHandled = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (currentTabId == R.id.nav_events) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    swipeStartY = ev.rawY
                    swipeHandled = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val fragment = supportFragmentManager.findFragmentByTag(TAG_EVENTS) as? EventsFragment
                    if (!swipeHandled && ev.rawY - swipeStartY > 120f &&
                        fragment?.canPullDownToAdd() == true
                    ) {
                        swipeHandled = true
                        startActivity(EditActivity.intent(this, null))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> swipeHandled = false
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private companion object {
        const val KEY_NOTIFICATION_ASKED = "notification_asked"
        const val KEY_TAB = "current_tab"

        const val TAG_EVENTS = "tab_events"
        const val TAG_CALENDAR = "tab_calendar"
        const val TAG_FESTIVAL = "tab_festival"
        const val TAG_PHOTO = "tab_photo"
        const val TAG_NOTES = "tab_notes"
        const val TAG_MORE = "tab_more"

        val TAB_TAGS = arrayOf(TAG_EVENTS, TAG_CALENDAR, TAG_FESTIVAL, TAG_PHOTO, TAG_NOTES, TAG_MORE)
    }
}
