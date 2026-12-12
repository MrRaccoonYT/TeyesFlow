package ru.teyesflow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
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
import android.view.KeyEvent
import org.json.JSONObject
import java.io.ByteArrayOutputStream

class DataService : Service() {
    companion object {
        const val ACT_BOOT = "boot"
        private val RADIO = listOf("radio", "fm", "tuner")
        private val BT = listOf("bluetooth", ".bt", "btphone", "a2dp")
        private val MUSIC = listOf("music", "player", "musicolet", "spotify", "vkmusic")
    }

    private var speed = 0f
    private var lastLoc = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var lastPushed = ""
    private var lastLaunched: String? = null
    private var launchedAt = 0L
    private var suppressUntil = 0L
    private var homePkg = ""
    private var lastSource = "music"
    private var topPkg = ""

    private val locListener = LocationListener { loc: Location ->
        speed = loc.speed * 3.6f; lastLoc = System.currentTimeMillis()
    }
    private val tick = object : Runnable {
        override fun run() {
            push()
            checkReturn()
            handler.postDelayed(this, 700)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Hub.service = this
        val ch = NotificationChannel("data", "TEYES FLOW", NotificationManager.IMPORTANCE_MIN)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "data")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("TEYES FLOW")
            .setContentText("панель активна")
            .setContentIntent(open).setOngoing(true).build())
        homePkg = try {
            packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                ?.activityInfo?.packageName ?: ""
        } catch (e: Exception) { "" }
        startGps()
        handler.post(tick)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == ACT_BOOT) {
            val cfg = Config.obj(this)
            if (cfg.optBoolean("launchOnBoot", false) && Settings.canDrawOverlays(this)) {
                listOf(1500L, 5000L, 11000L, 20000L).forEach { d ->
                    handler.postDelayed({
                        if (Config.obj(this).optBoolean("launchOnBoot", false)) Hub.activity?.bringToFront()
                            ?: try {
                                startActivity(Intent(this, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (e: Exception) { }
                    }, d)
                }
            }
        }
        return START_STICKY
    }

    fun applyConfig() { lastPushed = ""; push() }
    fun suppressReturn(ms: Long) { suppressUntil = System.currentTimeMillis() + ms; lastLaunched = null }
    fun onAppLaunched(pkg: String) { lastLaunched = pkg; launchedAt = System.currentTimeMillis() }
    fun onTopPackage(pkg: String) {
        topPkg = pkg
        if (pkg == packageName) lastLaunched = null
    }

    private fun usageTop(): String {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val ev = usm.queryEvents(now - 4000, now)
            var out = ""
            val e = UsageEvents.Event()
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) out = e.packageName
            }
            out
        } catch (e: Exception) { "" }
    }

    private fun checkReturn() {
        val cfg = Config.obj(this)
        if (!cfg.optBoolean("returnHome", true)) return
        if (System.currentTimeMillis() < suppressUntil) return
        val launched = lastLaunched ?: return
        if (System.currentTimeMillis() - launchedAt < 1800) return
        val top = if (FlowAccessibilityService.connected) FlowAccessibilityService.topPackage else usageTop()
        if (top.isBlank()) return
        if (top == packageName) { lastLaunched = null; return }
        val isHome = top == homePkg || top.contains("launcher") || top.contains("com.teyes.ui")
        val gone = top != launched && isHome
        if (gone) {
            lastLaunched = null
            Hub.activity?.bringToFront() ?: try {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) { }
        }
    }

    private fun am() = getSystemService(Context.AUDIO_SERVICE) as AudioManager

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

    private fun detectSource(mediaActive: Boolean, mode: Int, sessPkg: String): String {
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ||
            FlowNotificationListener.callActive) return "phone"
        val p = (sessPkg.ifBlank { FlowNotificationListener.mediaPkg }).lowercase()
        if (p.isNotBlank()) {
            if (RADIO.any { p.contains(it) }) return "radio"
            if (BT.any { p.contains(it) }) return "bt"
            if (MUSIC.any { p.contains(it) }) return "music"
        }
        if (mediaActive) return lastSource
        return lastSource
    }

    fun push() {
        val a = Hub.activity ?: return
        val audio = am()
        val mode = audio.mode
        val active = audio.isMusicActive
        val c = pick()
        val sessPkg = c?.packageName ?: ""
        val source = detectSource(active, mode, sessPkg)
        if (source != "idle") lastSource = source

        val o = JSONObject()
        o.put("speed", Math.round(speed))
        o.put("gps", System.currentTimeMillis() - lastLoc < 5000)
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

        val m = JSONObject()
        var title = ""
        var artist = ""
        var pos = 0L
        var dur = 0L
        var playing = active || mode == AudioManager.MODE_IN_CALL
        var art = ""
        if (c != null) {
            val md = c.metadata
            val st = c.playbackState
            title = md?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: ""
            artist = md?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: ""
            dur = md?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            pos = st?.position ?: 0L
            if (st != null) playing = st.state == PlaybackState.STATE_PLAYING
            val bmp = md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
            if (bmp != null && (title != lastArtTitle)) {
                lastArtTitle = title
                val small = Bitmap.createScaledBitmap(bmp, 112, 112, true)
                val bs = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, 72, bs)
                lastArt = Base64.encodeToString(bs.toByteArray(), Base64.NO_WRAP)
            }
            art = lastArt
        }
        if (title.isBlank() && FlowNotificationListener.mediaTitle.isNotBlank()) {
            title = FlowNotificationListener.mediaTitle
            artist = FlowNotificationListener.mediaArtist
            if (FlowNotificationListener.mediaPlaying) playing = true
        }
        m.put("title", title); m.put("artist", artist); m.put("pos", pos); m.put("dur", dur)
        m.put("playing", playing); m.put("art", art); m.put("source", source)
        m.put("live", dur <= 0)
        o.put("media", m)
        o.put("source", source)

        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        o.put("vol", audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
        o.put("muted", audio.isStreamMute(AudioManager.STREAM_MUSIC))
        o.put("bright", try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255 } catch (e: Exception) { 80 })

        val s = o.toString()
        if (s == lastPushed) return
        lastPushed = s
        a.runOnUiThread { a.webView()?.evaluateJavascript("window.TeyesFlow && TeyesFlow.push($s)", null) }
    }

    private var lastArt = ""
    private var lastArtTitle = ""

    fun media(cmd: String) {
        val c = pick()
        var handled = false
        if (c != null) {
            try {
                when (cmd) {
                    "next" -> c.transportControls.skipToNext()
                    "prev" -> c.transportControls.skipToPrevious()
                    "playpause" -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING)
                        c.transportControls.pause() else c.transportControls.play()
                }
                handled = true
            } catch (e: Exception) { }
        }
        if (!handled) {
            val code = when (cmd) {
                "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
            try {
                val audio = am()
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            } catch (e: Exception) { }
        }
        handler.postDelayed({ lastPushed = ""; push() }, 350)
    }

    fun setVolume(pct: Int) {
        val audio = am()
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (pct * max / 100).coerceIn(0, max), 0)
        lastPushed = ""
    }
    fun toggleMute() {
        am().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
        lastPushed = ""
    }
    fun setBrightness(pct: Int): Boolean {
        if (!Settings.System.canWrite(this)) return false
        return try {
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (pct * 255 / 100).coerceIn(20, 255))
            lastPushed = ""; true
        } catch (e: Exception) { false }
    }

    private fun startGps() {
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
            (getSystemService(Context.LOCATION_SERVICE) as LocationManager)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 2f, locListener, Looper.getMainLooper())
        } catch (e: Exception) { }
    }

    override fun onDestroy() {
        Hub.service = null
        handler.removeCallbacksAndMessages(null)
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(locListener) } catch (e: Exception) { }
        super.onDestroy()
    }
}
