package com.opendays.ui

import android.content.res.Configuration
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Android 15（targetSdk 35）强制 edge-to-edge 后，页面内容会绘制到状态栏/导航栏下面。
 * 这里统一给顶栏、底部内容和系统栏图标做适配，避免标题和状态栏/系统胶囊重叠。
 *
 * 注意：在 XML 里原本设置的 padding 基础上**叠加**系统栏高度，并且只在首次记录原始
 * padding，避免 insets 多次回调时 padding 被反复累加。
 */

private fun topInsetOf(insets: WindowInsetsCompat): Int {
    val bars = insets.getInsets(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    )
    return bars.top
}

private fun bottomInsetOf(insets: WindowInsetsCompat): Int {
    val bars = insets.getInsets(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    )
    return bars.bottom
}

/** 给顶栏（AppBarLayout 或自定义顶栏容器）补上状态栏/挖孔高度 */
fun View.applyTopInset() {
    val baseTop = paddingTop
    val baseLeft = paddingLeft
    val baseRight = paddingRight
    val baseBottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        v.setPadding(
            baseLeft,
            baseTop + topInsetOf(insets),
            baseRight,
            baseBottom
        )
        insets
    }
}

/** 给页面根容器或底部区域补上系统导航栏高度 */
fun View.applyBottomInset() {
    val baseTop = paddingTop
    val baseLeft = paddingLeft
    val baseRight = paddingRight
    val baseBottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        v.setPadding(
            baseLeft,
            baseTop,
            baseRight,
            baseBottom + bottomInsetOf(insets)
        )
        insets
    }
}

/** 同时补顶部和底部系统栏高度（用于页面根容器） */
fun View.applyVerticalInsets() {
    val baseTop = paddingTop
    val baseLeft = paddingLeft
    val baseRight = paddingRight
    val baseBottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        v.setPadding(
            baseLeft,
            baseTop + topInsetOf(insets),
            baseRight,
            baseBottom + bottomInsetOf(insets)
        )
        insets
    }
}

/**
 * 设置状态栏/导航栏图标深浅。
 *
 * @param whiteOnTopBar 顶栏是否为深色/蓝色/木纹背景（是则状态栏用白色图标）
 */
fun AppCompatActivity.applySystemBarIcons(whiteOnTopBar: Boolean) {
    val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    // 顶栏是深色/蓝色/木纹背景时状态栏始终用白色图标；白色顶栏则跟随深浅模式
    controller.isAppearanceLightStatusBars = if (whiteOnTopBar) false else !night
    controller.isAppearanceLightNavigationBars = !night
}
