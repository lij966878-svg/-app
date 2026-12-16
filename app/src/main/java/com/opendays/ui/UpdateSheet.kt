package com.opendays.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.opendays.R
import com.opendays.databinding.SheetUpdateBinding
import com.opendays.update.ApkInstaller
import com.opendays.update.UpdateCheck
import com.opendays.update.UpdateDownloader
import com.opendays.update.UpdateManager
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 更新弹窗。
 *
 * 状态机：检查中 → 有新版本 → 下载中（带进度）→ 待安装 → 安装
 *                                    ↘ 失败（可重试）
 */
class UpdateSheet : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "UpdateSheet"

        /** 手动检查：不管有没有更新都会显示结果 */
        fun newInstance(manual: Boolean): UpdateSheet = UpdateSheet().apply {
            arguments = Bundle().apply { putBoolean(ARG_MANUAL, manual) }
        }

        private const val ARG_MANUAL = "manual"
    }

    private var _binding: SheetUpdateBinding? = null
    private val binding get() = _binding!!

    private val manual: Boolean get() = arguments?.getBoolean(ARG_MANUAL, false) ?: false

    private var available: UpdateCheck.Available? = null
    private var downloadedApk: java.io.File? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetUpdateBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnAction.setOnClickListener {
            if (available == null) startCheck() else onPrimaryAction()
        }
        binding.btnLater.setOnClickListener { dismiss() }
        startCheck()
    }

    // ---------------------------------------------------------------

    private fun startCheck() {
        available = null
        downloadedApk = null
        showState(State.CHECKING)
        lifecycleScope.launch {
            val result = UpdateManager.check(requireContext(), manual)
            when (result) {
                is UpdateCheck.Available -> {
                    available = result
                    renderAvailable(result)
                }
                is UpdateCheck.UpToDate -> {
                    if (manual) {
                        showMessage(
                            getString(R.string.update_up_to_date, result.currentVersion)
                        )
                    } else {
                        dismiss()
                    }
                }
                is UpdateCheck.NotConfigured -> showMessage(getString(R.string.update_not_configured))
                is UpdateCheck.Failed -> showMessage(
                    getString(R.string.update_failed, result.reason)
                )
            }
        }
    }

    private fun renderAvailable(info: UpdateCheck.Available) {
        showState(State.AVAILABLE)
        binding.tvTitle.text = getString(R.string.update_available_title, info.version)
        binding.tvCurrent.text = getString(
            R.string.update_current_version, UpdateManager.currentVersion()
        )
        binding.tvChangelog.text = info.changelog.ifBlank { getString(R.string.update_no_changelog) }
        binding.tvChangelog.visibility = View.VISIBLE
        binding.progress.visibility = View.GONE
        binding.btnAction.text = getString(R.string.update_download)
        binding.btnAction.isEnabled = true
        binding.btnAction.setOnClickListener { onPrimaryAction() }

        if (info.apkSize > 0) {
            binding.tvSize.text = String.format(
                Locale.CHINA, getString(R.string.update_size_fmt), info.apkSize / 1024.0 / 1024.0
            )
            binding.tvSize.visibility = View.VISIBLE
        } else {
            binding.tvSize.visibility = View.GONE
        }
    }

    // ---------------------------------------------------------------

    private fun onPrimaryAction() {
        val info = available ?: return

        // 已经下载完 → 直接装
        downloadedApk?.let { apk ->
            install(apk, info)
            return
        }

        download(info)
    }

    private fun download(info: UpdateCheck.Available) {
        showState(State.DOWNLOADING)
        binding.btnAction.isEnabled = false
        binding.progress.visibility = View.VISIBLE
        binding.progress.progress = 0
        binding.btnLater.isEnabled = false

        lifecycleScope.launch {
            try {
                val apk = UpdateDownloader.download(
                    context = requireContext(),
                    info = info,
                    expectedSha256 = info.sha256
                ) { done, total ->
                    // 回调在 IO 线程，切回主线程刷 UI
                    activity?.runOnUiThread {
                        if (_binding == null) return@runOnUiThread
                        if (total > 0) {
                            val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                            binding.progress.setProgressCompat(pct, true)
                            binding.tvProgress.text = String.format(
                                Locale.CHINA,
                                getString(R.string.update_progress_fmt),
                                done / 1024.0 / 1024.0,
                                total / 1024.0 / 1024.0
                            )
                        } else {
                            binding.tvProgress.text = String.format(
                                Locale.CHINA,
                                getString(R.string.update_progress_unknown_fmt),
                                done / 1024.0 / 1024.0
                            )
                        }
                    }
                }
                downloadedApk = apk

                // 关键：安装前自动导出一份 JSON 备份
                val backup = UpdateManager.backupBeforeUpdate(
                    requireContext(),
                    fromVersion = UpdateManager.currentVersion(),
                    toVersion = info.version
                )

                activity?.runOnUiThread {
                    if (_binding == null) return@runOnUiThread
                    binding.btnLater.isEnabled = true
                    showState(State.READY)
                    binding.tvBackup.visibility = if (backup != null) View.VISIBLE else View.GONE
                    if (backup != null) {
                        binding.tvBackup.text = getString(
                            R.string.update_backup_done, backup.name
                        )
                    }
                }
            } catch (e: Exception) {
                activity?.runOnUiThread {
                    if (_binding == null) return@runOnUiThread
                    binding.btnLater.isEnabled = true
                    showMessage(getString(R.string.update_download_failed, e.message.orEmpty()))
                }
            }
        }
    }

    private fun install(apk: java.io.File, info: UpdateCheck.Available) {
        val context = requireContext()

        if (!ApkInstaller.isSameSigner(context, apk)) {
            showMessage(getString(R.string.update_signer_mismatch))
            return
        }

        if (ApkInstaller.needsUnknownSourcePermission(context)) {
            showMessage(getString(R.string.update_need_install_permission))
            ApkInstaller.openUnknownSourceSettings(context)
            return
        }

        val ok = ApkInstaller.install(context, apk)
        if (ok) {
            dismiss()
        } else {
            showMessage(getString(R.string.update_install_failed))
        }
    }

    // ---------------------------------------------------------------

    private enum class State { CHECKING, AVAILABLE, DOWNLOADING, READY }

    private fun showState(state: State) {
        when (state) {
            State.CHECKING -> {
                binding.tvTitle.text = getString(R.string.update_checking)
                binding.progress.visibility = View.INVISIBLE
                binding.btnAction.isEnabled = false
                binding.btnAction.text = getString(R.string.update_checking)
            }
            State.DOWNLOADING -> {
                binding.tvTitle.text = getString(R.string.update_downloading)
                binding.btnAction.text = getString(R.string.update_downloading)
            }
            State.READY -> {
                binding.tvTitle.text = getString(R.string.update_ready_title)
                binding.progress.visibility = View.GONE
                binding.tvProgress.visibility = View.GONE
                binding.btnAction.isEnabled = true
                binding.btnAction.text = getString(R.string.update_install)
            }
            State.AVAILABLE -> Unit
        }
    }

    private fun showMessage(text: String) {
        available = null
        downloadedApk = null
        binding.tvSize.visibility = View.GONE
        binding.tvTitle.text = getString(R.string.update_check_now)
        binding.tvChangelog.visibility = View.VISIBLE
        binding.tvChangelog.text = text
        binding.progress.visibility = View.GONE
        binding.tvProgress.visibility = View.GONE
        binding.tvBackup.visibility = View.GONE
        binding.btnAction.text = getString(R.string.update_retry)
        binding.btnAction.isEnabled = true
        // 失败后「重试」重新走检查；否则 available == null 时点按钮会什么都不发生
        binding.btnAction.setOnClickListener { startCheck() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
