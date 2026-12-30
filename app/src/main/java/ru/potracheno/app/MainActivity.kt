package ru.potracheno.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dagger.hilt.android.AndroidEntryPoint
import ru.potracheno.adapter.`in`.*

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    val journal by viewModels<JournalModel>()
    val categories by viewModels<CategoriesModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Notebook(journal, categories) }
    }
}
