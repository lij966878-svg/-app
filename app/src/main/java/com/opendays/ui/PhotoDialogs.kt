package com.opendays.ui

import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.opendays.R
import com.opendays.core.PhotoCategoryRules
import com.opendays.databinding.DialogCategoryNameBinding

/**
 * 照片分类相关的通用弹窗：新建/重命名时输入名称并校验。
 */
object PhotoDialogs {

    /**
     * 弹出一个输入分类名的对话框。
     * 校验不通过时在输入框上显示错误、不关闭对话框。
     */
    fun promptName(
        activity: AppCompatActivity,
        title: String,
        initial: String,
        existingNames: List<String>,
        onValid: (String) -> Unit
    ) {
        val binding = DialogCategoryNameBinding.inflate(activity.layoutInflater)
        binding.etName.setText(initial)
        binding.etName.setSelection(initial.length)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setView(binding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_confirm, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener {
                    val raw = binding.etName.text?.toString().orEmpty()
                    when (PhotoCategoryRules.validateName(raw, existingNames)) {
                        PhotoCategoryRules.NameError.EMPTY -> {
                            binding.tilName.error = activity.getString(R.string.photo_category_name_empty)
                        }
                        PhotoCategoryRules.NameError.TOO_LONG -> {
                            binding.tilName.error = activity.getString(
                                R.string.photo_category_name_too_long,
                                PhotoCategoryRules.MAX_NAME_LENGTH
                            )
                        }
                        PhotoCategoryRules.NameError.DUPLICATE -> {
                            binding.tilName.error = activity.getString(R.string.photo_category_duplicate)
                        }
                        null -> {
                            binding.tilName.error = null
                            dialog.dismiss()
                            onValid(PhotoCategoryRules.normalizeName(raw))
                        }
                    }
                }
        }
        dialog.show()
    }
}
