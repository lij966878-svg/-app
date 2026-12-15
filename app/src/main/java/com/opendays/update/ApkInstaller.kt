package com.opendays.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * APK 安装。
 *
 * 三个前提，缺一个装不上：
 *  1. `REQUEST_INSTALL_PACKAGES` 权限已在 Manifest 声明
 *  2. Android 8.0+ 用户已授权「安装未知应用」（需要跳到系统设置让用户开）
 *  3. APK 与本机已装版本的签名一致 —— 否则系统直接拒绝
 *     （这也是为什么 release 必须用固定 keystore）
 */
object ApkInstaller {

    /** Android 8.0+ 需要检查是否允许安装未知来源 */
    fun needsUnknownSourcePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return !context.packageManager.canRequestPackageInstalls()
    }

    /** 跳到「安装未知应用」授权页 */
    fun openUnknownSourceSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    /**
     * 触发安装。
     * @return true 表示已发出安装请求；false 表示权限不足，调用方应引导用户去设置
     */
    fun install(context: Context, apk: File): Boolean {
        if (!apk.exists()) return false
        if (needsUnknownSourcePermission(context)) return false

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
