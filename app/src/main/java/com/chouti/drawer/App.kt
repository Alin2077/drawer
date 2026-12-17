package com.chouti.drawer

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.ensureChannel(this)
        Scheduler.reschedule(this)
        WifiWatcher.start(this)
    }
}
