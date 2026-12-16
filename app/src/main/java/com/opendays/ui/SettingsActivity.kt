package com.opendays.ui

import android.os.Bundle
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.BuildConfig
import com.opendays.R
import com.opendays.databinding.ActivitySettingsBinding
import com.opendays.update.UpdateManager
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 设置页。
 *
 * 只保留「能用得到」的项：深色模式、回收站、检查更新、备份目录。
 * 原版设置页有 20+ 项（皮肤、字体、图标、小组件样式、云同步、Pro），全部去掉。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.settings_title)

        binding.appBar.applyTopInset()
        binding.root.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = false)

        setupTheme()
        setupTrash()
        setupUpdate()
    }

    // ---------------------------------------------------------------
    // 深色模式
    // ---------------------------------------------------------------

    private fun setupTheme() {
        val current = getPrefs().getInt(KEY_THEME, THEME_FOLLOW_SYSTEM)
        val labels = arrayOf(
            getString(R.string.settings_theme_system),
            getString(R.string.settings_theme_light),
            getString(R.string.settings_theme_dark)
        )
        binding.tvThemeValue.text = labels.getOrElse(current) { labels[0] }

        binding.rowTheme.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_theme)
                .setSingleChoiceItems(labels, current) { dialog, which ->
                    getPrefs().edit().putInt(KEY_THEME, which).apply()
                    binding.tvThemeValue.text = labels[which]
                    dialog.dismiss()
                    // 主题切换需要重建 Activity 才能全局生效
                    applyTheme(which)
                    recreate()
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
        }
    }

    private fun applyTheme(which: Int) {
        val mode = when (which) {
            THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    // ---------------------------------------------------------------
    // 回收站
    // ---------------------------------------------------------------

    private fun setupTrash() {
        binding.rowTrash.setOnClickListener {
            startActivity(android.content.Intent(this, TrashActivity::class.java))
        }

        binding.rowPurge.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_purge_trash)
                .setMessage(R.string.settings_purge_confirm)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.settings_purge_do) { _, _ ->
                    lifecycleScope.launch {
                        val repo = (application as App).repository
                        runCatching { repo.purgeExpiredTrash() }
                            .onSuccess {
                                Snackbar.make(
                                    binding.root,
                                    getString(R.string.settings_purge_done),
                                    Snackbar.LENGTH_LONG
                                ).show()
                            }
                            .onFailure {
                                Snackbar.make(binding.root, R.string.settings_purge_failed, Snackbar.LENGTH_LONG).show()
                            }
                    }
                }
                .show()
        }
    }

    // ---------------------------------------------------------------
    // 更新与备份
    // ---------------------------------------------------------------

    private fun setupUpdate() {
        binding.tvVersionValue.text = BuildConfig.VERSION_NAME

        binding.rowCheckUpdate.setOnClickListener {
            UpdateSheet.newInstance(manual = true).show(supportFragmentManager, UpdateSheet.TAG)
        }

        binding.rowBackupDir.setOnClickListener { showBackupInfo() }

        refreshBackupSummary()
    }

    private fun refreshBackupSummary() {
        lifecycleScope.launch {
            val dir = UpdateManager.backupDir(this@SettingsActivity)
            val count = dir.listFiles()?.count { it.isFile && it.name.endsWith(".json") } ?: 0
            binding.tvBackupValue.text = if (count == 0) {
                getString(R.string.settings_backup_empty)
            } else {
                String.format(Locale.CHINA, getString(R.string.settings_backup_count_fmt), count)
            }
        }
    }

    private fun showBackupInfo() {
        val dir = UpdateManager.backupDir(this)
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

        val message = buildString {
            append(getString(R.string.settings_data_safe_note))
            append("\n\n")
            if (files.isEmpty()) {
                append(getString(R.string.settings_backup_empty))
            } else {
                files.take(10).forEach { f ->
                    append("· ").append(f.name).append("\n")
                }
            }
            append("\n").append(dir.absolutePath)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_backup_dir)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // ---------------------------------------------------------------

    private fun getPrefs() = getSharedPreferences(EditViewModel.PREFS_NAME, MODE_PRIVATE)

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        const val KEY_THEME = "theme_mode"
        const val THEME_FOLLOW_SYSTEM = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2
    }
}
