package com.opendays.ui

import android.content.Context
import android.util.AttributeSet
import androidx.core.content.ContextCompat
import com.google.android.material.bottomnavigation.BottomNavigationView

/**
 * 本应用底部导航（Material [BottomNavigationView] 的轻量定制）：
 *
 *  - **tab 上限放开**：Material 官方默认最多 5 项（第 6 项直接抛「Maximum number of items」）；
 *    本应用现在有 倒数日 / 日历 / 节日 / 照片 / 笔记 / 更多 共 6 个入口，重写 [getMaxItemCount] 放开；
 *  - 选中 / 未选中颜色由布局的 itemIconTint、itemTextColor 统一指定；
 *  - 选中指示器用布局里的 itemActiveIndicatorStyle（自定义胶囊：比默认更细更淡）。
 *
 * 注意：父类构造函数里就会调用 [getMaxItemCount] 来创建菜单，这里不能读取 init 之后才赋值的成员。
 */
class OpenDaysBottomNavView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.bottomNavigationStyle
) : BottomNavigationView(context, attrs, defStyleAttr) {

    override fun getMaxItemCount(): Int = MAX_ITEM_COUNT

    init {
        runCatching {
            val tint = ContextCompat.getColorStateList(context, com.opendays.R.color.nav_item_tint)
            itemIconTintList = tint
            itemTextColor = tint
        }
    }

    private companion object {
        const val MAX_ITEM_COUNT = 8
    }
}
