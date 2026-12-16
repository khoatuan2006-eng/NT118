package com.example.notecraft.reminder

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.notecraft.NoteCraftApp
import kotlinx.coroutines.*

class ReviewAction : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as NoteCraftApp).container
        val uid = intent.getStringExtra(ReminderWorker.KEY_OWNER) ?: return
        val id = intent.getStringExtra(ReminderWorker.KEY_NOTE_ID) ?: return
        if (uid != container.auth.uid) return
        context.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
        if (intent.action != "later") return
        val next = intent.getLongExtra(ReminderWorker.KEY_NEXT, 0).takeIf { it > 0 }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { container.reminders.snooze(uid, id, next) }
            finally { pending.finish() }
        }
    }
}
