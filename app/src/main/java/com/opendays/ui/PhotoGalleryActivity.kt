package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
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
import com.opendays.data.PhotoEntity
import com.opendays.databinding.ActivityPhotoGalleryBinding
import com.opendays.databinding.ItemPhotoBinding
import kotlinx.coroutines.launch

/**
 * 某个照片分类下的宫格页：
 *  - 展示当前分类的照片和视频；
 *  - 右上角 + 一次可选多张照片 / 视频（最多 [MAX_PICK] 个）追加到当前分类；
 *  - 长按照片：移动到其它分类 / 查看 / 删除；
 *  - 右上角菜单：重命名分类 / 删除分类。
 */
class PhotoGalleryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhotoGalleryBinding
    private val repository by lazy { (application as App).photoRepository }
    private val categoryId: String by lazy { intent.getStringExtra(EXTRA_CATEGORY_ID).orEmpty() }

    private val viewModel: PhotoGalleryViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                val handle = SavedStateHandle(
                    mapOf(
                        PhotoGalleryViewModel.ARG_CATEGORY_ID to categoryId,
                        PhotoGalleryViewModel.ARG_CATEGORY_NAME to
                                intent.getStringExtra(EXTRA_CATEGORY_NAME).orEmpty()
                    )
                )
                return PhotoGalleryViewModel(application, handle) as T
            }
        }
    }

    private val pickLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addPhotos(uris)
    }

    private val adapter = PhotoAdapter(
        onClick = { photo -> openViewer(photo) },
        onLongClick = { photo -> showPhotoActions(photo) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPhotoGalleryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_back_white)
        binding.appBar.applyTopInset()
        binding.root.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = true)

        binding.recyclerPhotos.layoutManager = GridLayoutManager(this, GRID_COLUMNS)
        binding.recyclerPhotos.adapter = adapter
        binding.btnEmptyAdd.setOnClickListener { launchPicker() }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.categoryName.collect { name ->
                    supportActionBar?.title = name.ifBlank { getString(R.string.photo_title) }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    adapter.submitList(state.photos)
                    supportActionBar?.subtitle = getString(
                        R.string.photo_category_count_fmt, state.photos.size
                    )
                    val empty = state.photos.isEmpty()
                    binding.emptyState.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.recyclerPhotos.visibility = if (empty) View.GONE else View.VISIBLE

                    when (val phase = state.importing) {
                        is PhotoGalleryViewModel.ImportPhase.Idle -> {
                            binding.progressImport.visibility = View.GONE
                            binding.tvImporting.visibility = View.GONE
                        }
                        is PhotoGalleryViewModel.ImportPhase.Working -> {
                            binding.progressImport.visibility = View.VISIBLE
                            binding.tvImporting.visibility = View.VISIBLE
                            binding.tvImporting.text = getString(R.string.photo_importing, phase.total)
                            setImportEnabled(false)
                        }
                        is PhotoGalleryViewModel.ImportPhase.Done -> {
                            binding.progressImport.visibility = View.GONE
                            binding.tvImporting.visibility = View.GONE
                            setImportEnabled(true)
                            showImportResult(phase.added, phase.failed)
                            viewModel.consumeImportResult()
                        }
                    }
                }
            }
        }
    }

    private var importEnabled = true
    private fun setImportEnabled(enabled: Boolean) {
        importEnabled = enabled
        binding.btnEmptyAdd.isEnabled = enabled
        invalidateOptionsMenu()
    }

    private fun showImportResult(added: Int, failed: Int) {
        val message = when {
            added > 0 && failed == 0 -> getString(R.string.photo_import_done, added)
            added > 0 -> getString(R.string.photo_import_partial, added, failed)
            else -> getString(R.string.photo_import_failed)
        }
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG)
            .show()
    }

    private fun launchPicker() {
        pickLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
        )
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_photo_gallery, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_add_photo)?.isEnabled = importEnabled
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            onBackPressedDispatcher.onBackPressed(); true
        }
        R.id.action_add_photo -> {
            launchPicker(); true
        }
        R.id.action_rename_category -> {
            renameCategory(); true
        }
        R.id.action_delete_category -> {
            confirmDeleteCategory(); true
        }
        else -> super.onOptionsItemSelected(item)
    }

    // ---------------------------------------------------------------
    // 分类操作
    // ---------------------------------------------------------------

    private fun renameCategory() {
        lifecycleScope.launch {
            val existing = runCatching { repository.categoryNames(excludeId = categoryId) }
                .getOrDefault(emptyList())
            val current = runCatching { repository.getCategory(categoryId)?.name ?: "" }
                .getOrDefault("")
            PhotoDialogs.promptName(
                activity = this@PhotoGalleryActivity,
                title = getString(R.string.photo_rename_category),
                initial = current,
                existingNames = existing
            ) { newName ->
                lifecycleScope.launch {
                    runCatching { repository.renameCategory(categoryId, newName) }
                        .onSuccess {
                            Snackbar.make(binding.root, R.string.photo_category_renamed, Snackbar.LENGTH_SHORT)
                                .show()
                        }
                }
            }
        }
    }

    private fun confirmDeleteCategory() {
        val count = adapter.currentList.size
        val name = supportActionBar?.title?.toString().orEmpty()
        val message = if (count > 0) {
            getString(R.string.photo_delete_category_confirm, name, count)
        } else {
            getString(R.string.photo_delete_category_confirm_empty, name)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.photo_delete_category)
            .setMessage(message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                lifecycleScope.launch {
                    runCatching { repository.deleteCategory(categoryId) }
                        .onSuccess {
                            Snackbar.make(binding.root, R.string.photo_category_deleted, Snackbar.LENGTH_SHORT)
                                .show()
                            finish()
                        }
                        .onFailure {
                            Snackbar.make(
                                binding.root, R.string.photo_category_delete_failed, Snackbar.LENGTH_LONG
                            ).show()
                        }
                }
            }
            .show()
    }

    // ---------------------------------------------------------------
    // 照片操作
    // ---------------------------------------------------------------

    private fun openViewer(photo: PhotoEntity) {
        startActivity(PhotoViewerActivity.intent(this, photo.photoId, photo.fileName, photo.mimeType))
    }

    private fun showPhotoActions(photo: PhotoEntity) {
        val items = arrayOf(
            getString(R.string.photo_action_view),
            getString(R.string.photo_action_move),
            getString(R.string.photo_action_delete)
        )
        MaterialAlertDialogBuilder(this)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> openViewer(photo)
                    1 -> chooseMoveTarget(photo)
                    2 -> confirmDeletePhoto(photo)
                }
            }
            .show()
    }

    private fun chooseMoveTarget(photo: PhotoEntity) {
        lifecycleScope.launch {
            val categories = runCatching { viewModel.loadAllCategories() }.getOrDefault(emptyList())
            if (categories.isEmpty()) {
                Snackbar.make(binding.root, R.string.photo_move_no_target, Snackbar.LENGTH_LONG).show()
                return@launch
            }
            val labels = categories.map { it.name }.toTypedArray()
            MaterialAlertDialogBuilder(this@PhotoGalleryActivity)
                .setTitle(R.string.photo_move_title)
                .setItems(labels) { _, which ->
                    val target = categories[which]
                    viewModel.movePhoto(photo, target.categoryId)
                    Snackbar.make(
                        binding.root,
                        getString(R.string.photo_moved, target.name),
                        Snackbar.LENGTH_SHORT
                    ).show()
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
        }
    }

    private fun confirmDeletePhoto(photo: PhotoEntity) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.photo_action_delete)
            .setMessage(R.string.photo_delete_confirm)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewModel.deletePhoto(photo)
            }
            .show()
    }

    // ---------------------------------------------------------------

    private class PhotoAdapter(
        private val onClick: (PhotoEntity) -> Unit,
        private val onLongClick: (PhotoEntity) -> Unit
    ) : ListAdapter<PhotoEntity, PhotoAdapter.Holder>(Diff) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemPhotoBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(getItem(position))
        }

        inner class Holder(
            private val binding: ItemPhotoBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            fun bind(photo: PhotoEntity) {
                val repo = (binding.root.context.applicationContext as App).photoRepository
                val ctx = binding.root.context
                // 动态照片（实况图）已归一化为独立封面：始终用归一化封面，不再把拼接文件交给解码器
                if (photo.isMotionPhoto) {
                    PhotoImageLoader.loadThumb(
                        imageView = binding.ivPhoto,
                        key = "grid-motion:${photo.fileName}",
                        source = repo.motionCoverForName(photo.fileName),
                        thumb = repo.thumbForFileName(photo.fileName),
                        targetPx = 360
                    )
                    binding.tvVideoBadge.visibility = View.GONE
                    binding.tvMotionBadge.visibility = View.VISIBLE
                } else if (photo.isVideo) {
                    binding.tvMotionBadge.visibility = View.GONE
                    PhotoImageLoader.loadThumb(
                        imageView = binding.ivPhoto,
                        key = "grid:${photo.fileName}",
                        source = repo.fileFor(photo),
                        thumb = repo.thumbForFileName(photo.fileName),
                        targetPx = 360
                    )
                    binding.tvVideoBadge.visibility = View.VISIBLE
                    val duration = com.opendays.core.PhotoCategoryRules.formatDuration(photo.durationMs)
                    binding.tvVideoBadge.text = if (duration.isNotEmpty()) {
                        ctx.getString(R.string.photo_video_badge_fmt, duration)
                    } else {
                        ctx.getString(R.string.photo_video_badge)
                    }
                } else {
                    binding.tvMotionBadge.visibility = View.GONE
                    binding.tvVideoBadge.visibility = View.GONE
                    PhotoImageLoader.loadThumb(
                        imageView = binding.ivPhoto,
                        key = "grid:${photo.fileName}",
                        source = repo.fileFor(photo),
                        thumb = repo.thumbForFileName(photo.fileName),
                        targetPx = 360
                    )
                }
                binding.root.setOnClickListener { onClick(photo) }
                binding.root.setOnLongClickListener {
                    onLongClick(photo)
                    true
                }
            }
        }

        private object Diff : DiffUtil.ItemCallback<PhotoEntity>() {
            override fun areItemsTheSame(oldItem: PhotoEntity, newItem: PhotoEntity): Boolean =
                oldItem.photoId == newItem.photoId

            override fun areContentsTheSame(oldItem: PhotoEntity, newItem: PhotoEntity): Boolean =
                oldItem == newItem
        }
    }

    companion object {
        private const val EXTRA_CATEGORY_ID = "com.opendays.extra.PHOTO_CATEGORY_ID"
        private const val EXTRA_CATEGORY_NAME = "com.opendays.extra.PHOTO_CATEGORY_NAME"
        private const val GRID_COLUMNS = 3

        /** 一次最多选多少张（系统照片选择器也有上限） */
        private const val MAX_PICK = 100

        fun intent(context: Context, categoryId: String, categoryName: String): Intent =
            Intent(context, PhotoGalleryActivity::class.java)
                .putExtra(EXTRA_CATEGORY_ID, categoryId)
                .putExtra(EXTRA_CATEGORY_NAME, categoryName)
    }
}
