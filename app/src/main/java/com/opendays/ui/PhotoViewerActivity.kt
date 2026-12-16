package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.opendays.App
import com.opendays.R
import com.opendays.databinding.ActivityPhotoViewerBinding
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 照片大图查看页：全屏黑底 + 原图（按屏幕尺寸采样解码）。
 */
class PhotoViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhotoViewerBinding
    private val repository by lazy { (application as App).photoRepository }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPhotoViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_back_white)
        supportActionBar?.title = getString(R.string.photo_viewer_title)
        binding.toolbar.applyTopInset()
        binding.tvPhotoMeta.applyBottomInset()
        applySystemBarIcons(whiteOnTopBar = true)

        val photoId = intent.getStringExtra(EXTRA_PHOTO_ID).orEmpty()
        val fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()

        val metrics = resources.displayMetrics
        val targetPx = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1080)

        lifecycleScope.launch {
            val photo = runCatching { repository.getPhoto(photoId) }.getOrNull()
            val realName = photo?.fileName ?: fileName
            if (realName.isBlank()) {
                finish()
                return@launch
            }
            PhotoImageLoader.loadFull(
                imageView = binding.ivFull,
                key = "full:$realName",
                source = repository.fileForName(realName),
                targetPx = targetPx
            )
            binding.progressViewer.visibility = android.view.View.GONE

            if (photo != null) {
                val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
                    .format(Date(photo.addedAt))
                val sizeMb = photo.sizeBytes / 1024.0 / 1024.0
                val resolution = if (photo.width > 0 && photo.height > 0) {
                    "${photo.width} × ${photo.height}"
                } else {
                    ""
                }
                binding.tvPhotoMeta.text = listOf(
                    getString(R.string.photo_meta_added, date),
                    getString(R.string.photo_meta_size, sizeMb),
                    resolution
                ).filter { it.isNotBlank() }.joinToString(" · ")
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        private const val EXTRA_PHOTO_ID = "com.opendays.extra.PHOTO_ID"
        private const val EXTRA_FILE_NAME = "com.opendays.extra.PHOTO_FILE_NAME"
        private const val EXTRA_MIME = "com.opendays.extra.PHOTO_MIME"

        fun intent(context: Context, photoId: String, fileName: String, mime: String): Intent =
            Intent(context, PhotoViewerActivity::class.java)
                .putExtra(EXTRA_PHOTO_ID, photoId)
                .putExtra(EXTRA_FILE_NAME, fileName)
                .putExtra(EXTRA_MIME, mime)
    }
}
