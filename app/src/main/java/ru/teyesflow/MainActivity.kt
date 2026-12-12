package ru.teyesflow

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var loaded = false
    private var greetPlayed = false
    private var greetPlayer: MediaPlayer? = null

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
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.setSupportZoom(false)
        web.settings.builtInZoomControls = false
        web.settings.displayZoomControls = false
        web.settings.textZoom = 100
        web.settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.setBackgroundColor(Color.parseColor("#05070D"))
        web.addJavascriptInterface(Bridge(this), "TeyesBridge")
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, u: String) {
                loaded = true
                pushStatus()
                Hub.main.postDelayed({ Hub.service?.push() }, 200)
                if (!greetPlayed) { greetPlayed = true; Hub.main.postDelayed({ playGreet() }, 500) }
            }
        }
        setContentView(web)
        Hub.activity = this
        web.loadUrl("file:///android_asset/launcher.html")
        try { startForegroundService(Intent(this, DataService::class.java)) } catch (e: Exception) { }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        pushStatus()
        Hub.service?.push()
    }

    private fun playGreet() {
        if (!Config.obj(this).optBoolean("greet", true)) return
        try {
            greetPlayer?.release()
            val mp = MediaPlayer()
            val f = File(filesDir, "greet.mp3")
            if (f.exists()) mp.setDataSource(f.path)
            else {
                val afd = assets.openFd("greet.mp3")
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length); afd.close()
            }
            mp.setOnCompletionListener { it.release(); greetPlayer = null }
            mp.setOnErrorListener { p, _, _ -> p.release(); greetPlayer = null; true }
            mp.prepare(); mp.start(); greetPlayer = mp
        } catch (e: Exception) { }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.apply {
                hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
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
            } catch (e: Exception) { }
        }
        if (i == null) return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            startActivity(i)
            Hub.service?.onAppLaunched(pkg)
            true
        } catch (e: Exception) { false }
    }

    fun launchPackage(pkg: String) {
        if (!tryStart(pkg)) android.widget.Toast.makeText(this, "Не удалось запустить: $pkg", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun launchApp(key: String) {
        val cfg = Config.obj(this)
        val custom = cfg.optJSONObject("pkg")?.optString(key, "") ?: ""
        if (custom.isNotBlank() && tryStart(custom)) return
        when (key) {
            "phone" -> {
                try { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                Hub.service?.onAppLaunched("com.android.dialer")
                return
            }
            "home" -> {
                Hub.service?.suppressReturn(60000)
                try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                return
            }
            "settings" -> {
                if (listOf("com.teyes.settings", "com.teyes.carsettings", "com.teyes.factorysettings").any { tryStart(it) }) return
                try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                return
            }
            "bt" -> {
                if (listOf("com.teyes.bluetooth", "com.teyes.bt", "com.teyes.btphone").any { tryStart(it) }) return
                try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
                return
            }
        }
        val cands = when (key) {
            "nav" -> listOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps", "ru.dublgis.dgismobile")
            "music" -> listOf("com.krosbits.musicolet", "com.teyes.music", "com.android.music", "com.maxxt.music", "com.teyes.musicplayer")
            "radio" -> listOf("com.teyes.radio", "com.teyes.fmradio", "com.android.fmradio", "com.pcradio", "ru.pcradio", "com.maxxt.radio", "com.teyes.tuner")
            "radar" -> listOf("com.strelka", "ru.strelka", "com.antiradar", "ru.antiradar", "com.speedcam", "ru.speedcam", "com.hudspeed")
            "video" -> listOf("com.teyes.video", "com.mxtech.videoplayer.ad", "org.videolan.vlc", "com.android.gallery3d")
            "weather" -> listOf("ru.yandex.weatherplugin", "com.teyes.weather", "com.gismeteo.client")
            else -> emptyList()
        }
        if (cands.any { tryStart(it) }) return
        android.widget.Toast.makeText(this, "Приложение не найдено — выбери его в настройках", android.widget.Toast.LENGTH_LONG).show()
    }

    fun bringToFront() {
        try {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } catch (e: Exception) { }
    }

    fun statusJson(): JSONObject {
        val o = JSONObject()
        o.put("overlay", Settings.canDrawOverlays(this))
        val flat = packageName + "/" + FlowNotificationListener::class.java.name
        val en = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_NOTIFICATION_LISTENERS) ?: ""
        o.put("notif", en.contains(flat))
        val accFlat = packageName + "/" + FlowAccessibilityService::class.java.name
        val acc = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        o.put("accessibility", acc.contains(accFlat) || FlowAccessibilityService.connected)
        val storage = if (Build.VERSION.SDK_INT >= 33)
            checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        else checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        o.put("storage", storage)
        o.put("location", checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
        o.put("write", Settings.System.canWrite(this))
        o.put("serviceRunning", Hub.service != null)
        o.put("navConnected", FlowNotificationListener.connected)
        o.put("navTitle", FlowNotificationListener.navTitle)
        o.put("model", Build.MODEL ?: "")
        return o
    }

    private fun pushStatus() {
        if (loaded) web.evaluateJavascript("window.TeyesFlow && TeyesFlow.status(" + statusJson() + ")", null)
    }

    override fun onResume() {
        super.onResume()
        pushStatus()
        Hub.service?.push()
        Hub.service?.onTopPackage(packageName)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
        )
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r); pushStatus()
    }

    override fun onDestroy() {
        Hub.activity = null
        try { greetPlayer?.release() } catch (e: Exception) { }
        greetPlayer = null
        super.onDestroy()
    }
}
