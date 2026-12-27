package com.example.hg630

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import org.json.JSONObject

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Prefs.init(ctx)
        val mac = intent.getStringExtra("mac") ?: return
        val allow = intent.getBooleanExtra("allow", false)
        val pendingResult = goAsync()
        Thread {
            try {
                val r = RouterClient()
                r.login(Prefs.user, Prefs.password)
                r.setAllowed(mac, allow)
                notify(ctx, "تم ${if (allow) "السماح" else "الحظر"} لـ $mac")
            } catch (e: Exception) {
                notify(ctx, "فشل المؤقت: ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    private fun notify(ctx: Context, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val id = "hg630_timer"
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(id, "Timer", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val n = NotificationCompat.Builder(ctx, id)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("HG630 WiFi")
            .setContentText(text)
            .build()
        nm.notify((System.currentTimeMillis() % 10000).toInt(), n)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Prefs.init(ctx)
        val sp = ctx.getSharedPreferences("hg630", Context.MODE_PRIVATE)
        val timers = sp.getString("timers", "{}") ?: return
        try {
            val obj = JSONObject(timers)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val mac = keys.next()
                val t = obj.getJSONObject(mac)
                val at = t.getLong("at")
                if (at > System.currentTimeMillis()) {
                    schedule(ctx, mac, t.getBoolean("allow"), at)
                }
            }
        } catch (_: Exception) {}
    }

    private fun schedule(ctx: Context, mac: String, allow: Boolean, at: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val i = Intent(ctx, TimerReceiver::class.java)
            .putExtra("mac", mac)
            .putExtra("allow", allow)
        val pi = PendingIntent.getBroadcast(
            ctx, mac.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= 23) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.set(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }
}
