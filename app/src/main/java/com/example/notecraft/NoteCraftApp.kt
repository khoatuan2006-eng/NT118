package com.example.notecraft

import android.app.Application
import com.example.notecraft.data.sync.SyncWorker
import com.example.notecraft.reminder.ReminderWorker

class NoteCraftApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ReminderWorker.createChannel(this)
        com.example.notecraft.widget.StudyWidget.observe(this)
        if (container.auth.uid.isNotEmpty()) {
            SyncWorker.schedulePeriodic(this)
            SyncWorker.requestNow(this, full = true)
        }
    }
}
