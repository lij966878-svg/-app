package com.opendays.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 照片 / 长图 / 视频 / 实况图 查看页：全屏黑底。
 *
 *  - 图片与长图：交给 [ZoomImageView]，支持双指缩放、拖动平移、双击放大/还原、惯性滑动；
 *    长图放大到超过底图分辨率时，按瓦片从原文件分块解码（BitmapRegionDecoder），
 *    既能看到原生细节又不会整张长图解码爆内存。
 *  - 视频：应用内 VideoView 播放（带播放控制条），不会跳出到其它应用。
 *  - 实况图：先显示归一化封面（不再拿「静图+内嵌视频」的拼接文件解码），
 *    再播放从里面原样抽出的实况视频；点一下画面可以暂停/继续/重播。
 */
class PhotoViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhotoViewerBinding
    private val repository by lazy { (application as App).photoRepository }

    /** 实况图专用状态 */
    private var motionClip: File? = null
    private var motionActive = false
    private var motionPlaying = false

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

        binding.zoomImage.onZoomChanged = { relative -> updateZoomBadge(relative) }
        binding.zoomImage.onTap = { toggleMotion() }

        val photoId = intent.getStringExtra(EXTRA_PHOTO_ID).orEmpty()
        val fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()
        val mime = intent.getStringExtra(EXTRA_MIME).orEmpty()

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
            val isMotion = photo?.isMotionPhoto == true
            val file = repository.fileForName(realName)
            if (!file.exists()) {
                binding.progressViewer.visibility = View.GONE
                binding.zoomImage.visibility = View.GONE
                binding.tvPhotoMeta.text = getString(R.string.photo_file_missing)
                return@launch
            }
            when {
                isMotion -> showMotionPhoto(photo!!, realName)
                isVideo -> playVideo(file)
                else -> showZoomableImage(file)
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
                val motion = if (isMotion) {
                    val seconds = com.opendays.core.PhotoCategoryRules.formatMotionSeconds(photo.motionDurationMs)
                    if (seconds.isNotEmpty()) {
                        getString(R.string.photo_motion_meta, seconds)
                    } else {
                        getString(R.string.photo_motion_badge)
                    }
                } else {
                    ""
                }
                binding.tvPhotoMeta.text = listOf(
                    getString(R.string.photo_meta_added, date),
                    getString(R.string.photo_meta_size, sizeMb),
                    resolution,
                    motion
                ).filter { it.isNotBlank() }.joinToString(" · ")
            }
        }
    }

    // ------------------------------------------------------------------
    // 普通图片 / 长图：可缩放查看
    // ------------------------------------------------------------------

    private fun showZoomableImage(file: File) {
        binding.videoPlayer.visibility = View.GONE
        binding.zoomImage.visibility = View.VISIBLE
        lifecycleScope.launch {
            val spec = withContext(Dispatchers.IO) { buildSpec(file) }
            if (isDestroyed || isFinishing) return@launch
            binding.progressViewer.visibility = View.GONE
            if (spec == null) {
                // 既不是可识别的静态图（如损坏文件 / 不支持的动图）：显示占位，不崩
                binding.zoomImage.visibility = View.GONE
                binding.tvPhotoMeta.text = getString(R.string.photo_image_decode_failed)
                return@launch
            }
            binding.zoomImage.setImage(spec)
        }
    }

    /**
     * 读取图片尺寸与 EXIF 方向，构造 [ZoomImageView.Spec]。
     * 只读文件头，不解码整张图，很快。
     */
    private fun buildSpec(file: File): ZoomImageView.Spec? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }
        val w = opts.outWidth
        val h = opts.outHeight
        if (w <= 0 || h <= 0) return null
        val (rotation, flip) = runCatching {
            val exif = android.media.ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90 to false
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180 to false
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270 to false
                android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0 to true
                android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180 to true
                android.media.ExifInterface.ORIENTATION_TRANSPOSE -> 90 to true
                android.media.ExifInterface.ORIENTATION_TRANSVERSE -> 270 to true
                else -> 0 to false
            }
        }.getOrDefault(0 to false)
        return ZoomImageView.Spec(
            file = file, rawWidth = w, rawHeight = h,
            rotationDegrees = rotation, flipHorizontal = flip
        )
    }

    /** 缩放角标：适配整图（1.0×）时隐藏，放大后显示如 `2.4×` */
    private fun updateZoomBadge(relative: Float) {
        if (relative <= 1.05f) {
            binding.tvZoomBadge.visibility = View.GONE
        } else {
            binding.tvZoomBadge.text = String.format(Locale.US, "%.1f×", relative)
            binding.tvZoomBadge.visibility = View.VISIBLE
        }
    }

    // ------------------------------------------------------------------
    // 实况图：封面 + 内嵌视频播放
    // ------------------------------------------------------------------

    private fun showMotionPhoto(photo: com.opendays.data.PhotoEntity, realName: String) {
        motionActive = true
        binding.progressViewer.visibility = View.VISIBLE
        binding.tvMotionHint.visibility = View.GONE
        binding.videoPlayer.visibility = View.GONE
        binding.zoomImage.visibility = View.GONE

        // 封面：查看页专用大图封面（视频封面帧 / 归一化静图）；都没有时退回列表缩略图
        val coverFile = sequenceOf(
            repository.motionCoverForName(realName),
            repository.thumbForFileName(realName)
        ).firstOrNull { it.isFile && it.length() > 0L }

        lifecycleScope.launch {
            // 实况视频在导入时已经抽出；这里只做丢失时的按需补齐
            val pair = withContext(Dispatchers.IO) {
                val clip = runCatching { repository.ensureMotionVideo(photo) }.getOrNull()
                val spec = coverFile?.let { f -> runCatching { buildSpec(f) }.getOrNull() }
                clip to spec
            }
            if (isDestroyed || isFinishing) return@launch
            binding.progressViewer.visibility = View.GONE
            motionClip = pair.first

            if (pair.second != null) {
                binding.zoomImage.visibility = View.VISIBLE
                binding.zoomImage.setImage(pair.second!!)
            }

            if (pair.first == null || !pair.first!!.isFile || pair.first!!.length() <= 0L) {
                motionPlaying = false
                binding.tvMotionHint.text = getString(R.string.photo_motion_play_failed)
                binding.tvMotionHint.visibility = View.VISIBLE
                return@launch
            }
            startMotionPlayback()
        }
    }

    /** 从第 0 帧开始播放实况视频（铺在封面上面，播完自动回到封面） */
    private fun startMotionPlayback() {
        val clip = motionClip ?: return
        motionPlaying = true
        binding.tvMotionHint.text = getString(R.string.photo_motion_playing)
        binding.tvMotionHint.visibility = View.VISIBLE
        binding.videoPlayer.visibility = View.VISIBLE
        binding.videoPlayer.setOnPreparedListener { mp: MediaPlayer ->
            mp.isLooping = false
            binding.videoPlayer.start()
        }
        // 播放过程中 VideoView 盖在封面上方：点视频画面同样切换 暂停/继续/重播
        binding.videoPlayer.setOnClickListener { toggleMotion() }
        binding.videoPlayer.setOnCompletionListener {
            motionPlaying = false
            binding.videoPlayer.visibility = View.GONE
            binding.tvMotionHint.text = getString(R.string.photo_motion_play)
            binding.tvMotionHint.visibility = View.VISIBLE
        }
        binding.videoPlayer.setOnErrorListener { _, _, _ ->
            motionPlaying = false
            binding.videoPlayer.visibility = View.GONE
            binding.tvMotionHint.text = getString(R.string.photo_motion_play_failed)
            binding.tvMotionHint.visibility = View.VISIBLE
            true
        }
        binding.videoPlayer.setVideoURI(Uri.fromFile(clip))
        binding.videoPlayer.requestFocus()
    }

    private fun toggleMotion() {
        if (!motionActive) return
        if (motionClip == null) return
        if (motionPlaying) {
            if (binding.videoPlayer.isPlaying) {
                runCatching { binding.videoPlayer.pause() }
                binding.tvMotionHint.text = getString(R.string.photo_motion_paused)
                binding.tvMotionHint.visibility = View.VISIBLE
            }
        } else {
            startMotionPlayback()
        }
    }

    // ------------------------------------------------------------------
    // 普通视频
    // ------------------------------------------------------------------

    private fun playVideo(file: java.io.File) {
        if (!file.exists()) {
            binding.progressViewer.visibility = View.GONE
            binding.tvPhotoMeta.text = getString(R.string.photo_file_missing)
            return
        }
        binding.zoomImage.visibility = View.GONE
        binding.progressViewer.visibility = View.GONE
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
        binding.zoomImage.release()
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
