package com.example.notecraft

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.notecraft.ui.AppNav
import com.example.notecraft.ui.theme.NoteCraftTheme
import com.example.notecraft.util.NetworkStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Ghi chú cần mở khi người dùng bấm vào thông báo nhắc ôn tập. */
    private val openNoteId = MutableStateFlow<String?>(null)

    private val invitation = MutableStateFlow<String?>(null)

    /** Trạng thái mạng lần cuối đã biết; null khi vừa mở app (không báo lúc mở app). */
    private var lastOnline: Boolean? = null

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

        watchNetwork()

        setContent {
            NoteCraftTheme {
                AppNav(openNoteId, invitation)
            }
        }
    }

    /**
     * Toast khi vừa mất mạng hoặc có mạng lại, chỉ khi app đang hiện trên màn hình.
     * Mạng đổi lúc app ở nền thì báo khi người dùng quay lại (so với [lastOnline]).
     */
    private fun watchNetwork() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                NetworkStatus.changes(applicationContext).collect { online ->
                    NetworkStatus.message(lastOnline, online)?.let {
                        Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show()
                    }
                    lastOnline = online
                }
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
