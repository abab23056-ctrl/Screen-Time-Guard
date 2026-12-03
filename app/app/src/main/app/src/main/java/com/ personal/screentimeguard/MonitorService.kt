package com.personal.screentimeguard

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.util.Calendar

class MonitorService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val checkInterval = 15_000L // فحص كل 15 ثانية

    private val checker = object : Runnable {
        override fun run() {
            checkCurrentAppUsage()
            handler.postDelayed(this, checkInterval)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        val notification = NotificationCompat.Builder(this, "monitor_channel")
            .setContentTitle("مراقب الاستخدام يعمل")
            .setContentText("يتم تتبع حدود التطبيقات اليومية")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        startForeground(1, notification)
        handler.post(checker)
    }

    private fun checkCurrentAppUsage() {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val foregroundPkg = getForegroundApp(usm, now) ?: return
        if (foregroundPkg == packageName) return

        val prefs = getSharedPreferences("limits", Context.MODE_PRIVATE)
        val limitMin = prefs.getInt("limit_$foregroundPkg", 0)
        if (limitMin <= 0) return

        val usedMs = getTodayUsageMs(usm, foregroundPkg, now)
        val limitMs = limitMin * 60_000L

        if (usedMs >= limitMs) {
            val action = prefs.getString("action_$foregroundPkg", "notify")
            if (action == "block") {
                val blockIntent = Intent(this, BlockActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra("pkg", foregroundPkg)
                }
                startActivity(blockIntent)
            } else {
                val lastNotified = prefs.getLong("last_notify_$foregroundPkg", 0L)
                // إشعار عند التجاوز ثم تكرار كل ساعة (3,600,000 مللي ثانية)
                if (now - lastNotified >= 3_600_000L) {
                    val increasePercent = (((usedMs - limitMs).toDouble() / limitMs.toDouble()) * 100).toInt()
                    sendAlertNotification(foregroundPkg, increasePercent)
                    prefs.edit().putLong("last_notify_$foregroundPkg", now).apply()
                }
            }
        }
    }

    private fun getForegroundApp(usm: UsageStatsManager, now: Long): String? {
        val events = usm.queryEvents(now - 60_000L, now)
        val event = UsageEvents.Event()
        var lastPkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                lastPkg = event.packageName
            }
        }
        return lastPkg
    }

    private fun getTodayUsageMs(usm: UsageStatsManager, pkg: String, now: Long): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, cal.timeInMillis, now)
        return stats.filter { it.packageName == pkg }.sumOf { it.totalTimeInForeground }
    }

    private fun sendAlertNotification(pkg: String, increasePercent: Int) {
        val appName = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
        val msg = if (increasePercent > 0) {
            "تجاوزت حد $appName! زاد استخدامك اليومي بنسبة $increasePercent% عن الحد المسموح."
        } else {
            "انتهى الوقت المخصص لـ $appName اليوم!"
        }

        val notif = NotificationCompat.Builder(this, "alerts_channel")
            .setContentTitle("تنبيه تجاوز الاستخدام")
            .setContentText(msg)
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg))
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(pkg.hashCode(), notif)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("monitor_channel", "خدمة المراقبة", NotificationManager.IMPORTANCE_LOW)
            )
            nm.createNotificationChannel(
                NotificationChannel("alerts_channel", "تنبيهات تجاوز الحد", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
