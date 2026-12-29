package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.R
import com.opendays.core.NoteRules
import com.opendays.databinding.ActivityNoteEditBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * 笔记编辑页（类似系统备忘录）：标题 + 正文，自动保存。
 *
 *  - 新建：空白页，直接输入标题和正文；输入停顿 800ms 或离开页面时自动保存，空笔记不保存；
 *  - 编辑已有笔记：同样自动保存；删除需确认；
 *  - 标题留空也可以保存（列表用正文第一行当标题）；
 *  - 保存跑在独立于 Activity 的 [saveScope] 上，点「完成」/返回后即使页面立刻销毁也不会丢；
 *    用 [saveMutex] 串行化，新建时预先分配 id，重复触发只会 upsert 同一行。
 */
class NoteEditActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_NOTE_ID = "com.opendays.ui.extra.NOTE_ID"
        private const val AUTOSAVE_DELAY_MS = 800L

        fun intent(context: Context, noteId: String?): Intent =
            Intent(context, NoteEditActivity::class.java).apply {
                putExtra(EXTRA_NOTE_ID, noteId)
            }
    }

    private lateinit var binding: ActivityNoteEditBinding
    private val repository by lazy { (application as App).noteRepository }

    /** 与 Activity 生命周期解耦的保存作用域：finish 之后保存仍会落库 */
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val saveMutex = Mutex()

    private var noteId: String? = null

    /** 数据库里是否已经存在这一行（新建但还没保存时为 false） */
    private var persisted = false
    private var loadedTitle = ""
    private var loadedContent = ""
    private var suppressWatcher = false
    private var saving = false
    private var deleted = false
    private var lastQueuedKey: String? = null

    private val autosaveRunnable = Runnable { queueSave(showSnackbar = false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNoteEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.appBar.applyTopInset()
        binding.root.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = false)

        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.btnDeleteNote.setOnClickListener { confirmDelete() }
        binding.btnDoneNote.setOnClickListener {
            queueSave(showSnackbar = false)
            finish()
        }

        val incomingId = intent.getStringExtra(EXTRA_NOTE_ID)?.takeIf { it.isNotBlank() }
        if (incomingId == null) {
            // 新建：预先分配 id，自动保存多次触发也只写同一行
            noteId = UUID.randomUUID().toString()
            persisted = false
            loadingState(false)
            attachWatchers()
            binding.etNoteTitle.requestFocus()
        } else {
            noteId = incomingId
            loadingState(true)
            lifecycleScope.launch {
                val note = runCatching { repository.get(incomingId) }.getOrNull()
                if (note == null) {
                    Snackbar.make(binding.root, R.string.note_not_found, Snackbar.LENGTH_LONG).show()
                    finish()
                    return@launch
                }
                loadedTitle = note.title
                loadedContent = note.content
                persisted = true
                setTexts(note.title, note.content)
                binding.tvNoteUpdatedAt.text = getString(
                    R.string.note_updated_at_fmt, NoteRules.formatFullTime(note.updateAt)
                )
                binding.tvNoteUpdatedAt.visibility = View.VISIBLE
                loadingState(false)
                attachWatchers()
            }
        }
    }

    private fun loadingState(loading: Boolean) {
        binding.progressNote.visibility = if (loading) View.VISIBLE else View.GONE
        binding.etNoteTitle.isEnabled = !loading
        binding.etNoteContent.isEnabled = !loading
        if (loading) suppressWatcher = true
    }

    private fun attachWatchers() {
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                if (suppressWatcher) return
                scheduleAutosave()
            }
        }
        binding.etNoteTitle.addTextChangedListener(watcher)
        binding.etNoteContent.addTextChangedListener(watcher)
    }

    private fun setTexts(title: String, content: String) {
        suppressWatcher = true
        binding.etNoteTitle.setText(title)
        binding.etNoteContent.setText(content)
        suppressWatcher = false
        binding.etNoteContent.setSelection(content.length)
    }

    private fun scheduleAutosave() {
        binding.etNoteTitle.removeCallbacks(autosaveRunnable)
        binding.etNoteTitle.postDelayed(autosaveRunnable, AUTOSAVE_DELAY_MS)
    }

    private fun currentTitle(): String = binding.etNoteTitle.text?.toString().orEmpty().trim()

    private fun currentContent(): String = binding.etNoteContent.text?.toString().orEmpty().trim()

    private fun showUpdatedAt(millis: Long) {
        binding.tvNoteUpdatedAt.text = getString(R.string.note_updated_at_fmt, NoteRules.formatFullTime(millis))
        binding.tvNoteUpdatedAt.visibility = View.VISIBLE
    }

    /**
     * 排队保存一次。空笔记不落库；内容与上次已保存/已排队的一致时跳过。
     * 保存完成后把 loadedTitle/loadedContent 更新为已保存内容，供下次比较。
     */
    private fun queueSave(showSnackbar: Boolean) {
        if (deleted) return
        binding.etNoteTitle.removeCallbacks(autosaveRunnable)
        val title = currentTitle()
        val content = currentContent()
        if (NoteRules.isBlank(title, content)) return
        val unchanged = persisted && title == loadedTitle && content == loadedContent
        if (unchanged) {
            if (showSnackbar) Snackbar.make(binding.root, R.string.note_saved, Snackbar.LENGTH_SHORT).show()
            return
        }
        val key = title + "\u0000" + content
        if (key == lastQueuedKey && saving) return
        lastQueuedKey = key
        saving = true
        val id = noteId ?: UUID.randomUUID().toString().also { noteId = it }
        saveScope.launch {
            saveMutex.withLock {
                val result = runCatching { repository.save(id, title, content) }
                saving = false
                result.onSuccess { saved ->
                    persisted = true
                    loadedTitle = saved.title
                    loadedContent = saved.content
                    lastQueuedKey = null
                    if (!isFinishing && !isDestroyed) {
                        showUpdatedAt(saved.updateAt)
                        if (showSnackbar) {
                            Snackbar.make(binding.root, R.string.note_saved, Snackbar.LENGTH_SHORT).show()
                        }
                    }
                }.onFailure {
                    lastQueuedKey = null
                    if (!isFinishing && !isDestroyed) {
                        Snackbar.make(binding.root, R.string.note_save_failed, Snackbar.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun confirmDelete() {
        val id = noteId
        if (!persisted || id == null) {
            // 还没保存过的新笔记：直接关掉，不产生记录
            deleted = true
            suppressWatcher = true
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notes_delete_title)
            .setMessage(R.string.note_delete_message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                deleted = true
                binding.etNoteTitle.removeCallbacks(autosaveRunnable)
                suppressWatcher = true
                binding.etNoteTitle.setText("")
                binding.etNoteContent.setText("")
                saveScope.launch {
                    saveMutex.withLock {
                        // 等可能正在进行的自动保存写完，再删，避免删完又被写回
                        runCatching { repository.delete(id) }
                    }
                    if (!isFinishing && !isDestroyed) {
                        Snackbar.make(binding.root, R.string.note_deleted, Snackbar.LENGTH_SHORT).show()
                    }
                    finish()
                }
            }
            .show()
    }

    override fun onPause() {
        super.onPause()
        // 离开页面（返回键 / Home / 切应用）前保存，独立作用域保证 finish 后仍会落库
        queueSave(showSnackbar = false)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
