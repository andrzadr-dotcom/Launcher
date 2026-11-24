package com.example.yandexmusicscreensaver

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings

class IdleForegroundService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastTouchTime = SystemClock.elapsedRealtime()
    private var idleMinutes = 1
    private var isRunning = false

    private val checkRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return

            val prefs = getSharedPreferences("screensaver_settings_v21", Context.MODE_PRIVATE)
            val enabled = prefs.getBoolean("auto_start", false)

            if (!enabled) {
                stopSelf()
                return
            }

            idleMinutes = prefs.getInt("idle_minutes", 1)
            val idleMs = SystemClock.elapsedRealtime() - lastTouchTime

            if (idleMs >= idleMinutes * 60_000L) {
                // Время вышло! Проверяем, что открыто на экране
                val foregroundPackages = getForegroundPackages()
                val blocked = foregroundPackages.any { pkg ->
                    val lower = pkg.lowercase()
                    lower.contains("yandexnavi") || lower.contains("yandexmaps") ||
                            lower.contains("navigator") || lower.contains("youtube")
                }

                if (blocked) {
                    // Если открыт Навигатор или YouTube, сбрасываем таймер,
                    // чтобы заставка не выскочила сразу после их закрытия
                    lastTouchTime = SystemClock.elapsedRealtime()
                } else {
                    // Время вышло и экран свободен! Будим MainActivity
                    val intent = Intent(this@IdleForegroundService, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    }
                    val pendingIntent = PendingIntent.getActivity(
                        this@IdleForegroundService, 0, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    try {
                        pendingIntent.send()
                        lastTouchTime = SystemClock.elapsedRealtime() // сбрасываем, чтобы не спамило
                    } catch (_: Exception) {}
                }
            }

            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()

        val notification: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, "idle_service_channel")
                .setContentTitle("Заставка активна")
                .setContentText("Ожидание простоя...")
                .setSmallIcon(android.R.drawable.ic_menu_recent_history)
                .setPriority(Notification.PRIORITY_MIN)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Заставка активна")
                .setSmallIcon(android.R.drawable.ic_menu_recent_history)
                .setPriority(Notification.PRIORITY_MIN)
                .build()
        }

        startForeground(1001, notification)
        handler.postDelayed(checkRunnable, 1000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastTouchTime = SystemClock.elapsedRealtime()
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        handler.removeCallbacksAndMessages(null)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun getForegroundPackages(): Set<String> {
        if (!hasUsageStatsPermission()) return emptySet()
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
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

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                "idle_service_channel",
                "Фоновый таймер заставки",
                NotificationManager.IMPORTANCE_MIN
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }
}