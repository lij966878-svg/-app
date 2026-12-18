package com.opendays.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.opendays.R
import com.opendays.databinding.FragmentMoreBinding

/**
 * 更多（底部导航第 5 页）：回收站 / 导入导出 / 检查更新 / 设置。
 */
class MoreFragment : Fragment() {

    private var _binding: FragmentMoreBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMoreBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.appBar.applyTopInset()

        binding.rowTrash.setOnClickListener {
            startActivity(Intent(requireContext(), TrashActivity::class.java))
        }
        binding.rowImportExport.setOnClickListener {
            ImportExportSheet().show(parentFragmentManager, ImportExportSheet.TAG)
        }
        binding.rowCheckUpdate.setOnClickListener {
            UpdateSheet.newInstance(manual = true).show(parentFragmentManager, UpdateSheet.TAG)
        }
        binding.rowSettings.setOnClickListener {
            startActivity(Intent(requireContext(), SettingsActivity::class.java))
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
