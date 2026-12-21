package com.opendays.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opendays.R
import com.opendays.databinding.ActivityCalendarBinding
import kotlinx.coroutines.launch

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
            val message = buildString {
                append(detail.dateLabel).append("\n")
                append(detail.lunarLabel).append("\n")
                detail.solarFestival?.let {
                    append(getString(R.string.calendar_day_dialog_solar, it)).append("\n")
                }
                detail.lunarFestival?.let {
                    append(getString(R.string.calendar_day_dialog_lunar, it)).append("\n")
                }
                detail.termFestival?.let {
                    append(getString(R.string.calendar_day_dialog_term, it)).append("\n")
                }
                append("\n")
                if (detail.events.isEmpty()) {
                    append(getString(R.string.calendar_day_dialog_no_events))
                } else {
                    append(getString(R.string.calendar_day_dialog_events, detail.events.joinToString("、")))
                }
            }
            val ctx = requireContext()
            MaterialAlertDialogBuilder(ctx)
                .setTitle("${cell.month}月${cell.day}日")
                .setMessage(message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.fab_add) { _, _ -> openEdit(null) }
                .show()
        }
    }

    private fun openEdit(eventId: String?) {
        startActivity(EditActivity.intent(requireContext(), eventId))
    }
}
