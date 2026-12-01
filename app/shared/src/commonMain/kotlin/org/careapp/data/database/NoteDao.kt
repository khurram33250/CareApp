package org.careapp.data.database

import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE deleted = 0 ORDER BY createdAt")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE synced = 0 AND failed = 0 ORDER BY createdAt")
    suspend fun pending(): List<NoteEntity>

    @Query("SELECT id FROM notes WHERE deleted = 1")
    suspend fun deletedIds(): List<String>

    @Query("SELECT COUNT(*) FROM notes")
    suspend fun count(): Int

    @Query("UPDATE notes SET synced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)

    @Query("UPDATE notes SET failed = 1 WHERE id = :id")
    suspend fun markFailed(id: String)

    // Each delete decision is ONE atomic SQL statement, so there is no "read, then write" gap
    // where the note could change in between.
    // The server knows the note: keep a hidden tombstone and queue delete.
    @Query("UPDATE notes SET deleted = 1, synced = 0 WHERE id = :id AND synced = 1")
    suspend fun markDeleted(id: String)

    // The server never saw the note (still pending, or failed): just remove it.
    @Query("DELETE FROM notes WHERE id = :id AND synced = 0 AND deleted = 0")
    suspend fun removeIfNeverUploaded(id: String)

    @Upsert
    suspend fun upsert(note: NoteEntity)

    @Upsert
    suspend fun upsertAll(notes: List<NoteEntity>)
}

@Database(entities = [NoteEntity::class], version = 1)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
}

// Room generates the "actual" for this. The IDE warning is expected.
@Suppress("KotlinNoActualForExpect", "EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}