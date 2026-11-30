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

// All functions are "suspend": they suspend the coroutine while waiting for the network,
// without blocking a thread. They throw on failure, and the repository decides what that means.
class NotesApi(private val client: HttpClient) {
    private val baseUrl = "https://jsonplaceholder.typicode.com"

    suspend fun fetchNotes(): List<PostDto> =
        client.get("$baseUrl/posts").body<List<PostDto>>().take(3)

    suspend fun postNote(note: NoteEntity) {
        client.post("$baseUrl/posts") {
            contentType(ContentType.Application.Json)
            setBody(PostDto(title = note.title, body = note.description))
        }
    }

    // Idempotent delete: "404 Not Found" means the note is already gone
    suspend fun deleteNote(id: String) {
        try {
            client.delete("$baseUrl/posts/$id")
        } catch (e: ClientRequestException) {
            if (e.response.status != HttpStatusCode.NotFound) throw e
        }
    }
}

fun createHttpClient(engine: HttpClientEngine): HttpClient = HttpClient(engine) {
    expectSuccess = true      // non-2xx responses throw, so the repository treats them as failures
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    install(HttpTimeout) {
        connectTimeoutMillis = 5_000
        requestTimeoutMillis = 8_000
    }
}