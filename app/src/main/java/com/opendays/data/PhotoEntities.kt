package com.opendays.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 照片分类（相册分支）。例如「自拍」「散步」。
 *
 * 分类本身只保存名称与排序；一个分类可以关联任意多张 [PhotoEntity]，
 * 照片不会脱离分类直接出现在照片首页。
 */
@Entity(tableName = "photo_categories")
data class PhotoCategoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "categoryId")
    val categoryId: String,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "sortOrder")
    val sortOrder: Int = 0,

    @ColumnInfo(name = "createAt")
    val createAt: Long = System.currentTimeMillis()
)

/**
 * 照片元数据。
 *
 * 只保存文件相对名和元信息，**不把图片二进制塞进数据库**：
 * 图片文件放在 `filesDir/photos/`，缩略图放在 `filesDir/photos/thumbs/`，
 * 数据库通过 [fileName] 关联。这样照片很多时数据库依然很小、查询很快。
 */
@Entity(
    tableName = "photos",
    indices = [Index("categoryId"), Index("addedAt")]
)
data class PhotoEntity(
    @PrimaryKey
    @ColumnInfo(name = "photoId")
    val photoId: String,

    @ColumnInfo(name = "categoryId")
    val categoryId: String,

    @ColumnInfo(name = "fileName")
    val fileName: String,

    @ColumnInfo(name = "mimeType")
    val mimeType: String = "image/jpeg",

    @ColumnInfo(name = "width")
    val width: Int = 0,

    @ColumnInfo(name = "height")
    val height: Int = 0,

    @ColumnInfo(name = "sizeBytes")
    val sizeBytes: Long = 0L,

    @ColumnInfo(name = "addedAt")
    val addedAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "sortOrder")
    val sortOrder: Int = 0,

    /** 媒体类型：image / video */
    @ColumnInfo(name = "mediaType")
    val mediaType: String = MEDIA_TYPE_IMAGE,

    /** 视频时长（毫秒）；图片为 0 */
    @ColumnInfo(name = "durationMs")
    val durationMs: Long = 0L
) {
    val isVideo: Boolean get() = mediaType == MEDIA_TYPE_VIDEO

    companion object {
        const val MEDIA_TYPE_IMAGE = "image"
        const val MEDIA_TYPE_VIDEO = "video"
    }
}

/** 照片首页的分类卡片数据：分类 + 照片数量 + 封面（最新一张） */
data class PhotoCategorySummary(
    @ColumnInfo(name = "categoryId") val categoryId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "sortOrder") val sortOrder: Int,
    @ColumnInfo(name = "createAt") val createAt: Long,
    @ColumnInfo(name = "photoCount") val photoCount: Int,
    @ColumnInfo(name = "coverFileName") val coverFileName: String?,
    @ColumnInfo(name = "coverMimeType") val coverMimeType: String? = null
)
