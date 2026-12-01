package org.careapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.careapp.viewmodel.NotesViewModel

class MainActivity : ComponentActivity() {

    private val notesViewModel: NotesViewModel by viewModels {
        viewModelFactory {
            initializer { NotesViewModel(createNotesRepository(applicationContext)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CareApp(
                notesViewModel,
                backHandler = { enabled, onBack ->
                    BackHandler(
                        enabled = enabled,
                        onBack = onBack
                    )
                })
        }
    }
}