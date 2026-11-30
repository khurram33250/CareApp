package org.careapp

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import io.ktor.client.engine.okhttp.OkHttp
import org.careapp.data.database.AppDatabase
import org.careapp.data.remote.NotesApi
import org.careapp.data.repository.NotesRepository
import org.careapp.data.remote.createHttpClient
import org.careapp.utils.AndroidLogger

// Everything platform-specific is built here: Android Context, OkHttp engine, Logcat logger.
fun createNotesRepository(context: Context): NotesRepository {
    val appContext = context.applicationContext

    val db = Room.databaseBuilder<AppDatabase>(
        context = appContext,
        name = appContext.getDatabasePath("careapp.db").absolutePath,
    )
        .setDriver(BundledSQLiteDriver())
        .build()

    return NotesRepository(
        api = NotesApi(createHttpClient(OkHttp.create())),
        dao = db.noteDao(),
        clock = { System.currentTimeMillis() },
        logger = AndroidLogger(),
    )
}