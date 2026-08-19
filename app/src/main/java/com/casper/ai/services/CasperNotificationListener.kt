package com.casper.ai.services

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.casper.ai.CasperApplication
import com.casper.ai.notifications.NotificationControlStore
import com.casper.ai.notifications.NotificationIntelligence

class CasperNotificationListener : NotificationListenerService() {
    data class ReplyAction(
        val index: Int,
        val title: String,
        val resultKeys: List<String>,
    )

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

    /**
     * Exposes only actions backed by Android RemoteInput. CASPER never fires arbitrary
     * notification actions through this bridge, which keeps "Reply" separate from buttons
     * such as Delete, Archive, Approve, Pay, or Mark as read.
     */
    fun replyActionsForKey(key: String): List<ReplyAction> {
        val sbn = activeNotification(key) ?: return emptyList()
        return sbn.notification.actions.orEmpty().mapIndexedNotNull { index, action ->
            val inputs = action.remoteInputs?.filter { it.allowFreeFormInput }.orEmpty()
            if (inputs.isEmpty()) null else ReplyAction(
                index = index,
                title = action.title?.toString()?.trim().orEmpty().ifBlank { "Reply" },
                resultKeys = inputs.map(RemoteInput::getResultKey),
            )
        }
    }

    fun replyByKey(key: String, text: String, preferredAction: String? = null): Result<String> = runCatching {
        require(text.isNotBlank()) { "Reply text is empty." }
        val sbn = activeNotification(key) ?: error("That notification is no longer active.")
        val candidates = sbn.notification.actions.orEmpty().mapIndexedNotNull { index, action ->
            val inputs = action.remoteInputs?.filter { it.allowFreeFormInput }.orEmpty()
            if (inputs.isEmpty()) null else Triple(index, action, inputs)
        }
        require(candidates.isNotEmpty()) { "That notification does not expose a direct-reply action." }
        val preferred = preferredAction?.trim().orEmpty()
        val selected = candidates.firstOrNull { (_, action, _) ->
            preferred.isNotBlank() && action.title?.toString()?.contains(preferred, ignoreCase = true) == true
        } ?: candidates.first()
        val (_, action, inputs) = selected

        val fillIn = Intent()
        val results = Bundle()
        inputs.forEach { input -> results.putCharSequence(input.resultKey, text) }
        RemoteInput.addResultsToIntent(inputs.toTypedArray(), fillIn, results)
        action.actionIntent.send(this, 0, fillIn)
        "Sent direct reply using “${action.title?.toString()?.ifBlank { "Reply" } ?: "Reply"}”."
    }

    private fun activeNotification(key: String): StatusBarNotification? {
        if (key.isBlank()) return null
        return runCatching { activeNotifications.firstOrNull { it.key == key } }.getOrNull()
    }

    override fun onDestroy() {
        if (NotificationControlStore.service === this) NotificationControlStore.service = null
        super.onDestroy()
    }
}
