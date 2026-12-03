package com.hydra.launcher

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Counts active notifications by app only. No notification text or content is read or retained. */
class HydraNotificationListener : NotificationListenerService() {
    companion object { @Volatile var counts: Map<String,Int> = emptyMap(); private set }
    private fun refresh() {
        counts=runCatching {
            activeNotifications.orEmpty().filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
                .groupingBy { it.packageName }.eachCount()
        }.getOrDefault(emptyMap())
    }
    override fun onListenerConnected() { super.onListenerConnected(); refresh() }
    override fun onListenerDisconnected() { counts=emptyMap(); super.onListenerDisconnected() }
    override fun onNotificationPosted(sbn:StatusBarNotification?) { refresh() }
    override fun onNotificationRemoved(sbn:StatusBarNotification?) { refresh() }
}
