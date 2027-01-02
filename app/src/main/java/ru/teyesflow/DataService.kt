package ru.teyesflow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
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
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.view.KeyEvent
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.TimeZone

class DataService : Service() {
    companion object { const val ACT_BOOT = "boot" }

    private var speed = 0f; private var lastLoc = 0L; private var lat = 0.0; private var lon = 0.0
    private val handler = Handler(Looper.getMainLooper())
    private var lastPushed = ""; private var lastLaunched: String? = null; private var launchedAt = 0L
    private var suppressUntil = 0L; private var suppressResumeUntil = 0L; private var homePkg = ""
    private var lastSource = "music"; private var lastArt = ""; private var lastArtTitle = ""
    private var musicWasPlaying = false; private var lastMusicSeen = 0L; private var resumeArmedUntil = 0L
    private var resumeAttempts = 0; private var lastResume = 0L; private var prevRadar = false
    private var sunDay = -1; private var sunrise = 6.0; private var sunset = 21.0
    private var nightOn = false; private var dimApplied = false; private var brightBefore = -1
    private var topPkg = ""; private var lastSourcePkg = ""

    private val locListener = LocationListener { loc: Location ->
        speed = loc.speed * 3.6f; lastLoc = System.currentTimeMillis()
        if (loc.latitude != 0.0 || loc.longitude != 0.0) { lat = loc.latitude; lon = loc.longitude }
    }
    private val tick = object : Runnable {
        override fun run() { updateNight(); watchAudio(); checkReturn(); push(); handler.postDelayed(this, 700) }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Hub.service = this
        CarBus.start(this)
        val ch = NotificationChannel("data", "TEYES FLOW", NotificationManager.IMPORTANCE_MIN)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "data").setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("TEYES FLOW").setContentText("панель активна").setContentIntent(open).setOngoing(true).build())
        homePkg = try { packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName ?: "" } catch (e: Exception) { "" }
        startGps(); handler.post(tick)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == ACT_BOOT) {
            val cfg = Config.obj(this)
            if (cfg.optBoolean("launchOnBoot", false) && Settings.canDrawOverlays(this)) {
                listOf(1500L, 5000L, 11000L, 20000L).forEach { d -> handler.postDelayed({ if (Config.obj(this).optBoolean("launchOnBoot", false)) bring() }, d) }
            }
        }
        return START_STICKY
    }

    private fun bring() {
        if (CarBus.reverse) return
        Hub.activity?.bringToFront() ?: try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    fun applyConfig() { lastPushed = ""; sunDay = -1; updateNight(); push() }
    fun forcePush() { lastPushed = ""; push() }
    fun suppressReturn(ms: Long) { suppressUntil = System.currentTimeMillis() + ms; lastLaunched = null }
    fun onAppLaunched(pkg: String) { lastLaunched = pkg; launchedAt = System.currentTimeMillis(); topPkg = pkg }
    fun onTopPackage(pkg: String) { topPkg = pkg; if (pkg == packageName) lastLaunched = null }
    fun armResume(ms: Long) { resumeArmedUntil = System.currentTimeMillis() + ms; resumeAttempts = 0 }
    fun onRadarFinished() { armResume(6000) }
    fun soundPlayed() { armResume(3000) }

    private fun am() = getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun btConnected(): Boolean = try {
        val need = Build.VERSION.SDK_INT >= 31 && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        if (need) false else {
            val ad = BluetoothAdapter.getDefaultAdapter()
            ad != null && ad.isEnabled && (ad.getProfileConnectionState(4) == BluetoothProfile.STATE_CONNECTED || ad.getProfileConnectionState(1) == BluetoothProfile.STATE_CONNECTED)
        }
    } catch (e: Exception) { false }

    private fun classify(pkg: String): String {
        val p = pkg.lowercase(); if (p.isBlank()) return ""
        if (p.contains("radio")||p.contains("tuner")||p.contains(".fm")||p.endsWith("fm")) return "radio"
        if (p.contains("bluetooth")||p.contains(".bt")||p.contains("btmusic")||p.contains("a2dp")) return "bt"
        if (p.contains("music")||p.contains("player")||p.contains("audio")||p.contains("spotify")||p.contains("media")) return "music"
        return ""
    }

    private fun labelOf(pkg: String): String = try {
        if (pkg.isBlank()) "" else packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { "" }

    private fun sessions(): List<MediaController> {
        if (!FlowNotificationListener.connected) return emptyList()
        return try { (getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager).getActiveSessions(ComponentName(this, FlowNotificationListener::class.java)) } catch (e: Exception) { emptyList() }
    }
    private fun pick(): MediaController? {
        val l = sessions()
        return l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l.firstOrNull()
    }

    private fun sourcePkg(c: MediaController?): String {
        val s = c?.packageName ?: ""
        if (s.isNotBlank()) return s
        if (FlowNotificationListener.mediaPkg.isNotBlank()) return FlowNotificationListener.mediaPkg
        if (topPkg.isNotBlank() && topPkg != packageName) return topPkg
        return lastLaunched ?: ""
    }

    private fun detectSource(active: Boolean, mode: Int, pkg: String): String {
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || FlowNotificationListener.callActive) return "phone"
        val s = classify(pkg); if (s.isNotEmpty()) return s
        if (active && btConnected()) return "bt"
        return lastSource
    }

    private fun keyEvent(code: Int) {
        try {
            val a = am()
            a.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            a.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        } catch (e: Exception) {}
    }

    private fun legacyCommand(cmd: String) {
        try { sendBroadcast(Intent("com.android.music.musicservicecommand").putExtra("command", cmd)) } catch (e: Exception) {}
        try { sendBroadcast(Intent("com.android.music.musicservicecommand.play")) } catch (e: Exception) {}
        try {
            val code = when (cmd) { "next" -> KeyEvent.KEYCODE_MEDIA_NEXT; "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE; else -> KeyEvent.KEYCODE_MEDIA_PLAY }
            val i = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, code))
            sendBroadcast(i)
            val receivers = packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON), 0)
            var n = 0
            for (r in receivers) {
                if (n >= 4) break
                val ai = r.activityInfo ?: continue
                try {
                    sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(ComponentName(ai.packageName, ai.name))
                        .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, code)))
                    n++
                } catch (e: Exception) {}
            }
        } catch (e: Exception) {}
    }

    private fun sendPlay() {
        val c = pick()
        if (c != null) { try { c.transportControls.play() } catch (e: Exception) {} }
        keyEvent(KeyEvent.KEYCODE_MEDIA_PLAY)
        legacyCommand("play")
    }

    private fun watchAudio() {
        val cfg = Config.obj(this); val audio = am(); val now = System.currentTimeMillis()
        val active = audio.isMusicActive; val radar = FlowNotificationListener.radarActive
        if (prevRadar && !radar) armResume(6000)
        prevRadar = radar
        if (active) { musicWasPlaying = true; lastMusicSeen = now; resumeAttempts = 0; return }
        val st = pick()?.playbackState?.state
        if (st == PlaybackState.STATE_PAUSED) { musicWasPlaying = false; return }
        if (!cfg.optBoolean("resumeAudio", true) || !musicWasPlaying || now < suppressResumeUntil) return
        if (FlowNotificationListener.callActive || radar || CarBus.reverse) return
        if (now > resumeArmedUntil || now - lastMusicSeen < 600) return
        if (resumeAttempts >= 4 || now - lastResume < 1400) return
        resumeAttempts++; lastResume = now
        sendPlay()
        if (resumeAttempts >= 3 && cfg.optBoolean("resumeRelaunch", false) && lastSourcePkg.isNotBlank()) {
            Hub.activity?.tryStart(lastSourcePkg)
        }
    }

    private fun sunTimes(day: Int, la: Double, lo: Double) {
        val lngHour = lo / 15.0
        fun calc(rising: Boolean): Double {
            val t = day + ((if (rising) 6.0 else 18.0) - lngHour) / 24.0
            val m = 0.9856 * t - 3.289
            var l = m + 1.916 * Math.sin(Math.toRadians(m)) + 0.020 * Math.sin(Math.toRadians(2 * m)) + 282.634
            l = (l + 360) % 360
            var ra = Math.toDegrees(Math.atan(0.91764 * Math.tan(Math.toRadians(l)))); ra = (ra + 360) % 360
            ra += (Math.floor(l / 90) * 90 - Math.floor(ra / 90) * 90); ra /= 15.0
            val sinDec = 0.39782 * Math.sin(Math.toRadians(l)); val cosDec = Math.cos(Math.asin(sinDec))
            val cosH = (Math.cos(Math.toRadians(90.833)) - sinDec * Math.sin(Math.toRadians(la))) / (cosDec * Math.cos(Math.toRadians(la)))
            if (cosH > 1 || cosH < -1) return if (rising) 6.0 else 21.0
            var h = if (rising) 360 - Math.toDegrees(Math.acos(cosH)) else Math.toDegrees(Math.acos(cosH)); h /= 15.0
            val tt = h + ra - 0.06571 * t - 6.622; val ut = (tt - lngHour + 24) % 24
            val tz = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 3600000.0
            return (ut + tz + 24) % 24
        }
        sunrise = calc(true); sunset = calc(false)
    }

    private fun updateNight() {
        val cfg = Config.obj(this); val mode = cfg.optString("nightMode", "auto"); val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
        val auto = if (lat != 0.0 || lon != 0.0) {
            val day = cal.get(Calendar.DAY_OF_YEAR); if (day != sunDay) { sunDay = day; sunTimes(day, lat, lon) }
            hour < sunrise || hour > sunset
        } else (hour < 7.5 || hour > 20.5)
        val on = when (mode) { "night" -> true; "day" -> false; else -> auto }
        val dim = cfg.optInt("nightDim", 0)
        if (dim in 1..100 && Settings.System.canWrite(this)) {
            try {
                if (on && !dimApplied) {
                    brightBefore = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (dim * 255 / 100).coerceIn(20, 255)); dimApplied = true
                } else if (!on && dimApplied) {
                    if (brightBefore in 20..255) Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, brightBefore)
                    dimApplied = false
                }
            } catch (e: Exception) {}
        } else if (dimApplied) {
            try { if (brightBefore in 20..255) Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, brightBefore) } catch (e: Exception) {}
            dimApplied = false
        }
        nightOn = on
    }

    private fun usageTop(): String = try {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis(); val ev = usm.queryEvents(now - 4000, now)
        var out = ""; val e = UsageEvents.Event()
        while (ev.hasNextEvent()) { ev.getNextEvent(e); if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) out = e.packageName }
        out
    } catch (e: Exception) { "" }

    private fun checkReturn() {
        if (CarBus.reverse) return
        val cfg = Config.obj(this)
        if (!cfg.optBoolean("returnHome", true) || System.currentTimeMillis() < suppressUntil) return
        val launched = lastLaunched ?: return
        if (System.currentTimeMillis() - launchedAt < 1800) return
        val top = if (FlowAccessibilityService.connected) FlowAccessibilityService.topPackage else usageTop()
        if (top.isBlank()) return
        if (top == packageName) { lastLaunched = null; return }
        val isHome = top == homePkg || top.contains("launcher") || top.contains("com.teyes.ui")
        if (top != launched && isHome) { lastLaunched = null; bring() }
    }

    fun mediaDebug(): String {
        val o = JSONObject(); val audio = am(); val c = pick(); val l = sessions()
        o.put("Сессий MediaSession", l.size)
        o.put("Пакет сессии", c?.packageName ?: "—")
        o.put("Трек из сессии", c?.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: "—")
        o.put("Состояние", c?.playbackState?.state ?: -1)
        o.put("Уведомление-медиа", FlowNotificationListener.mediaPkg.ifBlank { "—" })
        o.put("Трек из уведомления", FlowNotificationListener.mediaTitle.ifBlank { "—" })
        o.put("Уведомления доступны", FlowNotificationListener.connected)
        o.put("Звук идёт (isMusicActive)", audio.isMusicActive)
        o.put("Режим аудио", audio.mode)
        o.put("Bluetooth подключён", btConnected())
        o.put("Активное приложение", topPkg.ifBlank { "—" })
        o.put("Последний запуск", lastLaunched ?: "—")
        o.put("Источник", lastSource)
        return o.toString()
    }

    fun push() {
        val a = Hub.activity ?: return
        if (!a.isLoaded()) return
        val audio = am(); val mode = audio.mode; val active = audio.isMusicActive; val c = pick()
        val sp = sourcePkg(c)
        val source = detectSource(active, mode, sp); lastSource = source
        if (sp.isNotBlank()) lastSourcePkg = sp

        val o = JSONObject()
        o.put("speed", Math.round(speed)); o.put("gps", System.currentTimeMillis() - lastLoc < 5000); o.put("bt", btConnected())
        o.put("car", CarBus.status())
        val nav = JSONObject(); nav.put("active", FlowNotificationListener.navActive); nav.put("title", FlowNotificationListener.navTitle); nav.put("text", FlowNotificationListener.navText); o.put("nav", nav)
        val call = JSONObject(); call.put("active", FlowNotificationListener.callActive); call.put("name", FlowNotificationListener.callName); call.put("text", FlowNotificationListener.callText); o.put("call", call)
        val rad = JSONObject(); rad.put("active", FlowNotificationListener.radarActive); rad.put("dist", FlowNotificationListener.radarDist); rad.put("limit", FlowNotificationListener.radarLimit); rad.put("type", FlowNotificationListener.radarType); rad.put("text", FlowNotificationListener.radarText); rad.put("stamp", FlowNotificationListener.radarStamp); o.put("radar", rad)
        o.put("night", nightOn); o.put("sunrise", String.format("%.2f", sunrise)); o.put("sunset", String.format("%.2f", sunset))

        val m = JSONObject()
        var title = ""; var artist = ""; var pos = 0L; var dur = 0L
        var playing = active || mode == AudioManager.MODE_IN_CALL
        if (c != null) {
            val md = c.metadata; val st = c.playbackState
            title = md?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: ""
            artist = md?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: ""
            dur = md?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            pos = st?.position ?: 0L
            if (st != null) playing = st.state == PlaybackState.STATE_PLAYING
            val bmp = md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
            if (bmp != null && title != lastArtTitle) {
                lastArtTitle = title
                val small = Bitmap.createScaledBitmap(bmp, 112, 112, true); val bs = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, 72, bs); lastArt = Base64.encodeToString(bs.toByteArray(), Base64.NO_WRAP)
            }
        }
        if (title.isBlank() && FlowNotificationListener.mediaTitle.isNotBlank()) {
            title = FlowNotificationListener.mediaTitle; artist = FlowNotificationListener.mediaArtist
            if (FlowNotificationListener.mediaPlaying) playing = true
        }
        val appLabel = labelOf(sp)
        if (title.isBlank() && (active || playing)) title = if (appLabel.isNotBlank()) appLabel else "Воспроизведение"
        if (artist.isBlank() && appLabel.isNotBlank()) artist = appLabel
        m.put("title", title); m.put("artist", artist); m.put("pos", pos); m.put("dur", dur)
        m.put("playing", playing); m.put("art", lastArt); m.put("source", source); m.put("live", dur <= 0); m.put("app", appLabel)
        o.put("media", m); o.put("source", source)

        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        o.put("vol", audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
        o.put("muted", audio.isStreamMute(AudioManager.STREAM_MUSIC))
        o.put("bright", try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255 } catch (e: Exception) { 80 })

        val s = o.toString(); if (s == lastPushed) return
        lastPushed = s
        a.runOnUiThread { a.webView()?.evaluateJavascript("window.TeyesFlow && TeyesFlow.push($s)", null) }
    }

    fun media(cmd: String) {
        val audio = am(); val c = pick()
        val playingNow = audio.isMusicActive || c?.playbackState?.state == PlaybackState.STATE_PLAYING
        val code = when (cmd) {
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> if (playingNow) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        }
        if (cmd == "playpause" && playingNow) { musicWasPlaying = false; suppressResumeUntil = System.currentTimeMillis() + 6000 }
        if (c != null) {
            try {
                when (cmd) {
                    "next" -> c.transportControls.skipToNext()
                    "prev" -> c.transportControls.skipToPrevious()
                    else -> if (playingNow) c.transportControls.pause() else c.transportControls.play()
                }
            } catch (e: Exception) {}
        }
        keyEvent(code)
        legacyCommand(if (cmd == "next") "next" else if (cmd == "prev") "prev" else if (playingNow) "pause" else "play")
        handler.postDelayed({ forcePush() }, 300)
        handler.postDelayed({ forcePush() }, 1000)
    }

    fun nudgeVolume(delta: Int) {
        val audio = am(); val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
        setVolume((cur + delta).coerceIn(0, 100))
    }
    fun setVolume(pct: Int) {
        val audio = am(); val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (pct * max / 100).coerceIn(0, max), 0); lastPushed = ""
    }
    fun toggleMute() { am().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0); lastPushed = "" }
    fun setBrightness(pct: Int): Boolean {
        if (!Settings.System.canWrite(this)) return false
        return try { Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (pct * 255 / 100).coerceIn(20, 255)); lastPushed = ""; true } catch (e: Exception) { false }
    }
    fun openSource() { if (lastSourcePkg.isNotBlank()) Hub.activity?.tryStart(lastSourcePkg) }

    private fun startGps() {
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
            (getSystemService(Context.LOCATION_SERVICE) as LocationManager).requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 2f, locListener, Looper.getMainLooper())
        } catch (e: Exception) {}
    }

    override fun onDestroy() {
        Hub.service = null; handler.removeCallbacksAndMessages(null)
        if (dimApplied && brightBefore in 20..255) { try { Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, brightBefore) } catch (e: Exception) {} }
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(locListener) } catch (e: Exception) {}
        super.onDestroy()
    }
}
