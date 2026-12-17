package com.chouti.drawer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 开机或应用升级后重新排闹钟、重新监听 WiFi。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Notifier.ensureChannel(context)
        Scheduler.reschedule(context)
        WifiWatcher.start(context)
    }
}
