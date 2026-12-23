package com.opendays.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 照片与照片分类的数据访问。
 *
 * 两张表：`photo_categories`（分支/相册）与 `photos`（照片元数据）。
 * 所有列表都用 Flow 驱动，导入/移动/删除后界面自动刷新。
 */
@Dao
interface PhotoDao {

    // ------------------------- 分类 -------------------------

    @Query(
        """
        SELECT c.categoryId AS categoryId,
               c.name AS name,
               c.sortOrder AS sortOrder,
               c.createAt AS createAt,
               (SELECT COUNT(*) FROM photos p WHERE p.categoryId = c.categoryId) AS photoCount,
               (SELECT p.fileName FROM photos p
                 WHERE p.categoryId = c.categoryId
                 ORDER BY p.addedAt DESC, p.photoId DESC LIMIT 1) AS coverFileName,
               (SELECT p.mimeType FROM photos p
                 WHERE p.categoryId = c.categoryId
                 ORDER BY p.addedAt DESC, p.photoId DESC LIMIT 1) AS coverMimeType,
               (SELECT p.motionKind FROM photos p
                 WHERE p.categoryId = c.categoryId
                 ORDER BY p.addedAt DESC, p.photoId DESC LIMIT 1) AS coverMotionKind
        FROM photo_categories c
        ORDER BY c.sortOrder ASC, c.createAt ASC
        """
    )
    fun observeCategorySummaries(): Flow<List<PhotoCategorySummary>>

    @Query("SELECT * FROM photo_categories ORDER BY sortOrder ASC, createAt ASC")
    suspend fun allCategories(): List<PhotoCategoryEntity>

    @Query("SELECT * FROM photo_categories WHERE categoryId = :id")
    suspend fun findCategory(id: String): PhotoCategoryEntity?

    @Upsert
    suspend fun upsertCategory(category: PhotoCategoryEntity)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM photo_categories")
    suspend fun maxCategorySortOrder(): Int

    @Query("DELETE FROM photo_categories WHERE categoryId = :id")
    suspend fun deleteCategoryRow(id: String)

    // ------------------------- 照片 -------------------------

    @Query("SELECT * FROM photos WHERE categoryId = :categoryId ORDER BY addedAt DESC, photoId DESC")
    fun observePhotos(categoryId: String): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE categoryId = :categoryId ORDER BY addedAt DESC, photoId DESC")
    suspend fun photosInCategory(categoryId: String): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE photoId = :id")
    suspend fun findPhoto(id: String): PhotoEntity?

    @Query("SELECT * FROM photos")
    suspend fun allPhotos(): List<PhotoEntity>

    @Upsert
    suspend fun upsertPhoto(photo: PhotoEntity)

    @Upsert
    suspend fun upsertPhotos(photos: List<PhotoEntity>)

    @Query("DELETE FROM photos WHERE photoId = :id")
    suspend fun deletePhotoRow(id: String)

    @Query("DELETE FROM photos WHERE categoryId = :categoryId")
    suspend fun deletePhotosInCategory(categoryId: String)

    @Query("UPDATE photos SET categoryId = :categoryId WHERE photoId = :id")
    suspend fun movePhotoRow(id: String, categoryId: String)

    @Query("SELECT COUNT(*) FROM photos WHERE categoryId = :categoryId")
    suspend fun countInCategory(categoryId: String): Int
}
