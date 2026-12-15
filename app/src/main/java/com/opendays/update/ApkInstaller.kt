package com.opendays.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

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

    /**
     * 下载的 APK 是否和当前安装的是同一个包、同一套签名。
     *
     * 签名不同时系统会拒绝覆盖安装，用户往往被迫卸载重装 —— 数据就丢了。
     * 所以在拉起系统安装器之前先拦截并给出明确提示，避免误走卸载。
     */
    fun isSameSigner(context: Context, apk: File): Boolean {
        if (!apk.exists()) return false
        return try {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return false
            if (archive.packageName != context.packageName) return false
            val installed = pm.getPackageInfo(context.packageName, flags)
            val a = signerSet(archive)
            val b = signerSet(installed)
            a.isNotEmpty() && a == b
        } catch (e: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun signerSet(info: PackageInfo): Set<String> {
        val certs: Array<android.content.pm.Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { si ->
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            } ?: emptyArray()
        } else {
            info.signatures ?: emptyArray()
        }
        return certs.map { cert ->
            MessageDigest.getInstance("SHA-256")
                .digest(cert.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
            .toSet()
    }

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
