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
        @Volatile var callActive = false
        @Volatile var callName = ""
        @Volatile var callText = ""
        val NAV_PKGS = setOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps", "ru.dublgis.dgismobile")
        val CALL_PKGS = setOf(
            "com.android.server.telecom", "com.android.dialer", "com.android.incallui",
            "com.samsung.android.incallui", "com.samsung.android.dialer",
            "com.teyes.bt", "com.teyes.bluetooth", "com.android.bluetooth"
        )
    }

    override fun onListenerConnected() { connected = true }
    override fun onListenerDisconnected() { connected = false; navActive = false; callActive = false }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val ex = sbn.notification.extras
        val t = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val x = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (sbn.packageName in NAV_PKGS) {
            val ongoing = (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
            navActive = ongoing && (t.isNotBlank() || x.isNotBlank())
            navTitle = t; navText = x
        }
        if (sbn.packageName in CALL_PKGS || sbn.notification.category == Notification.CATEGORY_CALL) {
            callActive = true; callName = t; callText = x
        }
        Hub.main.post { Hub.service?.push() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName in NAV_PKGS) navActive = false
        if (sbn.packageName in CALL_PKGS || sbn.notification.category == Notification.CATEGORY_CALL) callActive = false
        Hub.main.post { Hub.service?.push() }
    }
}
