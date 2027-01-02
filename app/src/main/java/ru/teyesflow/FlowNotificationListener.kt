package ru.teyesflow

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class FlowNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile var connected = false
        @Volatile var navActive = false; @Volatile var navTitle = ""; @Volatile var navText = ""
        @Volatile var callActive = false; @Volatile var callName = ""; @Volatile var callText = ""
        @Volatile var mediaPkg = ""; @Volatile var mediaTitle = ""; @Volatile var mediaArtist = ""
        @Volatile var mediaPlaying = false; @Volatile var mediaTransport = false
        @Volatile var radarActive = false; @Volatile var radarDist = 0; @Volatile var radarLimit = 0
        @Volatile var radarType = ""; @Volatile var radarText = ""; @Volatile var radarStamp = 0L

        val NAV_PKGS = setOf("ru.yandex.yandexnavi","ru.yandex.yandexmaps","ru.dublgis.dgismobile","com.google.android.apps.maps")
        val CALL_PKGS = setOf("com.android.server.telecom","com.android.dialer","com.android.incallui","com.samsung.android.incallui","com.samsung.android.dialer","com.teyes.bt","com.teyes.bluetooth","com.android.bluetooth","com.teyes.phone")
        val RADAR_PKGS = setOf("com.strelka","ru.strelka","com.strelka.app","ru.strelka.app","com.antiradar","ru.antiradar","com.speedcam","ru.speedcam","com.hudspeed","ru.hudspeed","com.mapcam","ru.mapcam")

        fun looksLikeRadar(pkg: String): Boolean {
            if (pkg in RADAR_PKGS) return true
            val p = pkg.lowercase()
            return p.contains("strelka")||p.contains("antiradar")||p.contains("radar")||p.contains("speedcam")||p.contains("mapcam")||p.contains("hud")
        }
        fun parseRadar(title: String, text: String) {
            val low = (title + " " + text).lowercase()
            radarDist = Regex("(\\d{2,4})\\s*(м|m|метр)").find(low)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val l = Regex("(\\d{2,3})\\s*(км|km)").find(low) ?: Regex("\\b(40|50|60|70|80|90|100|110|120|130)\\b").find(low)
            radarLimit = l?.groupValues?.get(1)?.toIntOrNull() ?: 0
            radarType = when {
                low.contains("стоп") -> "СТОП-ЛИНИЯ"; low.contains("светофор") -> "СВЕТОФОР"
                low.contains("полос") -> "ПОЛОСА"; low.contains("патрул")||low.contains("засад") -> "ПАТРУЛЬ"
                low.contains("треног") -> "ТРЕНОГА"; low.contains("средн") -> "СРЕДНЯЯ СКОРОСТЬ"
                low.contains("камер")||low.contains("speedcam") -> "КАМЕРА"; else -> "АНТИРАДАР"
            }
            radarText = if (text.isNotBlank()) text else title
        }
    }

    override fun onListenerConnected() { connected = true }
    override fun onListenerDisconnected() {
        connected = false; navActive = false; callActive = false
        mediaPkg = ""; mediaTitle = ""; mediaArtist = ""; mediaPlaying = false; mediaTransport = false; radarActive = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification; val ex = n.extras
        val t = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val x = ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val sub = ex?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() ?: ""
        val big = ex?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""
        val pkg = sbn.packageName
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0

        if (pkg in NAV_PKGS) { navActive = ongoing && (t.isNotBlank()||x.isNotBlank()); navTitle = t; navText = x }
        if (pkg in CALL_PKGS || n.category == Notification.CATEGORY_CALL) { callActive = true; callName = t; callText = x }

        if (looksLikeRadar(pkg) && pkg !in NAV_PKGS) {
            val body = if (big.isNotBlank()) big else x
            val low = (t + " " + body).lowercase()
            val alert = low.contains("камер")||low.contains("стоп")||low.contains("светофор")||low.contains("полос")||low.contains("патрул")||low.contains("треног")||Regex("\\d{2,4}\\s*(м|m)").containsMatchIn(low)
            if (alert) { parseRadar(t, body); radarActive = true; radarStamp = System.currentTimeMillis() }
        }

        val transport = n.category == Notification.CATEGORY_TRANSPORT || ex?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
        val p = pkg.lowercase()
        val mediaish = p.contains("music")||p.contains("player")||p.contains("bluetooth")||p.contains("radio")||p.contains("tuner")||p.contains("fm")||p.contains("audio")||p.contains("media")||p.contains("spotify")||p.contains("vk")
        if (pkg !in NAV_PKGS && !looksLikeRadar(pkg) && t.isNotBlank() && (transport || mediaish || ongoing)) {
            if (transport || !mediaTransport || mediaPkg == pkg) {
                mediaPkg = pkg; mediaTitle = t
                mediaArtist = if (x.isNotBlank()) x else if (sub.isNotBlank()) sub else big
                mediaPlaying = ongoing || transport
                mediaTransport = transport
            }
        }
        Hub.main.post { Hub.service?.forcePush() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg in NAV_PKGS) navActive = false
        if (pkg in CALL_PKGS || sbn.notification.category == Notification.CATEGORY_CALL) callActive = false
        if (looksLikeRadar(pkg) && radarActive) { radarActive = false; Hub.main.post { Hub.service?.onRadarFinished() } }
        if (pkg == mediaPkg) { mediaPkg = ""; mediaTitle = ""; mediaArtist = ""; mediaPlaying = false; mediaTransport = false }
        Hub.main.post { Hub.service?.forcePush() }
    }
}
