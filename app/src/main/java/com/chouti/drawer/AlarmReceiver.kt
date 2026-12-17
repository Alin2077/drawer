package com.chouti.drawer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("ruleId") ?: return
        val rule = Store.rule(context, id)
        if (rule != null && rule.optBoolean("enabled", false)) {
            val t = rule.optJSONObject("trigger")
            if (t?.optString("repeat") == "ONCE") Store.markOnceFired(context, id)
            RuleEngine.fire(context, rule)
        }
        Scheduler.reschedule(context)
    }
}
