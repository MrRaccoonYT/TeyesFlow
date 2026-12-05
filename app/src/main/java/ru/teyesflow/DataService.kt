package ru.teyesflow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream

class DataService : Service() {
    private var speed = 0f
    private var lastLoc = 0L
    private val handler = Handler(Looper.getMainLooper())

    private val locListener = LocationListener { loc: Location ->
        speed = loc.speed * 3.6f; lastLoc = System.currentTimeMillis()
    }
    private val tick = object : Runnable {
        override fun run() { push(); handler.postDelayed(this, 700) }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Hub.service = this
        val ch = NotificationChannel("data", "TEYES FLOW данные", NotificationManager.IMPORTANCE_MIN)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        startForeground(1, Notification.Builder(this, "data")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("TEYES FLOW")
            .setContentText("сбор данных GPS и уведомлений")
            .setOngoing(true).build())
        startGps()
        handler.post(tick)
    }

    fun push() {
        val a = Hub.activity ?: return
        val o = JSONObject()
        o.put("speed", Math.round(speed))
        o.put("gps", System.currentTimeMillis() - lastLoc < 4000)
        val nav = JSONObject()
        nav.put("active", FlowNotificationListener.navActive)
        nav.put("title", FlowNotificationListener.navTitle)
        nav.put("text", FlowNotificationListener.navText)
        o.put("nav", nav)
        val call = JSONObject()
        call.put("active", FlowNotificationListener.callActive)
        call.put("name", FlowNotificationListener.callName)
        call.put("text", FlowNotificationListener.callText)
        o.put("call", call)
        val mi = mediaInfo()
        if (mi != null) o.put("media", mi)
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        o.put("vol", am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
        o.put("muted", am.isStreamMute(AudioManager.STREAM_MUSIC))
        o.put("bright", try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255 } catch (e: Exception) { 80 })
        a.runOnUiThread { a.webView()?.evaluateJavascript("window.TeyesFlow && TeyesFlow.push(" + o + ")", null) }
    }

    private fun sessions(): List<MediaController> {
        if (!FlowNotificationListener.connected) return emptyList()
        return try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm.getActiveSessions(ComponentName(this, FlowNotificationListener::class.java))
        } catch (e: Exception) { emptyList() }
    }
    private fun pick(): MediaController? {
        val l = sessions()
        return l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l.firstOrNull()
    }
    private fun mediaInfo(): JSONObject? {
        val c = pick() ?: return null
        return try {
            val md = c.metadata; val st = c.playbackState
            val o = JSONObject()
            o.put("title", md?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: "Без названия")
            o.put("artist", md?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: "")
            o.put("playing", st?.state == PlaybackState.STATE_PLAYING)
            o.put("pos", st?.position ?: 0L)
            o.put("dur", md?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L)
            val art = md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
            if (art != null) {
                val small = Bitmap.createScaledBitmap(art, 120, 120, true)
                val bs = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.PNG, 85, bs)
                o.put("art", Base64.encodeToString(bs.toByteArray(), Base64.NO_WRAP))
            }
            o
        } catch (e: Exception) { null }
    }

    fun media(cmd: String) {
        val c = pick() ?: return
        try {
            when (cmd) {
                "next" -> c.transportControls.skipToNext()
                "prev" -> c.transportControls.skipToPrevious()
                "playpause" -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
            }
        } catch (e: Exception) { }
    }
    fun setVolume(pct: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (pct * max / 100).coerceIn(0, max), 0)
    }
    fun toggleMute() {
        (getSystemService(Context.AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
    }
    fun setBrightness(pct: Int): Boolean {
        if (!Settings.System.canWrite(this)) return false
        return try { Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (pct * 255 / 100).coerceIn(25, 255)); true } catch (e: Exception) { false }
    }
    private fun startGps() {
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
            (getSystemService(Context.LOCATION_SERVICE) as LocationManager).requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, locListener, Looper.getMainLooper())
        } catch (e: Exception) { }
    }
    override fun onDestroy() {
        Hub.service = null
        handler.removeCallbacksAndMessages(null)
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(locListener) } catch (e: Exception) { }
        super.onDestroy()
    }
}
