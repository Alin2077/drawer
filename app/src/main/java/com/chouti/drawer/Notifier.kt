package com.chouti.drawer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifier {
    const val CHANNEL = "drawer_auto"
    private var seq = 1000

    fun ensureChannel(c: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, "自动化提醒", NotificationManager.IMPORTANCE_HIGH)
                ch.description = "规则触发时的提醒"
                mgr.createNotificationChannel(ch)
            }
        }
    }

    fun canNotify(c: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        // 用户在系统里把本应用通知总开关关了也要算没开
        return NotificationManagerCompat.from(c).areNotificationsEnabled()
    }

    private fun openAppIntent(c: Context): PendingIntent {
        val i = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun post(c: Context, n: Notification): Boolean {
        if (!canNotify(c)) return false
        return try {
            NotificationManagerCompat.from(c).notify(seq++, n)
            true
        } catch (e: Exception) {
            // 没权限或系统限制时静默失败，不影响应用
            false
        }
    }

    fun show(c: Context, title: String, text: String): Boolean {
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title.ifEmpty { "抽屉" })
            .setContentText(text.replace("\n", " · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(c))
            .build()
        return post(c, n)
    }

    /**
     * 后台不能直接拉起别的应用（Android 10 起限制后台启动界面），
     * 所以「打开 App」这类动作发成带按钮的通知，用户点一下才拉起。
     */
    fun openApp(c: Context, title: String, text: String, pkg: String, installed: Boolean) {
        val b = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (installed) title.ifEmpty { "打开应用" } else "没找到这个应用")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
        val launch = if (installed) c.packageManager.getLaunchIntentForPackage(pkg) else null
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(
                c, pkg.hashCode(), launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(0, "打开", pi)
            b.setContentIntent(pi)
        } else {
            b.setContentIntent(openAppIntent(c))
        }
        post(c, b.build())
    }
}
