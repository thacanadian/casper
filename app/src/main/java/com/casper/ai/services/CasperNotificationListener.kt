package com.casper.ai.services

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.casper.ai.CasperApplication

class CasperNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        val extras = item.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        (application as? CasperApplication)?.runtime?.memory?.addNotification(
            packageName = item.packageName,
            title = title,
            body = body,
            postedAt = item.postTime
        )
    }
}
