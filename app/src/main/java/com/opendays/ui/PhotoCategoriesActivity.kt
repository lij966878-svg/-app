package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.R
import com.opendays.data.PhotoCategorySummary
import com.opendays.databinding.ActivityPhotoCategoriesBinding
import com.opendays.databinding.ItemPhotoCategoryBinding
import kotlinx.coroutines.launch

/**
 * 照片首页：按分类（自拍 / 散步 …）展示照片分支。
 *
 * 照片不会直接堆在这个页面：用户先看到分类卡片（封面 + 数量），
 * 点进某个分类再查看/添加该分类下的照片。
 */
class PhotoCategoriesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhotoCategoriesBinding
    private val repository by lazy { (application as App).photoRepository }

    private val adapter = CategoryAdapter(
        onClick = { summary -> openGallery(summary) },
        onLongClick = { summary -> showCategoryActions(summary) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPhotoCategoriesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = getString(R.string.photo_title)
        binding.appBar.applyTopInset()
        binding.root.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = true)

        binding.recyclerCategories.layoutManager = LinearLayoutManager(this)
        binding.recyclerCategories.adapter = adapter

        observe()
        cleanupOrphans()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.observeCategorySummaries().collect { list ->
                    adapter.submitList(list)
                    val empty = list.isEmpty()
                    binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.recyclerCategories.visibility = if (empty) View.GONE else View.VISIBLE
                }
            }
        }
    }

    private fun cleanupOrphans() {
        lifecycleScope.launch {
            runCatching { repository.cleanupOrphans() }
        }
    }

    private fun openGallery(summary: PhotoCategorySummary) {
        startActivity(PhotoGalleryActivity.intent(this, summary.categoryId, summary.name))
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_photo_categories, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_add_category -> {
            createCategory(); true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun createCategory() {
        lifecycleScope.launch {
            val existing = runCatching { repository.categoryNames() }.getOrDefault(emptyList())
            PhotoDialogs.promptName(
                activity = this@PhotoCategoriesActivity,
                title = getString(R.string.photo_new_category),
                initial = "",
                existingNames = existing
            ) { name ->
                lifecycleScope.launch {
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
        MaterialAlertDialogBuilder(this)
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
        lifecycleScope.launch {
            val existing = runCatching { repository.categoryNames(excludeId = summary.categoryId) }
                .getOrDefault(emptyList())
            PhotoDialogs.promptName(
                activity = this@PhotoCategoriesActivity,
                title = getString(R.string.photo_rename_category),
                initial = summary.name,
                existingNames = existing
            ) { name ->
                lifecycleScope.launch {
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
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.photo_delete_category)
            .setMessage(message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                lifecycleScope.launch {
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

    override fun onDestroy() {
        super.onDestroy()
        binding.recyclerCategories.adapter = null
    }

    // ---------------------------------------------------------------

    private class CategoryAdapter(
        private val onClick: (PhotoCategorySummary) -> Unit,
        private val onLongClick: (PhotoCategorySummary) -> Unit
    ) : ListAdapter<PhotoCategorySummary, CategoryAdapter.Holder>(Diff) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemPhotoCategoryBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(getItem(position))
        }

        inner class Holder(
            private val binding: ItemPhotoCategoryBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(item: PhotoCategorySummary) {
                val ctx = binding.root.context
                binding.tvCategoryName.text = item.name
                binding.tvCategoryCount.text = ctx.getString(
                    R.string.photo_category_count_fmt, item.photoCount
                )
                val coverName = item.coverFileName
                if (coverName.isNullOrBlank()) {
                    binding.ivCover.setImageDrawable(null)
                    binding.ivCover.tag = null
                } else {
                    val repo = (ctx.applicationContext as App).photoRepository
                    PhotoImageLoader.loadThumb(
                        imageView = binding.ivCover,
                        key = "cover:$coverName",
                        source = repo.fileForName(coverName),
                        thumb = repo.thumbForFileName(coverName),
                        targetPx = 200
                    )
                }
                binding.root.setOnClickListener { onClick(item) }
                binding.root.setOnLongClickListener {
                    onLongClick(item)
                    true
                }
            }
        }

        private object Diff : DiffUtil.ItemCallback<PhotoCategorySummary>() {
            override fun areItemsTheSame(
                oldItem: PhotoCategorySummary,
                newItem: PhotoCategorySummary
            ): Boolean = oldItem.categoryId == newItem.categoryId

            override fun areContentsTheSame(
                oldItem: PhotoCategorySummary,
                newItem: PhotoCategorySummary
            ): Boolean = oldItem == newItem
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, PhotoCategoriesActivity::class.java)
    }
}
