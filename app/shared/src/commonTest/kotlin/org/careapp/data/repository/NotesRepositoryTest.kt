package org.careapp.data.repository

import app.cash.turbine.test
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.careapp.data.database.NoteDao
import org.careapp.data.database.NoteEntity
import org.careapp.data.remote.NotesApi
import org.careapp.data.remote.createHttpClient
import org.careapp.utils.AppLogger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

private const val NOTES_JSON = """[
  {"id":1,"userId":1,"title":"Server note 1","body":"Body 1"},
  {"id":2,"userId":1,"title":"Server note 2","body":"Body 2"},
  {"id":3,"userId":1,"title":"Server note 3","body":"Body 3"}
]"""

// A fake server: Ktor's MockEngine answers requests, and tests switch it online/offline
// or change the status code, so no real network is needed.
private class FakeServer {
    var online = true
    var postStatus = HttpStatusCode.Created
    var deleteStatus = HttpStatusCode.OK
    var posts = 0
    var deletes = 0

    val engine = MockEngine { request ->
        if (!online) error("offline")
        when (request.method) {
            HttpMethod.Post -> {
                posts++; respond("{}", postStatus, jsonHeaders)
            }

            HttpMethod.Delete -> {
                deletes++; respond("{}", deleteStatus, jsonHeaders)
            }

            else -> respond(NOTES_JSON, HttpStatusCode.OK, jsonHeaders)
        }
    }
}

// A fake database: same behaviour as the SQL queries, but in memory.
private class FakeNoteDao : NoteDao {
    val rows = MutableStateFlow<Map<String, NoteEntity>>(emptyMap())

    override fun observeAll(): Flow<List<NoteEntity>> =
        rows.map { map -> map.values.filter { !it.deleted }.sortedBy { it.createdAt } }

    override suspend fun pending() =
        rows.value.values.filter { !it.synced && !it.failed }.sortedBy { it.createdAt }

    override suspend fun deletedIds() = rows.value.values.filter { it.deleted }.map { it.id }
    override suspend fun count() = rows.value.size
    override suspend fun markSynced(id: String) = change(id) { it.copy(synced = true) }
    override suspend fun markFailed(id: String) = change(id) { it.copy(failed = true) }

    override suspend fun markDeleted(id: String) {
        rows.update { map ->
            map[id]?.takeIf { it.synced }
                ?.let { map + (id to it.copy(deleted = true, synced = false)) } ?: map
        }
    }

    override suspend fun removeIfNeverUploaded(id: String) {
        rows.update { map ->
            map[id]?.takeIf { !it.synced && !it.deleted }?.let { map - id } ?: map
        }
    }

    override suspend fun upsert(note: NoteEntity) {
        rows.update { it + (note.id to note) }
    }

    override suspend fun upsertAll(notes: List<NoteEntity>) {
        rows.update { it + notes.associateBy { n -> n.id } }
    }

    private fun change(id: String, transform: (NoteEntity) -> NoteEntity) {
        rows.update { map -> map[id]?.let { map + (id to transform(it)) } ?: map }
    }
}

private class FakeLogger : AppLogger {
    val messages = mutableListOf<String>()
    override fun debug(tag: String, message: String) {
        messages += message
    }

    override fun info(tag: String, message: String) {
        messages += message
    }

    override fun warn(tag: String, message: String, error: Throwable?) {
        messages += message
    }

    override fun error(tag: String, message: String, error: Throwable?) {
        messages += message
    }
}

class NotesRepositoryTest {
    private val server = FakeServer()
    private val dao = FakeNoteDao()
    private val logger = FakeLogger()
    private var time = 0L
    private val repo = NotesRepository(
        api = NotesApi(createHttpClient(server.engine, withTimeouts = false)),
        dao = dao,
        clock = { ++time },
        logger = logger,
    )

    @Test
    fun `note added offline stays pending and syncs when the server is back`() = runTest {
        server.online = false
        repo.addNote("Title", "Body")

        assertFalse(dao.rows.value.values.single().synced)
        assertEquals(0, server.posts)

        server.online = true
        repo.syncPending()

        assertTrue(dao.rows.value.values.single().synced)
        assertEquals(1, server.posts)
    }

    @Test
    fun `syncing twice never uploads the same note twice`() = runTest {
        server.online = false
        repo.addNote("Title", "Body")
        server.online = true

        repo.syncPending()
        repo.syncPending()

        assertEquals(1, server.posts)
    }

    @Test
    fun `a rejected note is marked failed and does not block the next one`() = runTest {
        server.postStatus = HttpStatusCode.BadRequest
        repo.addNote("Bad", "x")
        server.postStatus = HttpStatusCode.Created
        repo.addNote("Good", "y")

        val bad = dao.rows.value.values.first { it.title == "Bad" }
        val good = dao.rows.value.values.first { it.title == "Good" }
        assertTrue(bad.failed)
        assertFalse(bad.synced)
        assertTrue(good.synced)
    }

    @Test
    fun `a deleted note is not restored by a refresh and the delete is sent later`() = runTest {
        dao.upsert(NoteEntity("1", "Morning", "Body", 1, synced = true))
        server.online = false
        repo.deleteNote("1")                          // offline: hidden now, server told later
        assertTrue(dao.observeAll().first().isEmpty())

        server.online = true
        repo.refresh()                                // the fake server still lists note 1
        assertEquals(listOf("2", "3"), dao.observeAll().first().map { it.id })

        repo.syncPending()
        assertEquals(1, server.deletes)
    }

    @Test
    fun `deleting a note that never reached the server sends nothing`() = runTest {
        server.online = false
        repo.addNote("Title", "Body")
        val id = dao.rows.value.keys.single()

        repo.deleteNote(id)
        server.online = true
        repo.syncPending()

        assertTrue(dao.rows.value.isEmpty())
        assertEquals(0, server.posts)
        assertEquals(0, server.deletes)
    }

    @Test
    fun `a delete answered with 404 counts as done`() = runTest {
        dao.upsert(NoteEntity("1", "Morning", "Body", 1, synced = true))
        server.deleteStatus = HttpStatusCode.NotFound

        repo.deleteNote("1")

        val row = dao.rows.value.getValue("1")
        assertTrue(row.deleted)
        assertTrue(row.synced)
        assertFalse(row.failed)
    }

    @Test
    fun `failed first load shows placeholders and real notes replace them`() = runTest {
        server.online = false
        assertFalse(repo.refresh())
        assertEquals(3, dao.observeAll().first().size)

        server.online = true
        assertTrue(repo.refresh())
        assertEquals("Server note 1", dao.observeAll().first().first().title)
        assertEquals(3, dao.observeAll().first().size)
    }

    @Test
    fun `note text is never written to the logs`() = runTest {
        repo.addNote("Title", "XYZ-SECRET-TEXT")

        assertTrue(logger.messages.isNotEmpty())
        assertTrue(logger.messages.none { "XYZ-SECRET-TEXT" in it })
    }

    @Test
    fun `notes flow shows waiting first and synced after the upload`() = runTest {
        server.online = false
        repo.addNote("Title", "Body")

        repo.notes.test {
            assertFalse(awaitItem().single().synced)
            server.online = true
            repo.syncPending()
            assertTrue(awaitItem().single().synced)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `an upload event is emitted when notes were synced`() = runTest {
        repo.uploadEvents.test {
            repo.addNote("Title", "Body")
            assertEquals(1, awaitItem())
        }
    }
}