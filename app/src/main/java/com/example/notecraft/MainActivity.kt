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

    private val invitation = MutableStateFlow<String?>(null)

    private fun readIntent(source: Intent) {
        if (source.action == Intent.ACTION_VIEW) {
            val value = source.dataString ?: return
            if (value.startsWith("notecraft://join/")) {
                invitation.value = com.example.notecraft.ui.spaces.SpaceInvite.parse(value)
            }
        } else {
            source.getStringExtra(EXTRA_NOTE_ID)?.let { openNoteId.value = it }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingInvite", invitation.value)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val light = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = light, navigationBarStyle = light)
        if (savedInstanceState == null) readIntent(intent)
        else invitation.value = savedInstanceState.getString("pendingInvite")

        setContent {
            NoteCraftTheme {
                AppNav(openNoteId, invitation)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    companion object {
        const val NEW_NOTE = ":new:"
        const val EXTRA_NOTE_ID = "note_id"
    }
}
