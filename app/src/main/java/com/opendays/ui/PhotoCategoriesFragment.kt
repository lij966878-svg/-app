package com.opendays.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.R
import com.opendays.data.PhotoCategorySummary
import com.opendays.databinding.ActivityPhotoCategoriesBinding
import com.opendays.databinding.ItemPhotoCategoryAddBinding
import com.opendays.databinding.ItemPhotoCategoryBinding
import kotlinx.coroutines.launch

/**
 * 照片页（底部导航第 4 页，方向C 相册抽屉）：按分类展示照片封面墙。
 *
 * 页面在 MainActivity 内切换，不再单独开 Activity；点分类仍进入宫格页 PhotoGalleryActivity。
 */
class PhotoCategoriesFragment : Fragment() {

    private var _binding: ActivityPhotoCategoriesBinding? = null
    private val binding get() = _binding!!
    private val repository by lazy { (requireContext().applicationContext as App).photoRepository }

    private val adapter = CategoryAdapter(
        onClick = { summary -> openGallery(summary) },
        onLongClick = { summary -> showCategoryActions(summary) },
        onAddClick = { createCategory() }
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = ActivityPhotoCategoriesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.appBar.applyTopInset()
        binding.toolbar.inflateMenu(R.menu.menu_photo_categories)
        binding.toolbar.setOnMenuItemClickListener { item -> onMenuItem(item) }

        binding.recyclerCategories.layoutManager = GridLayoutManager(requireContext(), GRID_COLUMNS)
        binding.recyclerCategories.adapter = adapter

        observe()
        cleanupOrphans()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.recyclerCategories.adapter = null
        _binding = null
    }

    private fun onMenuItem(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_add_category -> {
            createCategory(); true
        }
        else -> false
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.observeCategorySummaries().collect { list ->
                    val entries: List<Entry> = buildList {
                        list.forEach { add(Entry.Category(it)) }
                        add(Entry.Add)
                    }
                    adapter.submitList(entries)
                    // 分类墙里始终有「新建分类」卡片，空列表时直接用卡片引导，不再叠空状态图
                    binding.emptyState.visibility = View.GONE
                    binding.recyclerCategories.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun cleanupOrphans() {
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching { repository.cleanupOrphans() }
        }
    }

    private fun openGallery(summary: PhotoCategorySummary) {
        startActivity(PhotoGalleryActivity.intent(requireContext(), summary.categoryId, summary.name))
    }

    private fun createCategory() {
        viewLifecycleOwner.lifecycleScope.launch {
            val existing = runCatching { repository.categoryNames() }.getOrDefault(emptyList())
            PhotoDialogs.promptName(
                activity = requireActivity() as AppCompatActivity,
                title = getString(R.string.photo_new_category),
                initial = "",
                existingNames = existing
            ) { name ->
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching { repository.createCategory(name) }
                        .onSuccess {
                            Snackbar.make(
                                binding.root,
                                getString(R.string.photo_category_created, name),
                                Snackbar.LENGTH_SHORT
                            ).show()
                        }
                        .onFailure {
                            Snackbar.make(
                                binding.root, R.string.photo_category_create_failed, Snackbar.LENGTH_LONG
                            ).show()
                        }
                }
            }
        }
    }

    private fun showCategoryActions(summary: PhotoCategorySummary) {
        val items = arrayOf(
            getString(R.string.photo_rename_category),
            getString(R.string.photo_delete_category)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(summary.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> renameCategory(summary)
                    1 -> confirmDeleteCategory(summary)
                }
            }
            .show()
    }

    private fun renameCategory(summary: PhotoCategorySummary) {
        viewLifecycleOwner.lifecycleScope.launch {
            val existing = runCatching { repository.categoryNames(excludeId = summary.categoryId) }
                .getOrDefault(emptyList())
            PhotoDialogs.promptName(
                activity = requireActivity() as AppCompatActivity,
                title = getString(R.string.photo_rename_category),
                initial = summary.name,
                existingNames = existing
            ) { name ->
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching { repository.renameCategory(summary.categoryId, name) }
                        .onSuccess { renamed ->
                            if (renamed) {
                                Snackbar.make(
                                    binding.root, R.string.photo_category_renamed, Snackbar.LENGTH_SHORT
                                ).show()
                            }
                        }
                }
            }
        }
    }

    private fun confirmDeleteCategory(summary: PhotoCategorySummary) {
        val message = if (summary.photoCount > 0) {
            getString(
                R.string.photo_delete_category_confirm,
                summary.name,
                summary.photoCount
            )
        } else {
            getString(R.string.photo_delete_category_confirm_empty, summary.name)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.photo_delete_category)
            .setMessage(message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    runCatching { repository.deleteCategory(summary.categoryId) }
                        .onSuccess {
                            Snackbar.make(binding.root, R.string.photo_category_deleted, Snackbar.LENGTH_SHORT)
                                .show()
                        }
                        .onFailure {
                            Snackbar.make(binding.root, R.string.photo_category_delete_failed, Snackbar.LENGTH_LONG)
                                .show()
                        }
                }
            }
            .show()
    }

    // ---------------------------------------------------------------

    /** 分类墙条目：真实分类或最后一张「新建分类」卡 */
    private sealed interface Entry {
        data class Category(val summary: PhotoCategorySummary) : Entry
        data object Add : Entry
    }

    private class CategoryAdapter(
        private val onClick: (PhotoCategorySummary) -> Unit,
        private val onLongClick: (PhotoCategorySummary) -> Unit,
        private val onAddClick: () -> Unit
    ) : ListAdapter<Entry, RecyclerView.ViewHolder>(Diff) {

        override fun getItemViewType(position: Int): Int = when (getItem(position)) {
            is Entry.Category -> TYPE_CATEGORY
            Entry.Add -> TYPE_ADD
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_ADD) {
                AddHolder(ItemPhotoCategoryAddBinding.inflate(inflater, parent, false))
            } else {
                Holder(ItemPhotoCategoryBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val entry = getItem(position)) {
                is Entry.Category -> (holder as Holder).bind(entry.summary)
                Entry.Add -> (holder as AddHolder).bind(onAddClick)
            }
        }

        private inner class AddHolder(
            private val binding: ItemPhotoCategoryAddBinding
        ) : RecyclerView.ViewHolder(binding.root) {
            fun bind(action: () -> Unit) {
                binding.root.setOnClickListener { action() }
            }
        }

        inner class Holder(
            private val binding: ItemPhotoCategoryBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(item: PhotoCategorySummary) {
                val ctx = binding.root.context
                binding.tvCategoryName.text = item.name
                binding.tvCategoryCount.text = ctx.getString(
                    R.string.photo_category_count_short_fmt, item.photoCount
                )
                val coverIsVideo = !item.coverMimeType.isNullOrBlank() &&
                    item.coverMimeType.startsWith("video/")
                val coverIsMotion = item.coverMotionKind != null &&
                    item.coverMotionKind != com.opendays.data.PhotoEntity.MOTION_NONE
                binding.ivCover.contentDescription = ctx.getString(
                    if (coverIsVideo) R.string.photo_category_cover_video_desc
                    else R.string.photo_category_cover_desc,
                    item.name, item.photoCount
                )
                binding.tvCoverVideoBadge.visibility =
                    if (coverIsVideo) View.VISIBLE else View.GONE
                binding.tvCoverMotionBadge.visibility =
                    if (coverIsMotion) View.VISIBLE else View.GONE
                val coverName = item.coverFileName
                if (coverName.isNullOrBlank()) {
                    binding.ivCover.setImageDrawable(null)
                    binding.ivCover.tag = null
                    binding.tvCoverInitial.visibility = View.VISIBLE
                    binding.tvCoverInitial.text = item.name.take(1)
                } else {
                    binding.tvCoverInitial.visibility = View.GONE
                    val repo = (ctx.applicationContext as App).photoRepository
                    PhotoImageLoader.loadThumb(
                        imageView = binding.ivCover,
                        key = if (coverIsMotion) "cover-motion:$coverName" else "cover:$coverName",
                        source = if (coverIsMotion) repo.motionCoverForName(coverName) else repo.fileForName(coverName),
                        thumb = repo.thumbForFileName(coverName),
                        targetPx = 480
                    )
                }
                binding.root.setOnClickListener { onClick(item) }
                binding.root.setOnLongClickListener {
                    onLongClick(item)
                    true
                }
            }
        }

        private object Diff : DiffUtil.ItemCallback<Entry>() {
            override fun areItemsTheSame(oldItem: Entry, newItem: Entry): Boolean = when {
                oldItem is Entry.Category && newItem is Entry.Category ->
                    oldItem.summary.categoryId == newItem.summary.categoryId
                oldItem is Entry.Add && newItem is Entry.Add -> true
                else -> false
            }

            override fun areContentsTheSame(oldItem: Entry, newItem: Entry): Boolean =
                oldItem == newItem
        }

        private companion object {
            const val TYPE_CATEGORY = 0
            const val TYPE_ADD = 1
        }
    }

    companion object {
        private const val GRID_COLUMNS = 2
    }
}
