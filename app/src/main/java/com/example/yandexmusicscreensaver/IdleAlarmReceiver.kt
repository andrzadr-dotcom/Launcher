package com.example.yandexmusicscreensaver

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast

class IdleAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val prefs = context.getSharedPreferences("screensaver_settings_v21", Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("auto_start", false)
        if (!enabled) return

        val idleMinutes = prefs.getInt("idle_minutes", 3)

        // 1. Проверка разрешения "Поверх других"
        if (!Settings.canDrawOverlays(context)) {
            Toast.makeText(context, "Автозапуск: НЕТ РАЗРЕШЕНИЯ 'Поверх других'", Toast.LENGTH_LONG).show()
            return
        }

        // 2. Проверка Usage Access
        if (!hasUsageStatsPermission(context)) {
            Toast.makeText(context, "Автозапуск: НЕТ РАЗРЕШЕНИЯ 'Usage Access'", Toast.LENGTH_LONG).show()
            return
        }

        val foregroundPackages = getForegroundPackages(context)

        // Если наше приложение уже на переднем плане — тихо выходим
        if (foregroundPackages.contains(context.packageName)) return

        val blocked = foregroundPackages.any { pkg ->
            val lower = pkg.lowercase()
            lower.contains("yandexnavi") || lower.contains("yandexmaps") || lower.contains("navigator") || lower.contains("youtube")
        }

        if (blocked) {
            // Если открыт Навигатор/YouTube — тихо перепланируем будильник на потом
            scheduleAlarm(context, idleMinutes)
            return
        }

        // Пытаемся запустить
        val bringToFront = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        try {
            context.startActivity(bringToFront)
            Toast.makeText(context, "Автозапуск: УСПЕШНО", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Автозапуск: ОШИБКА СИСТЕМЫ (${e.message})", Toast.LENGTH_LONG).show()
            // Если система заблокировала, перепланируем на будущее
            scheduleAlarm(context, idleMinutes)
        }
    }

    private fun scheduleAlarm(context: Context, idleMinutes: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, IdleAlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context, 1001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = SystemClock.elapsedRealtime() + idleMinutes * 60_000L
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            }
        } catch (_: Exception) {}
    }

    private fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun getForegroundPackages(context: Context): Set<String> {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val fourHoursAgo = now - 4L * 60L * 60L * 1000L
            val events = usm.queryEvents(fourHoursAgo, now)
            val event = UsageEvents.Event()
            val lastResumed = mutableMapOf<String, Long>()
            val lastPaused = mutableMapOf<String, Long>()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> lastResumed[pkg] = event.timeStamp
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> lastPaused[pkg] = event.timeStamp
                }
            }
            lastResumed.filter { (pkg, resumedAt) ->
                (lastPaused[pkg] ?: 0L) < resumedAt
            }.keys
        } catch (_: Exception) {
            emptySet()
        }
    }
}