package ru.teyesflow

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var loaded = false
    private var greetPlayed = false
    private var greetPlayer: MediaPlayer? = null
    private var pool: SoundPool? = null
    private val sounds = HashMap<String, Int>()
    private var permsAsked = false
    private var accHintShown = false

    fun isLoaded(): Boolean = loaded

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            val trace = android.util.Log.getStackTraceString(e)
            try { File(getExternalFilesDir(null), "crash.txt").writeText(trace) } catch (_: Exception) {}
            startActivity(Intent(this, CrashActivity::class.java).putExtra("trace", trace)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            android.os.Process.killProcess(android.os.Process.myPid())
        }
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.settings.mediaPlaybackRequiresUserGesture = true
        web.settings.setSupportZoom(false)
        web.settings.builtInZoomControls = false
        web.settings.displayZoomControls = false
        web.settings.textZoom = 100
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.setBackgroundColor(Color.parseColor("#05070D"))
        web.addJavascriptInterface(Bridge(this), "TeyesBridge")
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, u: String) {
                loaded = true
                pushStatus()
                Hub.main.postDelayed({ Hub.service?.forcePush() }, 150)
                Hub.main.postDelayed({ requestStartupPerms() }, 900)
                if (!greetPlayed) { greetPlayed = true; Hub.main.postDelayed({ playGreet() }, 500) }
            }
        }
        setContentView(web)
        Hub.activity = this
        CarBus.start(this)
        web.loadUrl("file:///android_asset/launcher.html")
        try { startForegroundService(Intent(this, DataService::class.java)) } catch (e: Exception) {}
        initSounds()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (CarBus.reverse && keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.onKeyDown(keyCode, event)
        }
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { Hub.service?.media("playpause"); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { Hub.service?.media("next"); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { Hub.service?.media("prev"); return true }
            KeyEvent.KEYCODE_VOLUME_UP -> { Hub.service?.nudgeVolume(5); return true }
            KeyEvent.KEYCODE_VOLUME_DOWN -> { Hub.service?.nudgeVolume(-5); return true }
            KeyEvent.KEYCODE_VOLUME_MUTE -> { Hub.service?.toggleMute(); return true }
            KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_SEARCH -> { openAssistant(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_SEARCH -> return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun openAssistant() {
        try { startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { Toast.makeText(this, "Голосовой ассистент не найден", Toast.LENGTH_SHORT).show() }
    }

    private fun granted(p: String): Boolean =
        try { checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED } catch (e: Exception) { false }

    private fun requestStartupPerms() {
        if (permsAsked) return
        permsAsked = true
        val need = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31 && !granted(android.Manifest.permission.BLUETOOTH_CONNECT))
            need.add(android.Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) {
            if (!granted(android.Manifest.permission.POST_NOTIFICATIONS)) need.add(android.Manifest.permission.POST_NOTIFICATIONS)
            if (!granted(android.Manifest.permission.READ_MEDIA_IMAGES)) need.add(android.Manifest.permission.READ_MEDIA_IMAGES)
            if (!granted(android.Manifest.permission.READ_MEDIA_AUDIO)) need.add(android.Manifest.permission.READ_MEDIA_AUDIO)
        } else if (Build.VERSION.SDK_INT < 30 && !granted(android.Manifest.permission.READ_EXTERNAL_STORAGE)) {
            need.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (need.isNotEmpty()) try { requestPermissions(need.toTypedArray(), 9) } catch (e: Exception) {}
    }

    fun hasBluetooth(): Boolean = Build.VERSION.SDK_INT < 31 || granted(android.Manifest.permission.BLUETOOTH_CONNECT)

    fun requestBluetoothSmart() {
        if (Build.VERSION.SDK_INT >= 31 && !hasBluetooth()) {
            try { requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 10) } catch (e: Exception) {}
        } else {
            Toast.makeText(this, "Bluetooth уже разрешён", Toast.LENGTH_SHORT).show()
            try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
        }
    }

    private fun hasMediaPerms(): Boolean =
        Build.VERSION.SDK_INT >= 33 && granted(android.Manifest.permission.READ_MEDIA_IMAGES) && granted(android.Manifest.permission.READ_MEDIA_AUDIO)

    fun hasStorage(): Boolean = try {
        when {
            Build.VERSION.SDK_INT >= 30 -> Environment.isExternalStorageManager() || hasMediaPerms()
            else -> granted(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    } catch (e: Exception) { false }

    fun requestStorageSmart() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    Toast.makeText(this, "Включи «Доступ ко всем файлам» и вернись назад", Toast.LENGTH_LONG).show()
                    return
                } catch (e: Exception) {}
                try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (e: Exception) {}
            }
            if (Build.VERSION.SDK_INT >= 33 && !hasMediaPerms()) {
                try { requestPermissions(arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_AUDIO), 8) } catch (e: Exception) {}
                return
            }
            openAppDetails("Доступ к памяти уже есть")
        } else {
            if (!granted(android.Manifest.permission.READ_EXTERNAL_STORAGE)) {
                try { requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 8) } catch (e: Exception) {}
            } else openAppDetails("Доступ к памяти уже есть")
        }
    }

    fun isAccessibilityEnabled(): Boolean {
        val flat = packageName + "/" + FlowAccessibilityService::class.java.name
        val s = try { Settings.Secure.getString(contentResolver, "enabled_accessibility_services") ?: "" } catch (e: Exception) { "" }
        return s.contains(flat) || FlowAccessibilityService.connected
    }

    fun requestAccessibilitySmart() {
        if (isAccessibilityEnabled()) { openAppDetails("Спец. возможности уже включены"); return }
        if (Build.VERSION.SDK_INT >= 33 && !accHintShown) {
            accHintShown = true
            Toast.makeText(this, "Если тумблер серый: меню ⋮ вверху → «Разрешить ограниченные настройки». Потом нажми «Открыть» ещё раз.", Toast.LENGTH_LONG).show()
            openAppDetails(null); return
        }
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    fun requestLocationSmart() {
        if (granted(android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            try { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
        } else {
            val p = mutableListOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) p.add(android.Manifest.permission.POST_NOTIFICATIONS)
            try { requestPermissions(p.toTypedArray(), 7) } catch (e: Exception) {}
        }
    }

    private fun openAppDetails(msg: String?) {
        if (msg != null) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    private fun initSounds() {
        try {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attrs).build()
            sounds["tick"] = pool!!.load(wav(1180.0, 26, 0.20).absolutePath, 1)
            sounds["soft"] = pool!!.load(wav(720.0, 40, 0.16).absolutePath, 1)
            sounds["alert"] = pool!!.load(wav(980.0, 130, 0.34).absolutePath, 1)
            sounds["alert2"] = pool!!.load(wav(1420.0, 150, 0.30).absolutePath, 1)
        } catch (e: Exception) {}
    }

    private fun wav(freq: Double, ms: Int, vol: Double): File {
        val f = File(cacheDir, "t_" + freq.toInt() + "_" + ms + "_" + (vol * 100).toInt() + ".wav")
        if (f.exists()) return f
        val sr = 22050; val n = sr * ms / 1000; val data = ByteArray(44 + n * 2)
        fun le(v: Int, o: Int) { data[o] = (v and 255).toByte(); data[o + 1] = ((v shr 8) and 255).toByte() }
        fun le4(v: Int, o: Int) { le(v, o); le(v shr 16, o + 2) }
        "RIFF".toByteArray().copyInto(data, 0); le4(36 + n * 2, 4)
        "WAVE".toByteArray().copyInto(data, 8); "fmt ".toByteArray().copyInto(data, 12)
        le4(16, 16); le(1, 20); le(1, 22); le4(sr, 24); le4(sr * 2, 28); le(2, 32); le(16, 34)
        "data".toByteArray().copyInto(data, 36); le4(n * 2, 40)
        for (i in 0 until n) {
            val attack = Math.min(1.0, i / (sr * 0.004)); val release = Math.max(0.0, 1.0 - i.toDouble() / n)
            val s = (Math.sin(2 * Math.PI * freq * i / sr) * vol * attack * release * 32767).toInt()
            data[44 + i * 2] = (s and 255).toByte(); data[45 + i * 2] = ((s shr 8) and 255).toByte()
        }
        f.writeBytes(data); return f
    }

    fun beep(kind: String) {
        val p = pool ?: return
        try {
            when (kind) {
                "alert" -> {
                    p.play(sounds["alert"] ?: 0, 1f, 1f, 1, 0, 1f)
                    Hub.main.postDelayed({ try { p.play(sounds["alert2"] ?: 0, 1f, 1f, 1, 0, 1f) } catch (e: Exception) {} }, 170)
                }
                "soft" -> p.play(sounds["soft"] ?: 0, 1f, 1f, 1, 0, 1f)
                else -> p.play(sounds["tick"] ?: 0, 1f, 1f, 1, 0, 1f)
            }
        } catch (e: Exception) {}
    }

    private fun playGreet() {
        if (!Config.obj(this).optBoolean("greet", true)) return
        try {
            greetPlayer?.release()
            val mp = MediaPlayer()
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            val f = File(filesDir, "greet.mp3")
            if (f.exists()) mp.setDataSource(f.path)
            else { val afd = assets.openFd("greet.mp3"); mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length); afd.close() }
            mp.setOnCompletionListener { it.release(); greetPlayer = null; Hub.service?.armResume(2500) }
            mp.setOnErrorListener { p, _, _ -> p.release(); greetPlayer = null; true }
            mp.prepare(); mp.start(); greetPlayer = mp
        } catch (e: Exception) {}
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent); pushStatus(); Hub.service?.forcePush(); Hub.service?.armResume(2500)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            Hub.service?.armResume(2600)
            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.apply {
                    hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
    }

    fun tryStart(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        val pm = packageManager
        var i = pm.getLaunchIntentForPackage(pkg)
        if (i == null) i = pm.getLeanbackLaunchIntentForPackage(pkg)
        if (i == null) {
            try {
                val r = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).setPackage(pkg), 0)
                val ai = r.firstOrNull()?.activityInfo
                if (ai != null) i = Intent(Intent.ACTION_MAIN).setComponent(ComponentName(ai.packageName, ai.name))
            } catch (e: Exception) {}
        }
        if (i == null) return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try { startActivity(i); Hub.service?.onAppLaunched(pkg); true } catch (e: Exception) { false }
    }

    fun launchPackage(pkg: String) {
        if (!tryStart(pkg)) Toast.makeText(this, "Не удалось запустить: $pkg", Toast.LENGTH_SHORT).show()
    }

    fun launchApp(key: String) {
        val cfg = Config.obj(this)
        val custom = cfg.optJSONObject("pkg")?.optString(key, "") ?: ""
        if (custom.isNotBlank() && tryStart(custom)) return
        when (key) {
            "home" -> { goStock(); return }
            "settings" -> {
                if (listOf("com.teyes.settings", "com.teyes.carsettings", "com.teyes.factorysettings").any { tryStart(it) }) return
                try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                return
            }
            "bt" -> {
                val bm = cfg.optJSONObject("pkg")?.optString("btmusic", "") ?: ""
                if (bm.isNotBlank() && tryStart(bm)) return
                if (listOf("com.teyes.btmusic", "com.teyes.bluetooth", "com.teyes.bt", "com.teyes.btphone").any { tryStart(it) }) return
                try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                return
            }
        }
        val cands = when (key) {
            "nav" -> listOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps", "ru.dublgis.dgismobile")
            "music" -> listOf("com.krosbits.musicolet", "com.teyes.music", "com.android.music", "com.maxxt.music")
            "radio" -> listOf("com.teyes.radio", "com.teyes.fmradio", "com.android.fmradio", "com.pcradio", "ru.pcradio", "com.teyes.tuner")
            "radar" -> listOf("com.strelka", "ru.strelka", "com.antiradar", "ru.antiradar", "com.speedcam", "ru.speedcam", "com.hudspeed")
            "video" -> listOf("com.teyes.video", "com.mxtech.videoplayer.ad", "org.videolan.vlc", "com.android.gallery3d")
            else -> emptyList()
        }
        if (cands.any { tryStart(it) }) return
        Toast.makeText(this, "Приложение не найдено — выбери его в настройках", Toast.LENGTH_LONG).show()
    }

    private fun stockHomePkg(): String? = try {
        packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .firstOrNull { it.activityInfo.packageName != packageName }?.activityInfo?.packageName
    } catch (e: Exception) { null }

    fun isDefaultHome(): Boolean = try {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName == packageName
    } catch (e: Exception) { false }

    fun goStock() {
        Hub.service?.suppressReturn(60000)
        val pkg = stockHomePkg()
        if (pkg != null) {
            try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
        } else Toast.makeText(this, "Штатный лаунчер не найден", Toast.LENGTH_SHORT).show()
    }

    fun openHomeSettings() {
        try { startActivity(Intent("android.settings.HOME_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
    }

    fun bringToFront() {
        if (CarBus.reverse) return
        try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } catch (e: Exception) {}
    }

    fun statusJson(): JSONObject {
        val o = JSONObject()
        o.put("overlay", Settings.canDrawOverlays(this))
        val flat = packageName + "/" + FlowNotificationListener::class.java.name
        val en = try { Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "" } catch (e: Exception) { "" }
        o.put("notif", en.contains(flat))
        o.put("accessibility", isAccessibilityEnabled())
        o.put("storage", hasStorage())
        o.put("bluetooth", hasBluetooth())
        o.put("location", granted(android.Manifest.permission.ACCESS_FINE_LOCATION))
        o.put("write", Settings.System.canWrite(this))
        o.put("serviceRunning", Hub.service != null)
        o.put("defaultHome", isDefaultHome())
        o.put("model", Build.MODEL ?: "")
        o.put("sdk", Build.VERSION.SDK_INT)
        o.put("car", CarBus.status())
        return o
    }

    private fun pushStatus() {
        if (loaded) web.evaluateJavascript("window.TeyesFlow && TeyesFlow.status(" + statusJson() + ")", null)
    }

    override fun onResume() {
        super.onResume()
        pushStatus()
        Hub.service?.forcePush()
        Hub.service?.onTopPackage(packageName)
        Hub.service?.armResume(2600)
        Hub.main.postDelayed({ requestStartupPerms() }, 700)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
        )
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r); pushStatus(); Hub.service?.forcePush()
    }

    override fun onDestroy() {
        Hub.activity = null
        try { greetPlayer?.release() } catch (e: Exception) {}
        try { pool?.release() } catch (e: Exception) {}
        greetPlayer = null; pool = null
        super.onDestroy()
    }
}
