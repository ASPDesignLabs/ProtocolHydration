package com.snakesan.protocolhydration

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.util.Calendar

class WidgetSyncWorker(appContext: Context, workerParams: WorkerParameters) :
    CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        
        // 1. Load Data
        val prefs = context.getSharedPreferences("hydration_config", Context.MODE_PRIVATE)
        val hydrationTarget = prefs.getFloat("target", 3250f)
        val activeStart = prefs.getFloat("start", 8f)
        val activeEnd = prefs.getFloat("end", 22f)

        val db = HydrationDatabase.getDatabase(context)
        val c = Calendar.getInstance()
        val todayId = (c.get(Calendar.YEAR) * 1000) + c.get(Calendar.DAY_OF_YEAR)
        val currentMins = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)

        val stats = db.hydrationDao().getDailyStats(todayId)
        val currentCount = stats?.count ?: 0

        // 2. Perform Telemetry Math
        val telemetry = HydrationMath.calculateTelemetry(
            currentMins, currentCount, hydrationTarget, activeStart, activeEnd
        )

        // 3. Evaluate Drift & Fire Notification (Throttled to once every 2 hours)
        if (telemetry.isCriticalDrift) {
            val lastNotif = prefs.getLong("last_drift_notif", 0L)
            val now = System.currentTimeMillis()
            
            // 7200000 ms = 2 hours
            if (now - lastNotif > 7200000L) {
                sendDriftNotification(context)
                prefs.edit().putLong("last_drift_notif", now).apply()
            }
        } else {
            // Reset the throttle if you exit the critical state
            prefs.edit().putLong("last_drift_notif", 0L).apply()
        }

        // 4. Always force the widget to sync its visual time/tail
        HydrationWidget().updateAll(context)
        
        return Result.success()
    }

    private fun sendDriftNotification(context: Context) {
        val channelId = "protocol_hydration_channel"
        
        // Create the intent to open the app
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent, 
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert) // Replace with your app icon later
            .setContentTitle("SYSTEM DRIFT DETECTED")
            .setContentText("Hydration metrics dropping. Supplement required to restore optimal parameters.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setColor(0xFFFF0055.toInt()) // NeonPink
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        try {
            NotificationManagerCompat.from(context).notify(99, builder.build())
        } catch (e: SecurityException) {
            // Permission not granted
        }
    }
}
