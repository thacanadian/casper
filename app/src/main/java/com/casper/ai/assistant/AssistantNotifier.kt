package com.casper.ai.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.casper.ai.MainActivity
import com.casper.ai.R

object AssistantNotifier {
    private const val CHANNEL_NORMAL = "casper_assistant"
    private const val CHANNEL_URGENT = "casper_assistant_urgent"

    fun publish(context: Context, result: AssistantPulseResult) {
        if (!result.shouldNotify || result.body.isBlank()) return
        createChannels(context)
        val urgent = result.priority == "urgent"
        val channel = if (urgent) CHANNEL_URGENT else CHANNEL_NORMAL
        val open = PendingIntent.getActivity(
            context,
            4100 + (result.insightId?.toInt() ?: 0),
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_OPEN_BRIEFING, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_casper)
            .setContentTitle(result.title.ifBlank { "CASPER // HEADS UP" })
            .setContentText(result.body.take(160))
            .setStyle(NotificationCompat.BigTextStyle().bigText(result.body.take(1_800)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(if (urgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val id = 4200 + ((result.insightId ?: result.body.hashCode().toLong()).and(0x7fffffff).toInt() % 100000)
        context.getSystemService(NotificationManager::class.java).notify(id, notification)
    }

    private fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_NORMAL,
                "CASPER Assistant",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Proactive briefings from Actual Assistant Mode."
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_URGENT,
                "CASPER Urgent Signals",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Time-sensitive signals CASPER believes need attention."
            }
        )
    }
}
