package org.careapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collectLatest
import org.careapp.data.database.NoteEntity
import org.careapp.viewmodel.NotesViewModel

private val Green = Color(0xFF2E7D32)
private val Amber = Color(0xFFB26A00)
private val Red = Color(0xFFC62828)

@Composable
fun CareApp(
    notesViewModel: NotesViewModel,
    // The Back button is platform-specific, so the Android app passes the real handler in.
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { _, _ -> },
) {
    // STATE: the StateFlow becomes Compose state. "WithLifecycle" stops collecting while the app is
    // in the background, which saves battery and work.
    val notes by notesViewModel.notes.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val snackBar = remember { SnackbarHostState() }

    // On the Add screen, Back returns to the list instead of leaving the app.
    backHandler(adding) { adding = false }

    // EVENTS: collect the SharedFlow once while this screen is shown. Each emission shows a message.
    // collectLatest replaces an old message when a new one arrives.
    LaunchedEffect(Unit) {
        notesViewModel.uploads.collectLatest { count -> snackBar.showSnackbar("$count note(s) synced") }
    }

    MaterialTheme {
        Scaffold(
            topBar = { TopAppBar(title = { Text(if (adding) "New note" else "Care notes") }) },
            snackbarHost = { SnackbarHost(snackBar) },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                if (adding) {
                    AddNoteScreen(
                        onSave = { title, description ->
                            notesViewModel.addNote(title, description); adding = false
                        },
                        onCancel = { adding = false },
                    )
                } else {
                    NotesScreen(
                        notes,
                        onAdd = { adding = true },
                        onDelete = { notesViewModel.deleteNote(it) })
                }
            }
        }
    }
}

@Composable
private fun NotesScreen(notes: List<NoteEntity>, onAdd: () -> Unit, onDelete: (String) -> Unit) {
    val waiting = notes.count { !it.synced && !it.failed }
    val rejected = notes.count { it.failed }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (waiting > 0) {
            item {
                Text(
                    "$waiting note(s) waiting for internet. They will be sent automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Amber,
                )
            }
        }
        if (rejected > 0) {
            item {
                Text(
                    "$rejected note(s) were rejected by the server and will not be sent again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Red,
                )
            }
        }
        items(notes, key = { it.id }) { note -> NoteCard(note, onDelete = { onDelete(note.id) }) }
        item {
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text("Add note") }
        }
    }
}

@Composable
private fun NoteCard(note: NoteEntity, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(note.title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(note.description, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val (label, color) = when {
                    note.failed -> "Rejected by server" to Red
                    note.synced -> "Synced" to Green
                    else -> "Waiting to sync" to Amber
                }
                Surface(color = color.copy(alpha = 0.15f), shape = RoundedCornerShape(50)) {
                    Text(
                        label,
                        color = color,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                TextButton(onClick = onDelete) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun AddNoteScreen(onSave: (String, String) -> Unit, onCancel: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Title") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Description") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { onSave(title, description) },
            enabled = title.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save") }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}

@Preview(showBackground = true)
@Composable
private fun NotesScreenPreview() {
    val sampleNotes = listOf(
        NoteEntity(
            id = "1",
            title = "Morning medication",
            description = "Taken with breakfast and water.",
            createdAt = 0,
            synced = true,
            failed = false,
        ),
        NoteEntity(
            id = "2",
            title = "Blood pressure check",
            description = "122/78 mmHg after rest.",
            createdAt = 0,
            synced = false,
            failed = false,
        ),
        NoteEntity(
            id = "3",
            title = "Evening walk",
            description = "20 minutes around the block.",
            createdAt = 0,
            synced = false,
            failed = true,
        ),
    )

    MaterialTheme {
        Scaffold(
            topBar = { TopAppBar(title = { Text("Care notes") }) },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                NotesScreen(
                    notes = sampleNotes,
                    onAdd = {},
                    onDelete = {},
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun NoteCardPreview() {
    MaterialTheme {
        Scaffold(
            topBar = { TopAppBar(title = { Text("Care notes") }) },
        ) { padding ->
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                NoteCard(
                    note = NoteEntity(
                        id = "1",
                        title = "Morning medication",
                        description = "Taken with breakfast and water.",
                        createdAt = 0,
                        synced = true,
                        failed = false,
                    ),
                    onDelete = {},
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AddNoteScreenPreview() {
    MaterialTheme {
        Scaffold(
            topBar = { TopAppBar(title = { Text("New note") }) },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                AddNoteScreen(
                    onSave = { _, _ -> },
                    onCancel = {},
                )
            }
        }
    }
}
