package com.opendays

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.room.Room
import com.opendays.data.AppDatabase
import com.opendays.data.EventRepository
import com.opendays.data.Migrations
import com.opendays.data.NoteRepository
import com.opendays.data.PhotoRepository
import com.opendays.reminder.ReminderScheduler
import com.opendays.ui.EditViewModel
import com.opendays.ui.SettingsActivity
import com.opendays.widget.CountdownWidget

/**
 * 应用入口 —— 对应原版 `com.clover.daysmatter.DaysApplication`。
 *
 * 原版在这里 `Realm.init()` / `RealmConfiguration` 建库、灌内置分类、清理过期回收站。
 * 这里换成 Room 的等价写法：
 *  1. [onCreate] 里用 `Room.databaseBuilder` 建 [AppDatabase]（文件名 [AppDatabase.DB_NAME]）
 *  2. 注册 [AppDatabase.CALLBACK]，首次建库时写入 5 个内置分类
 *  3. 组装 [EventRepository]，全局只有一份，UI 层通过 `(application as App).repository` 取用
 *
 * 内存里只有 [database] 和 [repository] 两个引用，都是进程级单例；
 * 回收站清理（`purgeExpiredTrash`）不在这里做 —— 原版放在 onCreate 里会阻塞首帧，
 * 这里交给 MainActivity 用协程在首帧之后调用。
 */
class App : Application() {

    /** 进程内唯一数据库实例，由 [onCreate] 赋值 */
    lateinit var database: AppDatabase
        private set

    /** 进程内唯一仓库实例，由 [onCreate] 赋值 */
    lateinit var repository: EventRepository
        private set

    /** 进程内唯一照片仓库实例，由 [onCreate] 赋值 */
    lateinit var photoRepository: PhotoRepository
        private set

    /** 进程内唯一笔记仓库实例，由 [onCreate] 赋值 */
    lateinit var noteRepository: NoteRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        // 恢复用户在设置里选过的深浅模式（AppCompatDelegate 只保存在内存里，进程重启后需要重新应用）
        val prefs = getSharedPreferences(EditViewModel.PREFS_NAME, MODE_PRIVATE)
        val theme = prefs.getInt(SettingsActivity.KEY_THEME, SettingsActivity.THEME_FOLLOW_SYSTEM)
        AppCompatDelegate.setDefaultNightMode(
            when (theme) {
                SettingsActivity.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                SettingsActivity.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )

        database = Room.databaseBuilder(
            this,
            AppDatabase::class.java,
            AppDatabase.DB_NAME
        )
            // 迁移必须显式登记；不要用 fallbackToDestructiveMigration —— 那会删掉用户数据
            .addMigrations(*Migrations.ALL)
            .addCallback(AppDatabase.CALLBACK)
            .build()

        repository = EventRepository(
            eventDao = database.eventDao(),
            categoryDao = database.categoryDao(),
            onEventsChanged = {
                ReminderScheduler.rescheduleAll(this)
                CountdownWidget.refreshAll(this)
            }
        )

        photoRepository = PhotoRepository(
            context = this,
            photoDao = database.photoDao()
        )

        noteRepository = NoteRepository(database.noteDao())
    }

    companion object {
        /**
         * 进程内唯一实例。
         *
         * 给拿不到 `Context` 的位置（Receiver / Worker / 单例工具类）兜底用；
         * Activity/Fragment 里请优先走 `requireActivity().application as App`。
         */
        lateinit var instance: App
            private set
    }
}
