package com.opendays.update

import android.content.Context
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.opendays.App
import com.opendays.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 更新流程编排。
 *
 * 负责：
 *  1. 节流（每天最多自动检查一次）
 *  2. 「跳过此版本」记忆
 *  3. **安装前自动导出 JSON 备份** —— 这是「更新不丢数据」的最后一道保险
 */
object UpdateManager {

    private const val TAG = "UpdateManager"
    private const val PREFS = "update_prefs"
    private const val KEY_LAST_CHECK = "last_check_at"
    private const val KEY_LAST_FAILURE = "last_failure_at"
    private const val KEY_SKIPPED_VERSION = "skipped_version"
    private const val KEY_SKIPPED_VERSION_CODE = "skipped_version_code"
    private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000   // 24 小时
    private const val FAILURE_RETRY_MS = 60L * 60 * 1000         // 失败后 1 小时再试

    // ------------------------------------------------------------------
    // 节流与跳过
    // ------------------------------------------------------------------

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 是否到了可以自动检查的时间 */
    fun shouldAutoCheck(context: Context): Boolean {
        if (!UpdateSource.isConfigured()) return false
        val now = System.currentTimeMillis()
        val lastSuccess = prefs(context).getLong(KEY_LAST_CHECK, 0L)
        if (now - lastSuccess < CHECK_INTERVAL_MS) return false
        // 自动检查失败后 1 小时内不再重复打扰；超过 1 小时下次启动再试
        val lastFailure = prefs(context).getLong(KEY_LAST_FAILURE, 0L)
        return now - lastFailure >= FAILURE_RETRY_MS
    }

    fun markChecked(context: Context) {
        prefs(context).edit()
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            .remove(KEY_LAST_FAILURE)
            .apply()
    }

    fun markFailed(context: Context) {
        prefs(context).edit()
            .putLong(KEY_LAST_FAILURE, System.currentTimeMillis())
            .apply()
    }

    fun skipVersion(context: Context, version: String) {
        prefs(context).edit()
            .putString(KEY_SKIPPED_VERSION, version)
            .apply()
    }

    fun isSkipped(context: Context, version: String): Boolean =
        prefs(context).getString(KEY_SKIPPED_VERSION, null) == version

    fun clearSkip(context: Context) {
        prefs(context).edit().remove(KEY_SKIPPED_VERSION).apply()
    }

    fun currentVersion(): String = BuildConfig.VERSION_NAME

    // ------------------------------------------------------------------
    // 检查
    // ------------------------------------------------------------------

    suspend fun check(context: Context, manual: Boolean = false): UpdateCheck {
        val result = UpdateSource.check(currentVersion())
        if (result is UpdateCheck.Failed) {
            markFailed(context)
        } else {
            markChecked(context)
        }
        Log.i(TAG, "检查结果：$result")
        return result
    }

    // ------------------------------------------------------------------
    // 安装前备份（数据安全核心）
    // ------------------------------------------------------------------

    /**
     * 在安装新版本前，把全部数据导出成 JSON。
     *
     * 为什么需要它：
     *   正常覆盖安装不会动 /data/data 下的数据库，数据是安全的。
     *   但总有意外 —— 签名不匹配被迫卸载、清理工具误删、系统迁移失败。
     *   有这份备份，最坏情况下也能从「设置 → 导入」恢复。
     *
     * 存到 app 专属外部目录（不需要存储权限，卸载后仍保留）：
     *   Android/data/com.opendays.countdown/files/backups/
     */
    suspend fun backupBeforeUpdate(
        context: Context,
        fromVersion: String,
        toVersion: String
    ): File? = withContext(Dispatchers.IO) {
        try {
            val app = context.applicationContext as App
            val json = app.repository.exportJson()

            val dir = File(context.getExternalFilesDir(null), "backups").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(dir, "pre-update-$fromVersion-to-$toVersion-$stamp.json")
            file.writeText(json, Charsets.UTF_8)

            pruneOldBackups(dir, keep = 5)
            mirrorToPublicDownloads(context, file)
            Log.i(TAG, "更新前备份完成：${file.absolutePath} (${file.length()} bytes)")
            file
        } catch (e: Exception) {
            Log.w(TAG, "更新前备份失败（不阻断更新）", e)
            null
        }
    }

    /** 只保留最近 [keep] 份备份 */
    private fun pruneOldBackups(dir: File, keep: Int) {
        dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(keep)
            ?.forEach { runCatching { it.delete() } }
    }

    /** 备份目录，给设置页展示用 */
    fun backupDir(context: Context): File =
        File(context.getExternalFilesDir(null), "backups")

    /**
     * 再往手机公共「下载/OpenDaysBackups」放一份。
     *
     * app 专属的 Android/data 目录在卸载或部分系统清理工具下可能一起消失；
     * 公共 Downloads 下的备份在卸载后仍在，最坏情况能手动导回来。
     * Android 10+ 走 MediaStore，无需存储权限；更低版本忽略该镜像。
     */
    private fun mirrorToPublicDownloads(context: Context, file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/OpenDaysBackups"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            val done = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
            Log.i(TAG, "更新前备份已镜像到公共下载目录：${file.name}")
        } catch (e: Exception) {
            Log.w(TAG, "镜像备份到公共下载目录失败（不影响更新）", e)
        }
    }
}
