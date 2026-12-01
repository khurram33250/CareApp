package org.careapp.data.database

import androidx.room3.Entity
import androidx.room3.PrimaryKey

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val createdAt: Long,
    val synced: Boolean,
    val deleted: Boolean = false,
    val failed: Boolean = false
)