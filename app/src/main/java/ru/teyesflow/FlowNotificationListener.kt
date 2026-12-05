package ru.teyesflow

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class FlowNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile var connected = false
        @Volatile var navActive = false
        @Volatile var navTitle = ""
        @Volatile var navText = ""
        val NAV_PKGS = setOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps", "ru.dublgis.dgismobile")
    }

    override fun onListenerConnected() { connected = true }
    override fun onListenerDisconnected() { connected = false; navActive = false }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in NAV_PKGS) return
        val ex = sbn.notification.extras
        val t = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val x = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val ongoing = (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        navActive = ongoing && (t.isNotBlank() || x.isNotBlank())
        navTitle = t; navText = x
        Hub.main.post { Hub.service?.push() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName !in NAV_PKGS) return
        navActive = false
        Hub.main.post { Hub.service?.push() }
    }
}
