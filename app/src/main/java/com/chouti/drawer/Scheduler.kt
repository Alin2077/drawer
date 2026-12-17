package com.chouti.drawer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar
import kotlin.math.abs

/** 时间触发：每条规则排一个精确闹钟，触发后重排下一次。 */
object Scheduler {
    const val ACTION_FIRE = "com.chouti.drawer.FIRE"

    fun reschedule(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val rules = Store.rules(c)
        val keep = LinkedHashSet<String>()
        for (i in 0 until rules.length()) {
            val r = rules.optJSONObject(i) ?: continue
            if (!r.optBoolean("enabled", false)) continue
            val t = r.optJSONObject("trigger") ?: continue
            if (t.optString("type") != "TIME") continue
            val id = r.optString("id")
            val repeat = t.optString("repeat", "DAILY")
            if (repeat == "ONCE" && Store.isOnceFired(c, id)) continue
            val at = nextTime(t.optString("time", "08:00"), repeat) ?: continue
            val pi = pending(c, id)
            try {
                if (canExact(c)) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                }
            } catch (e: Exception) {
                try {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                } catch (e2: Exception) {
                    continue
                }
            }
            keep.add(id)
        }
        // 规则被删掉或关掉后，取消它已经排好的闹钟
        for (id in Store.scheduledIds(c)) {
            if (keep.contains(id)) continue
            try {
                am.cancel(pending(c, id))
            } catch (e: Exception) {
                // 忽略
            }
        }
        Store.setScheduledIds(c, keep)
    }

    fun canExact(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return try {
            am.canScheduleExactAlarms()
        } catch (e: Exception) {
            false
        }
    }

    private fun pending(c: Context, ruleId: String): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra("ruleId", ruleId)
        return PendingIntent.getBroadcast(
            c, abs(ruleId.hashCode()), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 算出下一次触发的时间戳；工作日规则跳过周末。 */
    fun nextTime(hhmm: String, repeat: String): Long? {
        val parts = hhmm.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, h)
        cal.set(Calendar.MINUTE, m)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
        if (repeat == "WORKDAYS") {
            var guard = 0
            while (guard++ < 8) {
                val d = cal.get(Calendar.DAY_OF_WEEK)
                if (d != Calendar.SATURDAY && d != Calendar.SUNDAY) break
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }
}
