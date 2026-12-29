package com.opendays.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 笔记数据访问。
 *
 * 列表用 Flow 驱动：新增 / 编辑 / 删除后界面自动刷新。
 */
@Dao
interface NoteDao {

    /** 全部笔记，最近修改的在前 */
    @Query("SELECT * FROM notes ORDER BY updateAt DESC, noteId DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE noteId = :id")
    suspend fun find(id: String): NoteEntity?

    @Query("SELECT * FROM notes")
    suspend fun all(): List<NoteEntity>

    @Upsert
    suspend fun upsert(note: NoteEntity)

    @Query("DELETE FROM notes WHERE noteId = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM notes")
    suspend fun count(): Int
}
