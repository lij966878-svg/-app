package com.opendays.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.R
import com.opendays.data.EventEntity
import com.opendays.databinding.FragmentEventsBinding
import kotlinx.coroutines.launch

/**
 * 倒数日首页（底部导航第 1 页）。
 *
 * 顶部保留撕页大卡，下方为原版双列事件卡片网格；
 * 支持点卡片编辑、长按菜单、左右滑动移到回收站、顶部下滑新建。
 */
class EventsFragment : Fragment() {

    private var _binding: FragmentEventsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MainViewModel by lazy {
        ViewModelProvider(this)[MainViewModel::class.java]
    }

    private val adapter = EventAdapter(
        // 点击卡片 / 首页大卡：进入大卡片详情页（可看大数字、存为图片、分享）
        onEventClick = { entity -> openDetail(entity.eventId) },
        onHeroClick = { eventId -> openDetail(eventId) },
        onEventLongClick = { entity -> showRowActions(entity) },
        onTogglePin = { entity -> viewModel.setOnTop(entity.eventId, !entity.alwaysOnTop) }
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentEventsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.appBar.applyTopInset()
        binding.toolbar.inflateMenu(R.menu.menu_main)
        binding.toolbar.setOnMenuItemClickListener { item -> onMenuItem(item) }

        // 原版双列卡片网格；顶部撕页大卡占满整行
        val grid = GridLayoutManager(requireContext(), 2)
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = adapter.spanSizeOf(position)
        }
        binding.recyclerEvents.layoutManager = grid
        binding.recyclerEvents.adapter = adapter

        setupSwipeToTrash()
        observeState()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.recyclerEvents.adapter = null
        _binding = null
    }

    /** 供 MainActivity 判断：列表在顶部时，下滑手势可以触发「新建事件」 */
    fun canPullDownToAdd(): Boolean {
        val b = _binding ?: return false
        return !b.recyclerEvents.canScrollVertically(-1)
    }

    private fun onMenuItem(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_add -> {
            openEdit(null); true
        }
        R.id.action_calendar -> {
            (activity as? MainActivity)?.selectTab(R.id.nav_calendar); true
        }
        R.id.action_settings -> {
            startActivity(Intent(requireContext(), SettingsActivity::class.java)); true
        }
        R.id.action_trash -> {
            startActivity(Intent(requireContext(), TrashActivity::class.java)); true
        }
        R.id.action_import_export -> {
            ImportExportSheet().show(parentFragmentManager, ImportExportSheet.TAG); true
        }
        else -> false
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    adapter.submitList(state.rows)
                    val empty = state.isEmpty
                    binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.recyclerEvents.visibility = if (empty) View.GONE else View.VISIBLE
                }
            }
        }
    }

    private fun setupSwipeToTrash() {
        val callback = object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                val item = adapter.currentList.getOrNull(viewHolder.bindingAdapterPosition)
                return if (item is ListRow.Event) {
                    makeMovementFlags(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT)
                } else {
                    0
                }
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.bindingAdapterPosition
                val row = adapter.currentList.getOrNull(position) as? ListRow.Event ?: run {
                    adapter.notifyItemChanged(position)
                    return
                }
                moveToTrashWithUndo(row.row.entity.eventId)
            }
        }
        ItemTouchHelper(callback).attachToRecyclerView(binding.recyclerEvents)
    }

    private fun moveToTrashWithUndo(eventId: String) {
        viewModel.moveToTrash(eventId)
        Snackbar.make(binding.root, R.string.snackbar_moved_to_trash, Snackbar.LENGTH_LONG)
            .setAction(R.string.action_undo) { viewModel.undoMoveToTrash(eventId) }
            .show()
    }

    private fun showRowActions(entity: EventEntity) {
        val pinned = entity.alwaysOnTop
        val items = arrayOf(
            getString(if (pinned) R.string.action_unpin else R.string.action_pin),
            getString(R.string.action_view_card),
            getString(R.string.action_edit),
            getString(R.string.action_move_to_trash)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(entity.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> viewModel.setOnTop(entity.eventId, !pinned)
                    1 -> openDetail(entity.eventId)
                    2 -> openEdit(entity.eventId)
                    3 -> moveToTrashWithUndo(entity.eventId)
                }
            }
            .show()
    }

    private fun openEdit(eventId: String?) {
        startActivity(EditActivity.intent(requireContext(), eventId))
    }

    private fun openDetail(eventId: String?) {
        if (eventId.isNullOrBlank()) return
        startActivity(DetailActivity.intent(requireContext(), eventId))
    }
}
