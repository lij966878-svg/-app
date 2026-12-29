package com.opendays.data

import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * 笔记仓库：对 [NoteDao] 的薄封装，供 UI 层（Fragment / ViewModel）使用。
 */
class NoteRepository(private val noteDao: NoteDao) {

    fun observeAll(): Flow<List<NoteEntity>> = noteDao.observeAll()

    suspend fun get(id: String): NoteEntity? = noteDao.find(id)

    suspend fun all(): List<NoteEntity> = noteDao.all()

    /**
     * 新建或更新一条笔记。
     *
     * @param id 已有笔记 id；null 表示新建
     * @return 保存后的完整实体
     */
    suspend fun save(id: String?, title: String, content: String): NoteEntity {
        val now = System.currentTimeMillis()
        val existing = id?.let { noteDao.find(it) }
        val entity = if (existing != null) {
            existing.copy(
                title = title.trim(),
                content = content.trim(),
                updateAt = now
            )
        } else {
            NoteEntity(
                // 传入 id 时用它（编辑页新建笔记会先分配好 id，自动保存重复触发也只会写同一行）
                noteId = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                title = title.trim(),
                content = content.trim(),
                createAt = now,
                updateAt = now
            )
        }
        noteDao.upsert(entity)
        return entity
    }

    suspend fun delete(id: String) = noteDao.delete(id)

    suspend fun count(): Int = noteDao.count()
}
