package org.careapp.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.careapp.data.database.NoteEntity

@Serializable
data class PostDto(
    val id: Int = 0,
    val userId: Int = 1,
    val title: String,
    val body: String,
)

/** The server answered "your request is wrong" (4xx). Retrying will never help. */
class RejectedByServer(val statusCode: Int) :
    Exception("Server rejected the request with HTTP $statusCode")

// All functions are "suspend": they pause the coroutine while waiting for the network without
// blocking a thread. Failures are exceptions; the repository decides what each one means:
//   RejectedByServer -> permanent, mark the note as failed
//   anything else (offline, timeout, 5xx, 408, 429) -> temporary, retry later
class NotesApi(private val client: HttpClient) {
    private val baseUrl = "https://jsonplaceholder.typicode.com"

    suspend fun fetchNotes(): List<PostDto> =
        client.get("$baseUrl/posts").body<List<PostDto>>().take(3)

    suspend fun postNote(note: NoteEntity) {
        guarded {
            client.post("$baseUrl/posts") {
                contentType(ContentType.Application.Json)
                setBody(PostDto(title = note.title, body = note.description))
            }
        }
    }

    // Idempotent delete: "404 Not Found" means the note is already gone, which is what we wanted.
    suspend fun deleteNote(id: String) {
        try {
            guarded { client.delete("$baseUrl/posts/$id") }
        } catch (e: RejectedByServer) {
            if (e.statusCode != HttpStatusCode.NotFound.value) throw e
        }
    }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: ClientRequestException) {
        val code = e.response.status.value
        if (code == 408 || code == 429) throw e     // "timeout" and "slow down" are temporary
        throw RejectedByServer(code)
    }
}

fun createHttpClient(engine: HttpClientEngine, withTimeouts: Boolean = true): HttpClient =
    HttpClient(engine) {
        expectSuccess =
            true      // non-2xx responses throw, so the repository can treat them as failures
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        if (withTimeouts) {
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 8_000
            }
        }
    }