package com.opendays.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.opendays.App
import com.opendays.data.PhotoEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 照片分类内页 ViewModel：某个分类下的照片列表 + 导入状态。
 *
 * 导入过程放在 ViewModel 里，配置变更（旋转屏幕）时不会把正在导入的协程取消掉。
 */
class PhotoGalleryViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    private val app = application as App
    private val repository = app.photoRepository
    private val categoryId: String = savedStateHandle.get<String>(ARG_CATEGORY_ID).orEmpty()

    private val _importing = MutableStateFlow<ImportPhase>(ImportPhase.Idle)
    val importing: StateFlow<ImportPhase> = _importing.asStateFlow()

    private val _categoryName = MutableStateFlow(
        savedStateHandle.get<String>(ARG_CATEGORY_NAME).orEmpty()
    )
    val categoryName: StateFlow<String> = _categoryName.asStateFlow()

    init {
        // 分类可能被重命名：以数据库里的最新名称为准
        viewModelScope.launch {
            val name = repository.getCategory(categoryId)?.name ?: return@launch
            _categoryName.value = name
        }
    }

    private val photosFlow = repository.observePhotos(categoryId)

    val uiState: StateFlow<PhotoGalleryUiState> =
        combine(photosFlow, _importing) { photos, phase ->
            PhotoGalleryUiState(photos = photos, importing = phase)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = PhotoGalleryUiState()
        )

    /** 把系统选择器选中的照片复制进当前分类 */
    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (_importing.value is ImportPhase.Working) return
        _importing.value = ImportPhase.Working(uris.size)
        viewModelScope.launch {
            val result = runCatching { repository.addPhotos(categoryId, uris) }
                .getOrElse { com.opendays.data.PhotoRepository.ImportResult(0, uris.size) }
            _importing.value = ImportPhase.Done(
                added = result.added,
                failed = result.failed
            )
        }
    }

    /** 导入结果提示被界面消费后恢复空闲 */
    fun consumeImportResult() {
        if (_importing.value is ImportPhase.Done) _importing.value = ImportPhase.Idle
    }

    fun deletePhoto(photo: PhotoEntity) {
        viewModelScope.launch { runCatching { repository.deletePhoto(photo) } }
    }

    fun movePhoto(photo: PhotoEntity, targetCategoryId: String) {
        viewModelScope.launch { runCatching { repository.movePhoto(photo.photoId, targetCategoryId) } }
    }

    suspend fun loadAllCategories() = repository.allCategories().filter { it.categoryId != categoryId }

    sealed interface ImportPhase {
        data object Idle : ImportPhase
        data class Working(val total: Int) : ImportPhase
        data class Done(val added: Int, val failed: Int) : ImportPhase
    }

    companion object {
        const val ARG_CATEGORY_ID = "categoryId"
        const val ARG_CATEGORY_NAME = "categoryName"
    }
}

data class PhotoGalleryUiState(
    val photos: List<PhotoEntity> = emptyList(),
    val importing: PhotoGalleryViewModel.ImportPhase = PhotoGalleryViewModel.ImportPhase.Idle
)
