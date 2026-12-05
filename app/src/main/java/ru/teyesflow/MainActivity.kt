package ru.teyesflow

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var loaded = false
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var greetPlayed = false
    private var greetPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            val trace = android.util.Log.getStackTraceString(e)
            try { File(getExternalFilesDir(null), "crash.txt").writeText(trace) } catch (_: Exception) {}
            val i = Intent(this, CrashActivity::class.java)
                .putExtra("trace", trace)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(i)
            android.os.Process.killProcess(android.os.Process.myPid())
        }
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.setBackgroundColor(Color.parseColor("#05070D"))
        web.addJavascriptInterface(Bridge(this), "TeyesBridge")
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, u: String) {
                loaded = true
                pushStatus()
                Hub.main.postDelayed({ Hub.service?.push() }, 200)
                if (!greetPlayed) {
                    greetPlayed = true
                    Hub.main.postDelayed({ playGreet() }, 450)
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(w: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                val audio = params.acceptTypes.any { it.contains("audio") }
                val i = Intent(Intent.ACTION_GET_CONTENT)
                i.type = if (audio) "audio/*" else "image/*"
                i.addCategory(Intent.CATEGORY_OPENABLE)
                startActivityForResult(Intent.createChooser(i, "Выбери файл"), 101)
                return true
            }
        }
        setContentView(web)
        Hub.activity = this
        web.loadUrl("file:///android_asset/launcher.html")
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
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
            }
            mp.setOnCompletionListener { it.release(); greetPlayer = null }
            mp.setOnErrorListener { p, _, _ -> p.release(); greetPlayer = null; true }
            mp.prepare()
            mp.start()
            greetPlayer = mp
        } catch (e: Exception) { }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 101) return
        if (resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            try {
                val isAudio = contentResolver.getType(uri)?.startsWith("audio") == true
                val name = if (isAudio) "greet.mp3" else "bg.jpg"
                contentResolver.openInputStream(uri)?.use { ins ->
                    File(filesDir, name).outputStream().use { ins.copyTo(it) }
                }
                if (!isAudio) {
                    val b = File(filesDir, "bg.jpg").readBytes()
                    val d = "data:image/jpeg;base64," + Base64.encodeToString(b, Base64.NO_WRAP)
                    web.evaluateJavascript("window.TeyesFlow && TeyesFlow.setBackground(" + JSONObject.quote(d) + ")", null)
                }
            } catch (e: Exception) { }
            fileCb?.onReceiveValue(arrayOf(uri))
        } else fileCb?.onReceiveValue(null)
        fileCb = null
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

    fun launchApp(key: String) {
        val pm = packageManager
        val intent: Intent? = when (key) {
            "phone" -> Intent(Intent.ACTION_DIAL)
            "home" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            else -> {
                val pkg = Config.obj(this).optJSONObject("pkg")?.optString(key, "") ?: ""
                if (pkg.isNotBlank()) pm.getLaunchIntentForPackage(pkg)
                else if (key == "radio") listOf("com.pcradio", "ru.pcradio", "com.maxxt.radio", "com.android.fmradio").firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
                else if (key == "radar") listOf("com.strelka", "ru.strelka", "com.antiradar", "ru.antiradar", "com.speedcam", "ru.speedcam").firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
                else null
            }
        }
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(intent) } catch (e: Exception) { }
        }
    }

    fun statusJson(): JSONObject {
        val o = JSONObject()
        o.put("overlay", Settings.canDrawOverlays(this))
        val flat = packageName + "/" + FlowNotificationListener::class.java.name
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        o.put("notif", enabled.contains(flat))
        o.put("location", checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
        o.put("write", Settings.System.canWrite(this))
        o.put("serviceRunning", Hub.service != null)
        o.put("navConnected", FlowNotificationListener.connected)
        o.put("navTitle", FlowNotificationListener.navTitle)
        return o
    }

    private fun pushStatus() {
        if (loaded) web.evaluateJavascript("window.TeyesFlow && TeyesFlow.status(" + statusJson() + ")", null)
    }

    override fun onResume() {
        super.onResume()
        pushStatus()
        Hub.service?.push()
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
        )
    }

    override fun onDestroy() {
        Hub.activity = null
        try { greetPlayer?.release() } catch (e: Exception) { }
        greetPlayer = null
        super.onDestroy()
    }
}
