package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.opendays.App
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.DayTicker
import com.opendays.core.FormatHelper
import com.opendays.core.Holidays
import com.opendays.core.LunarCalendar
import com.opendays.core.RepeatResolver
import com.opendays.core.SolarTerms
import com.opendays.databinding.ActivityEditBinding
import com.opendays.databinding.DialogRepeatBinding
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * 新建 / 编辑事件。
 *
 * 对应原版 EditActivity，但去掉了：背景图、颜色、图标、贴纸、分享图入口。
 */
class EditActivity : AppCompatActivity() {

    companion object {
        /** 从日历点击某一天新建事件：预先填好目标日期，并默认「仅在日历中显示」 */
        const val EXTRA_CALENDAR_ONLY = "com.opendays.ui.extra.CALENDAR_ONLY"
        const val EXTRA_PRESET_DUE_DATE = "com.opendays.ui.extra.PRESET_DUE_DATE"

        fun intent(context: Context, eventId: String?): Intent =
            Intent(context, EditActivity::class.java).apply {
                putExtra(EditViewModel.EXTRA_EVENT_ID, eventId)
            }

        /** 在日历里点某一天新建事件：日期预填为该天，且默认「仅在日历中显示」 */
        fun calendarIntent(context: Context, dueDate: Calendar): Intent =
            Intent(context, EditActivity::class.java).apply {
                putExtra(EXTRA_CALENDAR_ONLY, true)
                putExtra(EXTRA_PRESET_DUE_DATE, dueDate.timeInMillis)
            }
    }

    private lateinit var binding: ActivityEditBinding

    private val viewModel: EditViewModel by viewModels {
        val app = application as App
        EditViewModel.factory(
            repository = app.repository,
            eventId = intent.getStringExtra(EditViewModel.EXTRA_EVENT_ID),
            initialStyle = loadDateStyle(),
            initialCalendarOnly = intent.getBooleanExtra(EXTRA_CALENDAR_ONLY, false),
            initialDueDate = intent.getLongExtra(EXTRA_PRESET_DUE_DATE, 0L)
                .takeIf { it > 0L }
                ?.let { millis ->
                    Calendar.getInstance().apply { timeInMillis = millis }
                }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(
            if (viewModel.isNew) R.string.edit_title_create else R.string.edit_title_edit
        )

        // 顶栏避开状态栏/系统胶囊，底栏避开导航栏
        binding.appBar.applyTopInset()
        binding.root.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = false)

        bindInputs()
        observeState()
    }

    // ---------------------------------------------------------------
    // 输入
    // ---------------------------------------------------------------

    private fun bindInputs() {
        binding.etName.doAfterTextChanged { viewModel.onNameChanged(it ?: "") }

        binding.btnDueDate.setOnClickListener { pickDate(isEnd = false) }
        binding.btnEndDate.setOnClickListener { pickDate(isEnd = true) }
        binding.btnPreciseTime.setOnClickListener { pickTime() }
        binding.btnRepeat.setOnClickListener { showRepeatDialog() }

        binding.switchLunar.setOnCheckedChangeListener { _, v -> viewModel.onLunarToggled(v) }
        binding.switchHasEndDate.setOnCheckedChangeListener { _, v -> viewModel.onHasEndDateToggled(v) }
        binding.switchPrecise.setOnCheckedChangeListener { _, v -> viewModel.onPreciseToggled(v) }
        binding.switchIncludeDueDate.setOnCheckedChangeListener { _, v -> viewModel.onIncludeDueDateToggled(v) }
        binding.switchAlwaysOnTop.setOnCheckedChangeListener { _, v -> viewModel.onAlwaysOnTopToggled(v) }
        binding.switchCalendarOnly.setOnCheckedChangeListener { _, v -> viewModel.onCalendarOnlyToggled(v) }

        val labels = resources.getStringArray(R.array.edit_date_style_labels)
        (binding.actvDateStyle as? MaterialAutoCompleteTextView)?.setSimpleItems(labels)
        binding.actvDateStyle.setOnItemClickListener { _, _, position, _ ->
            viewModel.onDateStyleSelected(position)
        }

        binding.btnSave.setOnClickListener { viewModel.save() }
    }

    // ---------------------------------------------------------------
    // 选择器
    // ---------------------------------------------------------------

    private fun pickDate(isEnd: Boolean) {
        val state = viewModel.state.value
        val current = (if (isEnd) state.endDate else state.dueDate) ?: DateHelper.todayZero()

        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(if (isEnd) R.string.edit_picker_end_title else R.string.edit_picker_due_title)
            .setSelection(DateHelper.toPickerMillis(current))
            .build()

        picker.addOnPositiveButtonClickListener { millis ->
            // MaterialDatePicker 给的是 UTC 当天 0 点，按年月日还原成本地 0 点（跨时区不偏移）
            val cal = DateHelper.fromPickerMillis(millis)
            if (isEnd) viewModel.onEndDatePicked(cal) else viewModel.onDueDatePicked(cal)
        }
        picker.show(supportFragmentManager, if (isEnd) "picker_end" else "picker_due")
    }

    private fun pickTime() {
        val s = viewModel.state.value
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(s.preciseHour)
            .setMinute(s.preciseMinute)
            .setTitleText(R.string.edit_picker_time_title)
            .build()

        picker.addOnPositiveButtonClickListener {
            viewModel.onPreciseTimePicked(picker.hour, picker.minute)
        }
        picker.show(supportFragmentManager, "picker_time")
    }

    private fun showRepeatDialog() {
        val dialogBinding = DialogRepeatBinding.inflate(layoutInflater)
        val s = viewModel.state.value

        val radioMap = mapOf(
            RepeatResolver.RepeatType.NONE to dialogBinding.radioNone,
            RepeatResolver.RepeatType.WEEKLY to dialogBinding.radioWeekly,
            RepeatResolver.RepeatType.MONTHLY to dialogBinding.radioMonthly,
            RepeatResolver.RepeatType.YEARLY to dialogBinding.radioYearly,
            RepeatResolver.RepeatType.EVERY_N_DAYS to dialogBinding.radioEveryNDays,
            RepeatResolver.RepeatType.SOLAR_TERM to dialogBinding.radioSolarTerm,
            RepeatResolver.RepeatType.FLOATING_SOLAR to dialogBinding.radioFloatingSolar
        )
        // 只有目标日恰好是某个节气 / 母亲节、父亲节、感恩节时，才提供对应的专属重复选项
        dialogBinding.radioSolarTerm.visibility =
            if (SolarTerms.nameOf(s.dueDate) != null) View.VISIBLE else View.GONE
        dialogBinding.radioFloatingSolar.visibility =
            if (Holidays.floatingSolarNameOf(s.dueDate) != null) View.VISIBLE else View.GONE
        (radioMap[s.repeatType] ?: dialogBinding.radioNone).isChecked = true
        dialogBinding.etInterval.setText(s.interval.coerceAtLeast(1).toString())

        fun syncInterval() {
            // 只有「每 N 天」需要间隔输入；每周/月/年的间隔固定为 1
            dialogBinding.tilInterval.visibility =
                if (dialogBinding.radioEveryNDays.isChecked) View.VISIBLE else View.GONE
        }
        dialogBinding.groupRepeat.setOnCheckedChangeListener { _, _ -> syncInterval() }
        syncInterval()

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.repeat_dialog_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.edit_action_save) { _, _ ->
                val type = when {
                    dialogBinding.radioWeekly.isChecked -> RepeatResolver.RepeatType.WEEKLY
                    dialogBinding.radioMonthly.isChecked -> RepeatResolver.RepeatType.MONTHLY
                    dialogBinding.radioYearly.isChecked -> RepeatResolver.RepeatType.YEARLY
                    dialogBinding.radioEveryNDays.isChecked -> RepeatResolver.RepeatType.EVERY_N_DAYS
                    dialogBinding.radioSolarTerm.isChecked -> RepeatResolver.RepeatType.SOLAR_TERM
                    dialogBinding.radioFloatingSolar.isChecked -> RepeatResolver.RepeatType.FLOATING_SOLAR
                    else -> RepeatResolver.RepeatType.NONE
                }
                val interval = dialogBinding.etInterval.text?.toString()
                    ?.toIntOrNull()?.coerceIn(1, 365) ?: 1
                viewModel.onRepeatPicked(type, interval)
            }
            .show()
    }

    // ---------------------------------------------------------------
    // 渲染
    // ---------------------------------------------------------------

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { s ->
                    if (!s.loaded) return@collect
                    render(s)
                    if (s.saved && s.savedAt != handledSavedAt) {
                        handledSavedAt = s.savedAt
                        saveDateStyle(s.dateStyle)
                        finish()
                    }
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.messages.collect { resId ->
                    Snackbar.make(binding.root, resId, Snackbar.LENGTH_LONG).show()
                }
            }
        }

        // 页面停留跨过零点时刷新预览里的天数
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DayTicker.todayStarts().collect { _ ->
                    val s = viewModel.state.value
                    if (s.loaded && !s.saved) render(s)
                }
            }
        }
    }

    private var handledSavedAt = 0L

    private fun render(s: EditUiState) {
        if (binding.etName.text?.toString() != s.name) binding.etName.setText(s.name)

        binding.switchLunar.isChecked = s.lunar
        binding.switchHasEndDate.isChecked = s.hasEndDate
        binding.switchPrecise.isChecked = s.precise
        binding.switchIncludeDueDate.isChecked = s.includeDueDate
        binding.switchAlwaysOnTop.isChecked = s.alwaysOnTop
        binding.switchCalendarOnly.isChecked = s.calendarOnly
        binding.rowCalendarOnly.visibility = if (s.calendarOnlyOption) View.VISIBLE else View.GONE

        binding.rowEndDate.visibility = if (s.hasEndDate) View.VISIBLE else View.GONE
        binding.rowPreciseTime.visibility = if (s.precise) View.VISIBLE else View.GONE

        binding.btnDueDate.text = DateHelper.format(s.dueDate, s.dateStyle, s.lunar)
        binding.btnEndDate.text = s.endDate?.let { DateHelper.format(it, s.dateStyle, s.lunar) }
            ?: getString(R.string.edit_value_unset)
        binding.btnPreciseTime.text = String.format(
            Locale.CHINA, getString(R.string.edit_time_value_fmt), s.preciseHour, s.preciseMinute
        )

        binding.tvDatePreview.text = buildString {
            append(DateHelper.format(s.dueDate, s.dateStyle, s.lunar))
            if (s.lunar) {
                append(" · ")
                append(LunarCalendar.from(s.dueDate).shortText())
            }
        }

        binding.btnRepeat.text = when (s.repeatType) {
            RepeatResolver.RepeatType.NONE -> getString(R.string.repeat_none)
            RepeatResolver.RepeatType.WEEKLY -> getString(R.string.repeat_weekly)
            RepeatResolver.RepeatType.MONTHLY -> getString(R.string.repeat_monthly)
            RepeatResolver.RepeatType.YEARLY -> getString(R.string.repeat_yearly)
            RepeatResolver.RepeatType.EVERY_N_DAYS ->
                String.format(Locale.CHINA, getString(R.string.repeat_summary_fmt), s.interval)
            RepeatResolver.RepeatType.SOLAR_TERM -> getString(R.string.repeat_solar_term)
            RepeatResolver.RepeatType.FLOATING_SOLAR -> getString(R.string.repeat_floating_solar)
        }

        binding.btnSave.isEnabled = !s.saving

        binding.tvPreview.text = buildPreview(s)
    }

    private fun buildPreview(s: EditUiState): String {
        val today = DateHelper.todayZero()
        val name = s.name.trim()
        if (name.isEmpty()) return getString(R.string.edit_preview_empty)
        val state = FormatHelper.resolveState(
            dueDate = s.dueDate,
            endDate = s.endDate,
            hasEndDate = s.hasEndDate,
            today = today
        )
        val days = FormatHelper.dayCount(s.dueDate, today, s.includeDueDate)
        return when (state) {
            FormatHelper.State.TODAY -> getString(R.string.edit_preview_today, name)
            FormatHelper.State.UPCOMING ->
                getString(R.string.edit_preview_upcoming, name, days)
            FormatHelper.State.PASSED,
            FormatHelper.State.ACCUMULATED ->
                getString(R.string.edit_preview_passed, name, days)
        }
    }

    // ---------------------------------------------------------------
    // 日期格式偏好（纯显示，不入库）
    // ---------------------------------------------------------------

    private fun loadDateStyle(): DateHelper.DateStyle {
        val prefs = getSharedPreferences(EditViewModel.PREFS_NAME, MODE_PRIVATE)
        val index = prefs.getInt(EditViewModel.KEY_DATE_STYLE, 1)
        return EditViewModel.DATE_STYLE_OPTIONS.getOrNull(index) ?: EditViewModel.DEFAULT_DATE_STYLE
    }

    private fun saveDateStyle(style: DateHelper.DateStyle) {
        val index = EditViewModel.DATE_STYLE_OPTIONS.indexOf(style)
        if (index < 0) return
        getSharedPreferences(EditViewModel.PREFS_NAME, MODE_PRIVATE)
            .edit().putInt(EditViewModel.KEY_DATE_STYLE, index).apply()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}

/** EditText 文本变化回调（避免额外引入 core-ktx 的 textChanges 扩展） */
private fun EditText.doAfterTextChanged(block: (String?) -> Unit) {
    addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            block(s?.toString())
        }
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    })
}
