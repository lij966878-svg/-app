package com.opendays.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.snackbar.Snackbar
import com.opendays.App
import com.opendays.R
import com.opendays.databinding.SheetImportExportBinding
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 导入 / 导出。
 *
 * 对应原版 ImportActivity + 导出功能，但只保留 JSON 备份：
 * 原版还支持自有 `.dat` 二进制格式、iCloud/网盘直连、分享图导出，均不实现。
 */
class ImportExportSheet : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "ImportExportSheet"
        private const val MIME_JSON = "application/json"
    }

    private var _binding: SheetImportExportBinding? = null
    private val binding get() = _binding!!

    /** 导出：让用户选保存位置 */
    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(MIME_JSON)
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        doExport(uri)
    }

    /** 导入：让用户选文件 */
    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        doImport(uri)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetImportExportBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnExport.setOnClickListener {
            val name = "opendays-backup-" + System.currentTimeMillis() + ".json"
            exportLauncher.launch(name)
        }

        binding.btnImport.setOnClickListener {
            importLauncher.launch(arrayOf(MIME_JSON, "*/*"))
        }
    }

    // ---------------------------------------------------------------

    private fun doExport(uri: Uri) {
        val repo = (requireActivity().application as App).repository
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching {
                val json = repo.exportJson()
                requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                Snackbar.make(binding.root, R.string.io_export_done, Snackbar.LENGTH_LONG).show()
                dismiss()
            }.onFailure {
                Snackbar.make(binding.root, R.string.io_export_failed, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun doImport(uri: Uri) {
        val repo = (requireActivity().application as App).repository
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching {
                val text = requireContext().contentResolver.openInputStream(uri)?.use {
                    it.readBytes().toString(Charsets.UTF_8)
                } ?: error("empty")
                repo.importJson(text)
            }.onSuccess { result ->
                val msg = String.format(
                    Locale.CHINA,
                    getString(R.string.io_import_done),
                    result.created, result.updated, result.skipped
                )
                Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
                if (result.errors.isNotEmpty()) {
                    binding.tvError.visibility = View.VISIBLE
                    binding.tvError.text = result.errors.take(5).joinToString("\n")
                }
                dismiss()
            }.onFailure { e ->
                binding.tvError.visibility = View.VISIBLE
                binding.tvError.text = e.message.orEmpty()
                Snackbar.make(binding.root, R.string.io_import_failed, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
