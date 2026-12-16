package com.example.notecraft

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.notecraft.ui.AppNav
import com.example.notecraft.ui.theme.NoteCraftTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    /** Ghi chú cần mở khi người dùng bấm vào thông báo nhắc ôn tập. */
    private val openNoteId = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val light = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = light, navigationBarStyle = light)
        if (savedInstanceState == null) openNoteId.value = intent.getStringExtra(EXTRA_NOTE_ID)

        setContent {
            NoteCraftTheme {
                AppNav(openNoteId)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_NOTE_ID)?.let { openNoteId.value = it }
    }

    companion object {
        const val NEW_NOTE = ":new:"
        const val EXTRA_NOTE_ID = "note_id"
    }
}
