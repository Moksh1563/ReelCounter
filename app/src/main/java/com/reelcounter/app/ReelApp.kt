package com.reelcounter.app

import android.app.Application
import androidx.work.ExistingWorkPolicy
import com.reelcounter.app.notify.Notifications
import com.reelcounter.app.notify.SummaryScheduler

class ReelApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        SummaryScheduler.reschedule(this, ExistingWorkPolicy.KEEP)
    }
}
