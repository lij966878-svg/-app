package com.opendays.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opendays.App
import com.opendays.R
import com.opendays.core.NoteRules
import com.opendays.data.NoteEntity
import com.opendays.databinding.FragmentNotesBinding
import com.opendays.databinding.ItemNoteBinding
import kotlinx.coroutines.launch

/**
 * 笔记页（底部导航「笔记」）：类似手机自带备忘录。
 *
 *  - 列表：笔记卡片（标题 / 正文摘要 / 修改时间），右上角 + 新建，点卡片进入编辑；
 *  - 长按笔记：删除（带确认）；
 *  - 右上角菜单：清空全部笔记（带确认）；
 *  - 数据全部存在本机 Room（notes 表），不上传任何地方。
 */
class NotesFragment : Fragment() {

    private var _binding: FragmentNotesBinding? = null
    private val binding get() = _binding!!
    private val repository by lazy { (requireContext().applicationContext as App).noteRepository }
    private val adapter = NoteAdapter(
        onClick = { note -> openEditor(note.noteId) },
        onLongClick = { note -> confirmDelete(note) }
    )

    /** 编辑页保存/删除后返回时刷新（Room Flow 也会自动推刷新，这里保证时间文案更新） */
    private val editorLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshList() }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNotesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.appBar.applyTopInset()
        binding.toolbar.inflateMenu(R.menu.menu_notes)
        binding.toolbar.setOnMenuItemClickListener { item -> onMenuItem(item) }

        binding.recyclerNotes.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerNotes.adapter = adapter

        binding.btnEmptyAdd.setOnClickListener { openEditor(null) }

        observe()
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.recyclerNotes.adapter = null
        _binding = null
    }

    private fun onMenuItem(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_add_note -> {
            openEditor(null); true
        }
        R.id.action_clear_notes -> {
            confirmClearAll(); true
        }
        else -> false
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.observeAll().collect { notes ->
                    adapter.submitList(notes)
                    renderState(notes)
                }
            }
        }
    }

    private fun refreshList() {
        if (_binding == null) return
        adapter.notifyDataSetChanged()
    }

    private fun renderState(notes: List<NoteEntity>) {
        val empty = notes.isEmpty()
        binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
        binding.recyclerNotes.visibility = if (empty) View.GONE else View.VISIBLE
        binding.tvNotesCount.text = if (empty) "" else getString(R.string.notes_count_fmt, notes.size)
    }

    private fun openEditor(noteId: String?) {
        editorLauncher.launch(NoteEditActivity.intent(requireContext(), noteId))
    }

    private fun confirmDelete(note: NoteEntity) {
        val title = NoteRules.displayTitle(note.title, note.content)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.notes_delete_title)
            .setMessage(getString(R.string.notes_delete_message_fmt, title))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching { repository.delete(note.noteId) }
                }
            }
            .show()
    }

    private fun confirmClearAll() {
        if (adapter.currentList.isEmpty()) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.notes_clear_title)
            .setMessage(R.string.notes_clear_message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.notes_clear_confirm) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching {
                        repository.all().forEach { repository.delete(it.noteId) }
                    }
                }
            }
            .show()
    }

    // ------------------------------------------------------------------

    private class NoteAdapter(
        private val onClick: (NoteEntity) -> Unit,
        private val onLongClick: (NoteEntity) -> Unit
    ) : ListAdapter<NoteEntity, NoteAdapter.Holder>(Diff) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemNoteBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(getItem(position))
        }

        inner class Holder(
            private val binding: ItemNoteBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(note: NoteEntity) {
                val ctx = binding.root.context
                binding.tvNoteTitle.text = NoteRules.displayTitle(note.title, note.content)
                val preview = NoteRules.preview(note.content)
                binding.tvNotePreview.text = preview
                binding.tvNotePreview.visibility = if (preview.isEmpty()) View.GONE else View.VISIBLE
                binding.tvNoteTime.text = NoteRules.formatTime(note.updateAt)

                // 第一条笔记的左侧色条用强调色，其余用淡色，列表更有层次
                val accent = ContextCompat.getColor(ctx, R.color.note_accent)
                val soft = ContextCompat.getColor(ctx, R.color.note_accent_soft)
                binding.viewAccent.setBackgroundColor(if (bindingAdapterPosition == 0) accent else soft)

                binding.root.setOnClickListener { onClick(note) }
                binding.root.setOnLongClickListener {
                    onLongClick(note)
                    true
                }
            }
        }

        private object Diff : DiffUtil.ItemCallback<NoteEntity>() {
            override fun areItemsTheSame(oldItem: NoteEntity, newItem: NoteEntity): Boolean =
                oldItem.noteId == newItem.noteId

            override fun areContentsTheSame(oldItem: NoteEntity, newItem: NoteEntity): Boolean =
                oldItem == newItem
        }
    }
}
