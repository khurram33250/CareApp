package org.careapp.data.database

import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val createdAt: Long,                // used for ordering only
    val synced: Boolean,                // false = the server still has to be told (create OR delete)
    val deleted: Boolean = false,       // true = hidden from the UI until the server confirms delete
)

@Dao
interface NoteDao {
    // COLD FLOW: nothing runs until someone collects it. Once collected, Room re-emits
    // a fresh list every time the notes table changes, so the UI updates by itself.
    @Query("SELECT * FROM notes WHERE deleted = 0 ORDER BY createdAt")
    fun observeAll(): Flow<List<NoteEntity>>

    // Everything the server has not been told about yet (new notes and deletes).
    @Query("SELECT * FROM notes WHERE synced = 0 ORDER BY createdAt")
    suspend fun pending(): List<NoteEntity>

    @Query("SELECT id FROM notes WHERE deleted = 1")
    suspend fun deletedIds(): List<String>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun find(id: String): NoteEntity?

    @Query("SELECT COUNT(*) FROM notes")
    suspend fun count(): Int

    @Query("UPDATE notes SET synced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun remove(id: String)

    @Upsert
    suspend fun upsert(note: NoteEntity)

    @Upsert
    suspend fun upsertAll(notes: List<NoteEntity>)
}

// Added the "deleted" column .
@Database(entities = [NoteEntity::class], version = 1)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
}

@Suppress("KotlinNoActualForExpect")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}