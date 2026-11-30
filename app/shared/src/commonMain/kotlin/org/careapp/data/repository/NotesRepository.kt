package org.careapp.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.careapp.data.database.NoteDao
import org.careapp.data.database.NoteEntity
import org.careapp.data.remote.NotesApi
import org.careapp.data.remote.RejectedByServer
import org.careapp.utils.AppLogger
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Single source of truth: the UI reads ONLY from the local database (Room).
 * Every change is written locally first, then sent to the server when possible (outbox pattern).
 *
 * Threading: all functions are "suspend". Room runs its queries on Dispatchers.IO by default and
 * Ktor/OkHttp does its own network threading, so no manual withContext is needed here.
 */
class NotesRepository(
    private val api: NotesApi,
    private val dao: NoteDao,
    private val clock: () -> Long,
    private val logger: AppLogger,
) {
    // Only one sync may run at a time. Without this, the 10-second loop and "Save" could both
    // upload the same pending note. Mutex is the coroutine-friendly lock: it suspends, never blocks.
    private val syncLock = Mutex()

    // COLD FLOW from Room (see NoteDao.observeAll).
    val notes: Flow<List<NoteEntity>> = dao.observeAll()

    // HOT FLOW (SharedFlow): fire-and-forget events such as "2 notes were uploaded".
    // Unlike StateFlow it has no current value and no replay. If nobody is listening, the event is
    // dropped, which is correct for one-off messages. Only counts are emitted, never note text.
    private val _uploadEvents = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val uploadEvents: SharedFlow<Int> = _uploadEvents.asSharedFlow()

    /** Loads notes from the server. If that fails, shows placeholder notes so the screen is never empty. */
    suspend fun refresh(): Boolean {
        try {
            // Deleted notes must not come back: the fake server never really deletes them.
            val removed = dao.deletedIds().toSet()
            val remote = api.fetchNotes().filter { it.id.toString() !in removed }
            // Server notes use ids 1..3, so they replace the placeholders below.
            dao.upsertAll(remote.map {
                NoteEntity(
                    it.id.toString(),
                    it.title,
                    it.body,
                    it.id.toLong(),
                    synced = true
                )
            })
            logger.info(TAG, "Loaded ${remote.size} notes from server")
            return true
        } catch (e: CancellationException) {
            throw e   // never swallow cancellation, or the coroutine can't be stopped properly
        } catch (e: Exception) {
            logger.warn(TAG, "Server not reachable (${e::class.simpleName}), showing saved notes")
            if (dao.count() == 0) dao.upsertAll(placeholderNotes)
            return false
        }
    }

    /** Saves on the device first (works offline), then tries to upload. */
    @OptIn(ExperimentalUuidApi::class)
    suspend fun addNote(title: String, description: String) {
        // Client-generated UUID: a retry can never be mistaken for a different note.
        val note = NoteEntity(
            Uuid.random().toString(),
            title.trim(),
            description.trim(),
            clock(),
            synced = false
        )
        dao.upsert(note)
        logger.info(TAG, "Note ${note.id} saved on device (pending)")
        syncPending()
    }

    /** Deletes on the device right away, and tells the server now or later. */
    suspend fun deleteNote(id: String) {
        dao.markDeleted(id)             // the server knows it -> hidden tombstone, delete queued
        dao.removeIfNeverUploaded(id)   // the server never saw it -> just remove it
        logger.info(TAG, "Note $id deleted on device")
        syncPending()
    }

    /** Sends all queued changes in order. Network problems stop the run and are retried on the next call. */
    suspend fun syncPending() {
        syncLock.withLock {
            val queue = dao.pending()
            if (queue.isEmpty()) return
            logger.debug(TAG, "${queue.size} change(s) to send")

            var uploaded = 0
            for (note in queue) {
                try {
                    if (note.deleted) {
                        api.deleteNote(note.id)
                        logger.info(TAG, "Delete of note ${note.id} confirmed by server")
                    } else {
                        api.postNote(note)
                        uploaded++
                        logger.info(TAG, "Note ${note.id} uploaded")
                    }
                    // For a delete the tombstone stays, so the next refresh can't bring the note back.
                    dao.markSynced(note.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RejectedByServer) {
                    // Permanent problem with THIS note: park it and carry on with the next one.
                    dao.markFailed(note.id)
                    logger.warn(
                        TAG,
                        "Note ${note.id} rejected by server (HTTP ${e.statusCode}), marked as failed"
                    )
                } catch (e: Exception) {
                    // Offline, timeout or server error: expected, so "warn" without a stack trace.
                    logger.warn(TAG, "Sync failed (${e::class.simpleName}), will retry later")
                    break
                }
            }
            if (uploaded > 0) _uploadEvents.tryEmit(uploaded)
        }
    }

    private val placeholderNotes = listOf(
        NoteEntity("1", "Morning round", "Blood pressure checked, no concerns.", 1, true),
        NoteEntity("2", "Breakfast", "Ate well and drank a full glass of water.", 2, true),
        NoteEntity("3", "Mobility", "Short walk with walker, no pain reported.", 3, true),
    )

    private companion object {
        const val TAG = "NotesRepository"
    }
}