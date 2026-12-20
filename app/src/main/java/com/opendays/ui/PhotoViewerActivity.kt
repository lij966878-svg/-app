package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.MediaController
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
 * 照片/视频查看页：全屏黑底。
 *  - 图片：按屏幕尺寸采样解码后显示；
 *  - 视频：应用内 VideoView 播放（带播放控制条），不会跳出到其它应用。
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
        val mime = intent.getStringExtra(EXTRA_MIME).orEmpty()

        val metrics = resources.displayMetrics
        val targetPx = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1080)

        lifecycleScope.launch {
            val photo = runCatching { repository.getPhoto(photoId) }.getOrNull()
            val realName = photo?.fileName ?: fileName
            if (realName.isBlank()) {
                finish()
                return@launch
            }
            val mediaMime = photo?.mimeType ?: mime
            val isVideo = photo?.isVideo == true ||
                (mediaMime.isNotBlank() && mediaMime.startsWith("video"))
            val file = repository.fileForName(realName)
            if (!file.exists()) {
                binding.progressViewer.visibility = View.GONE
                binding.ivFull.visibility = View.GONE
                binding.tvPhotoMeta.text = getString(R.string.photo_file_missing)
                return@launch
            }
            if (isVideo) {
                playVideo(file)
            } else {
                binding.videoPlayer.visibility = View.GONE
                PhotoImageLoader.loadFull(
                    imageView = binding.ivFull,
                    key = "full:$realName",
                    source = file,
                    targetPx = targetPx
                )
                binding.progressViewer.visibility = View.GONE
            }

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

    private fun playVideo(file: java.io.File) {
        if (!file.exists()) {
            binding.progressViewer.visibility = View.GONE
            binding.tvPhotoMeta.text = getString(R.string.photo_file_missing)
            return
        }
        binding.ivFull.visibility = View.GONE
        binding.videoPlayer.visibility = View.VISIBLE
        val controller = MediaController(this)
        controller.setAnchorView(binding.videoPlayer)
        binding.videoPlayer.setMediaController(controller)
        binding.videoPlayer.setOnPreparedListener { mp: MediaPlayer ->
            binding.progressViewer.visibility = View.GONE
            mp.isLooping = false
            binding.videoPlayer.start()
        }
        binding.videoPlayer.setOnErrorListener { _, _, _ ->
            binding.progressViewer.visibility = View.GONE
            binding.tvPhotoMeta.text = getString(R.string.photo_video_play_failed)
            true
        }
        binding.videoPlayer.setVideoURI(Uri.fromFile(file))
        binding.videoPlayer.requestFocus()
    }

    override fun onPause() {
        super.onPause()
        if (binding.videoPlayer.visibility == View.VISIBLE) {
            runCatching { binding.videoPlayer.pause() }
        }
    }

    override fun onDestroy() {
        runCatching { binding.videoPlayer.stopPlayback() }
        super.onDestroy()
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
