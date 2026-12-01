package org.careapp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.careapp.data.database.NoteEntity
import org.careapp.data.repository.NotesRepository
import kotlin.time.Duration.Companion.milliseconds

class NotesViewModel(private val notesRepository: NotesRepository) : ViewModel() {

    // COLD -> HOT: the repository's flow is cold (starts only when collected). stateIn turns it
    // into a StateFlow: hot, always holds the latest list, and shares one database query between
    // all collectors. WhileSubscribed(5_000) keeps the query alive for 5 seconds after the screen
    // stops listening, so a screen rotation doesn't restart it.
    val notes: StateFlow<List<NoteEntity>> = notesRepository.notes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // SharedFlow for one-off events (a "notes synced" message). State (notes) belongs in a
    // StateFlow, events (something just happened) belong in a SharedFlow.
    val uploads: SharedFlow<Int> = notesRepository.uploadEvents

    init {
        // viewModelScope = structured concurrency: this coroutine is cancelled automatically
        // when the ViewModel is cleared, so the loop below can never leak.
        viewModelScope.launch {
            var loaded = notesRepository.refresh()
            notesRepository.syncPending()
            // Every 10 seconds: retry loading and uploading. This is what makes sync automatic.
            // delay() suspends the coroutine without blocking a thread.
            while (true) {
                delay(10_000.milliseconds)
                if (!loaded) loaded = notesRepository.refresh()
                notesRepository.syncPending()
            }
        }
    }

    // launch = start a new coroutine, so the UI never waits for the database or network.
    fun addNote(title: String, description: String) {
        viewModelScope.launch { notesRepository.addNote(title, description) }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch { notesRepository.deleteNote(id) }
    }
}