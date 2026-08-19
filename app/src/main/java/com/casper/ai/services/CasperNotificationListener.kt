package com.casper.ai.services

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.casper.ai.CasperApplication
import com.casper.ai.notifications.NotificationControlStore
import com.casper.ai.notifications.NotificationIntelligence

class CasperNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationControlStore.service = this
        (application as? CasperApplication)?.runtime?.memory?.logActivity(
            "notification_listener",
            "Notification intelligence connected",
            "ok",
        )
    }

    override fun onListenerDisconnected() {
        if (NotificationControlStore.service === this) NotificationControlStore.service = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        if (item.packageName == packageName) return // Do not recursively ingest CASPER's own status/briefing notifications.
        val notification = item.notification
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val appLabel = runCatching {
            val info = packageManager.getApplicationInfo(item.packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrNull()
        val classification = NotificationIntelligence.classify(
            notification = notification,
            packageName = item.packageName,
            title = title,
            body = body,
        )
        val runtime = (application as? CasperApplication)?.runtime ?: return
        val id = runtime.memory.addNotification(
            packageName = item.packageName,
            title = title,
            body = body,
            postedAt = item.postTime,
            notificationKey = item.key,
            category = notification.category,
            importance = notification.priority,
            priority = classification.priority,
            isOngoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
            appLabel = appLabel,
        )
        if (classification.priority == "urgent") {
            runtime.memory.logActivity(
                "notification_urgent",
                "CASPER ID $id · ${appLabel ?: item.packageName} · ${title.orEmpty()} · ${classification.reason}",
                "ok",
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        (application as? CasperApplication)?.runtime?.memory?.markNotificationRemoved(item.key)
    }

    fun dismissByKey(key: String): Boolean {
        if (key.isBlank()) return false
        return runCatching {
            cancelNotification(key)
            true
        }.getOrDefault(false)
    }

    override fun onDestroy() {
        if (NotificationControlStore.service === this) NotificationControlStore.service = null
        super.onDestroy()
    }
}
