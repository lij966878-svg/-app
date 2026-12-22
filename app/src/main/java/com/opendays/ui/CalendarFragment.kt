package com.opendays.ui

import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.graphics.Typeface
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.Holidays
import com.opendays.core.LunarCalendar
import com.opendays.core.QuickAddRules
import com.opendays.databinding.ActivityCalendarBinding
import com.opendays.databinding.DialogCalendarQuickAddBinding
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * 日历页（底部导航内的页面，不再单独开 Activity）。
 *
 * 复用原有 activity_calendar 布局与 CalendarViewModel/CalendarMonthAdapter；
 * 顶栏去掉返回箭头（在底部导航里直接切换），其余行为与原 CalendarActivity 一致。
 */
class CalendarFragment : Fragment() {

    private var _binding: ActivityCalendarBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: CalendarViewModel
    private val monthAdapter = CalendarMonthAdapter { cell -> showDayDetail(cell) }
    private var scrolledToCurrent = false

    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshFilterUi()
        viewModel.refresh()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = ActivityCalendarBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = ViewModelProvider(this)[CalendarViewModel::class.java]

        // 状态栏顶部 inset；底部由 MainActivity 的底部导航负责，不再补底部 inset
        binding.content.applyTopInset()
        // 底部导航直接切页，不需要返回箭头（保留占位，标题仍居中）
        binding.btnBack.visibility = View.INVISIBLE
        binding.btnBack.setOnClickListener(null)

        binding.listMonths.layoutManager = LinearLayoutManager(requireContext())
        binding.listMonths.adapter = monthAdapter
        binding.listMonths.itemAnimator = null

        binding.btnCalendarSettings.setOnClickListener {
            settingsLauncher.launch(CalendarSettingsActivity.intent(requireContext()))
        }
        binding.btnToday.setOnClickListener {
            viewModel.goToToday()
            scrolledToCurrent = false
        }

        binding.rowSource.setOnClickListener { showSourcePicker() }
        binding.rowFilterTarget.setOnClickListener {
            CalendarPrefs.setFilterTarget(requireContext(), !CalendarPrefs.filterTarget(requireContext()))
            refreshFilterUi()
            viewModel.refresh()
        }
        binding.rowFilterMilestone.setOnClickListener {
            CalendarPrefs.setFilterMilestone(requireContext(), !CalendarPrefs.filterMilestone(requireContext()))
            refreshFilterUi()
            viewModel.refresh()
        }
        binding.rowFilterRepeat.setOnClickListener {
            CalendarPrefs.setFilterRepeat(requireContext(), !CalendarPrefs.filterRepeat(requireContext()))
            refreshFilterUi()
            viewModel.refresh()
        }

        observe()
    }

    override fun onResume() {
        super.onResume()
        if (_binding == null) return
        refreshFilterUi()
        viewModel.refresh()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.listMonths.adapter = null
        _binding = null
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    if (!state.loaded) return@collect
                    monthAdapter.submitList(state.months)
                    if (!scrolledToCurrent && state.months.isNotEmpty()) {
                        scrolledToCurrent = true
                        val lm = binding.listMonths.layoutManager as? LinearLayoutManager
                        lm?.scrollToPositionWithOffset(
                            state.currentIndex.coerceIn(0, state.months.lastIndex), 0
                        )
                    }
                    binding.tvSource.text = getString(
                        when (state.source) {
                            CalendarSource.HOME -> R.string.calendar_source_home
                            CalendarSource.PINNED -> R.string.calendar_source_pinned
                        }
                    )
                }
            }
        }
    }

    private fun refreshFilterUi() {
        val ctx = requireContext()
        binding.ivFilterTarget.setImageResource(
            if (CalendarPrefs.filterTarget(ctx)) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
        binding.ivFilterMilestone.setImageResource(
            if (CalendarPrefs.filterMilestone(ctx)) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
        binding.ivFilterRepeat.setImageResource(
            if (CalendarPrefs.filterRepeat(ctx)) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
        binding.tvSource.text = getString(
            when (CalendarPrefs.source(ctx)) {
                CalendarSource.HOME -> R.string.calendar_source_home
                CalendarSource.PINNED -> R.string.calendar_source_pinned
            }
        )
    }

    private fun showSourcePicker() {
        val ctx = requireContext()
        val current = CalendarPrefs.source(ctx)
        val labels = arrayOf(
            getString(R.string.calendar_source_home),
            getString(R.string.calendar_source_pinned)
        )
        val index = if (current == CalendarSource.HOME) 0 else 1
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.calendar_source_home)
            .setSingleChoiceItems(labels, index) { dialog, which ->
                CalendarPrefs.setSource(
                    ctx,
                    if (which == 0) CalendarSource.HOME else CalendarSource.PINNED
                )
                refreshFilterUi()
                viewModel.refresh()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showDayDetail(cell: CalendarViewModel.CellUi) {
        viewLifecycleOwner.lifecycleScope.launch {
            val detail = viewModel.dayDetail(cell.year, cell.month, cell.day)
            val ctx = requireContext()
            val density = resources.displayMetrics.density
            fun dp(value: Int): Int = (value * density).toInt()
            val onSurface = MaterialColors.getColor(
                ctx, com.google.android.material.R.attr.colorOnSurface, 0xFF333333.toInt()
            )
            val onSurfaceVariant = MaterialColors.getColor(
                ctx, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF888888.toInt()
            )
            val accent = MaterialColors.getColor(
                ctx, com.google.android.material.R.attr.colorPrimary, 0xFF3B8DE8.toInt()
            )

            // 自定义内容：日期/农历/节日/节气若干行 + 可点击的事件列表
            val container = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(8), dp(24), dp(8))
            }
            fun addLine(text: String, color: Int, sizeSp: Float, bold: Boolean = false): TextView {
                val tv = TextView(ctx).apply {
                    this.text = text
                    setTextColor(color)
                    textSize = sizeSp
                    if (bold) setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(2), 0, dp(2))
                }
                container.addView(tv)
                return tv
            }

            addLine(detail.dateLabel, onSurface, 16f, bold = true)
            addLine(detail.lunarLabel, onSurfaceVariant, 13f)
            detail.solarFestival?.let {
                addLine(getString(R.string.calendar_day_dialog_solar, it), onSurfaceVariant, 13f)
            }
            detail.lunarFestival?.let {
                addLine(getString(R.string.calendar_day_dialog_lunar, it), onSurfaceVariant, 13f)
            }
            detail.termFestival?.let {
                addLine(getString(R.string.calendar_day_dialog_term, it), onSurfaceVariant, 13f)
            }
            container.addView(View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(1, dp(10))
            })

            if (detail.events.isEmpty()) {
                addLine(getString(R.string.calendar_day_dialog_no_events), onSurfaceVariant, 14f)
            } else {
                addLine(getString(R.string.calendar_day_events_hint), onSurfaceVariant, 12f)
            }

            var dialog: AlertDialog? = null
            detail.events.forEach { event ->
                // 同一天多个事件：按添加顺序自上而下排列，每个事件单独一行、可点击编辑
                val row = TextView(ctx).apply {
                    text = if (event.calendarOnly) {
                        getString(R.string.calendar_day_event_calendar_only, event.name)
                    } else {
                        event.name
                    }
                    setTextColor(if (event.calendarOnly) accent else onSurface)
                    textSize = 15f
                    setPadding(0, dp(9), 0, dp(9))
                    isClickable = true
                    setOnClickListener {
                        dialog?.dismiss()
                        openEdit(event.eventId)
                    }
                    setOnLongClickListener {
                        dialog?.dismiss()
                        confirmDeleteEvent(event)
                        true
                    }
                }
                container.addView(row)
            }

            dialog = MaterialAlertDialogBuilder(ctx)
                .setTitle("${cell.month}月${cell.day}日")
                .setView(container)
                .setNegativeButton(R.string.action_cancel, null)
                // 在日历里点某一天新建：不跳转到倒数日的新建页，而是弹出一个属于这一天的小界面
                .setPositiveButton(R.string.calendar_add_event) { _, _ ->
                    showQuickAddEvent(cell)
                }
                .show()
        }
    }

    /**
     * 日历里点某一天 →「添加事件」：弹出只属于这一天的小界面（不跳转到倒数日的新建页）。
     *
     * 界面上只有：日期（含农历/节日/节气）、一个事件名输入框、「添加」和「关闭」。
     * 添加后写入一条「仅在日历中显示」的事件：只在日历这一天显示，不进倒数日、不进提醒和小组件。
     */
    private fun showQuickAddEvent(cell: CalendarViewModel.CellUi) {
        val ctx = requireContext()
        val binding = DialogCalendarQuickAddBinding.inflate(layoutInflater)
        val due = Calendar.getInstance().apply {
            clear()
            set(cell.year, cell.month - 1, cell.day)
            DateHelper.zeroTime(this)
        }
        val lunar = LunarCalendar.from(due)

        binding.tvQuickDate.text = String.format(
            Locale.CHINA, "%d年%d月%d日 %s",
            cell.year, cell.month, cell.day, DateHelper.weekdayName(due)
        )
        // 第二行：农历，以及当天的节日 / 节气（有则并列显示）
        val festivalText = buildList {
            Holidays.solarNameOf(due)?.let { add(it) }
            Holidays.lunarNameOf(due)?.let { add(it) }
            Holidays.termNameOf(due)?.let { add(it) }
        }.distinct().joinToString("、")
        binding.tvQuickLunar.text = if (festivalText.isEmpty()) {
            "农历${lunar.shortText()}"
        } else {
            "农历${lunar.shortText()} · $festivalText"
        }

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setView(binding.root)
            .setCancelable(true)
            .create()

        fun submit() {
            val raw = binding.etQuickName.text?.toString().orEmpty()
            when (QuickAddRules.validateName(raw)) {
                QuickAddRules.NameError.EMPTY -> {
                    binding.tilQuickName.error = ctx.getString(R.string.calendar_quick_add_name_empty)
                    binding.etQuickName.requestFocus()
                }
                QuickAddRules.NameError.TOO_LONG -> {
                    binding.tilQuickName.error = String.format(
                        Locale.CHINA,
                        ctx.getString(R.string.calendar_quick_add_name_too_long),
                        QuickAddRules.MAX_NAME_LENGTH
                    )
                }
                null -> {
                    binding.tilQuickName.error = null
                    val name = QuickAddRules.normalizeName(raw)
                    binding.btnQuickSave.isEnabled = false
                    viewModel.addCalendarOnlyEvent(cell.year, cell.month, cell.day, name) { ok ->
                        if (_binding == null || !isAdded) return@addCalendarOnlyEvent
                        if (ok) {
                            dialog.dismiss()
                            if (_binding == null) return@addCalendarOnlyEvent
                            Snackbar.make(
                                binding.root,
                                ctx.getString(R.string.calendar_quick_added, name),
                                Snackbar.LENGTH_SHORT
                            ).show()
                        } else {
                            binding.btnQuickSave.isEnabled = true
                            binding.tilQuickName.error =
                                ctx.getString(R.string.calendar_quick_add_save_failed)
                        }
                    }
                }
            }
        }

        binding.btnQuickSave.setOnClickListener { submit() }
        binding.btnQuickClose.setOnClickListener { dialog.dismiss() }
        binding.etQuickName.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        dialog.setOnShowListener { binding.etQuickName.requestFocus() }
        dialog.show()
    }

    /** 长按某天详情里的事件：编辑 / 移到回收站 */
    private fun confirmDeleteEvent(event: CalendarViewModel.DayEventUi) {
        val items = arrayOf(
            getString(R.string.action_edit),
            getString(R.string.action_move_to_trash)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(event.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> openEdit(event.eventId)
                    1 -> {
                        viewModel.moveEventToTrash(event.eventId)
                        Toast.makeText(requireContext(), R.string.snackbar_moved_to_trash, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun openEdit(eventId: String?) {
        startActivity(EditActivity.intent(requireContext(), eventId))
    }
}
