package com.opendays.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 笔记（备忘录）实体。
 *
 * 对应底部导航「笔记」页：类似手机自带备忘录——
 * 一条笔记 = 标题（可空）+ 正文 + 创建/最后修改时间；全部只存本机数据库。
 */
@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey
    @ColumnInfo(name = "noteId")
    val noteId: String,

    /** 标题（可空，留空时列表用正文第一行代替） */
    @ColumnInfo(name = "title")
    val title: String = "",

    /** 正文（支持换行） */
    @ColumnInfo(name = "content")
    val content: String = "",

    @ColumnInfo(name = "createAt")
    val createAt: Long = System.currentTimeMillis(),

    /** 最后修改时间；列表按它倒序（最近修改的在前） */
    @ColumnInfo(name = "updateAt")
    val updateAt: Long = System.currentTimeMillis()
)
