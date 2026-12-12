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
        @Volatile var mediaPkg = ""
        @Volatile var mediaTitle = ""
        @Volatile var mediaArtist = ""
        @Volatile var mediaPlaying = false

        val NAV_PKGS = setOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps", "ru.dublgis.dgismobile", "com.google.android.apps.maps")
        val CALL_PKGS = setOf(
            "com.android.server.telecom", "com.android.dialer", "com.android.incallui",
            "com.samsung.android.incallui", "com.samsung.android.dialer",
            "com.teyes.bt", "com.teyes.bluetooth", "com.android.bluetooth", "com.teyes.phone"
        )
    }

    override fun onListenerConnected() { connected = true }
    override fun onListenerDisconnected() {
        connected = false; navActive = false; callActive = false; mediaPkg = ""; mediaPlaying = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification
        val ex = n.extras
        val t = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val x = ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val pkg = sbn.packageName
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0

        if (pkg in NAV_PKGS) {
            navActive = ongoing && (t.isNotBlank() || x.isNotBlank())
            navTitle = t; navText = x
        }
        if (pkg in CALL_PKGS || n.category == Notification.CATEGORY_CALL) {
            callActive = true; callName = t; callText = x
        }
        val isMedia = n.category == Notification.CATEGORY_TRANSPORT ||
            ex?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true ||
            pkg.contains("music") || pkg.contains("radio") || pkg.contains("bluetooth") ||
            pkg.contains("bt") || pkg.contains("player") || pkg.contains("media")
        if (isMedia && pkg !in NAV_PKGS && t.isNotBlank()) {
            mediaPkg = pkg; mediaTitle = t; mediaArtist = x; mediaPlaying = ongoing
        }
        Hub.main.post { Hub.service?.push() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg in NAV_PKGS) navActive = false
        if (pkg in CALL_PKGS || sbn.notification.category == Notification.CATEGORY_CALL) callActive = false
        if (pkg == mediaPkg) { mediaPkg = ""; mediaTitle = ""; mediaArtist = ""; mediaPlaying = false }
        Hub.main.post { Hub.service?.push() }
    }
}
