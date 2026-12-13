package ru.teyesflow

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

class Bridge(private val a: MainActivity) {

    companion object {
        private var appsCache: String? = null
        val IMG = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
        val AUD = setOf("mp3", "wav", "ogg", "m4a", "aac", "flac", "opus")
    }

    @JavascriptInterface fun getConfig(): String = Config.get(a)
    @JavascriptInterface fun setConfig(json: String) {
        Config.set(a, json); Hub.main.post { Hub.service?.applyConfig() }
    }

    @JavascriptInterface fun tick() { Hub.main.post { a.beep("tick") } }
    @JavascriptInterface fun soft() { Hub.main.post { a.beep("soft") } }
    @JavascriptInterface fun alert() { Hub.main.post { a.beep("alert") } }
    @JavascriptInterface fun armResume() { Hub.main.post { Hub.service?.armResume(3000) } }
    @JavascriptInterface fun dismissRadar() {
        Hub.main.post {
            FlowNotificationListener.radarActive = false
            Hub.service?.onRadarFinished()
            Hub.service?.push()
        }
    }

    @JavascriptInterface fun deviceInfo(): String {
        val o = JSONObject()
        o.put("model", Build.MODEL ?: ""); o.put("sdk", Build.VERSION.SDK_INT)
        o.put("w", a.resources.displayMetrics.widthPixels); o.put("h", a.resources.displayMetrics.heightPixels)
        return o.toString()
    }

    @JavascriptInterface fun getInstalledApps(): String {
        appsCache?.let { return it }
        val pm = a.packageManager
        val tmp = ArrayList<JSONObject>()
        try {
            val seen = HashSet<String>()
            for (ai in pm.getInstalledApplications(0)) {
                val pkg = ai.packageName
                if (pkg == a.packageName || !seen.add(pkg)) continue
                val launchable = pm.getLaunchIntentForPackage(pkg) != null
                val interesting = pkg.contains("teyes") || pkg.contains("radio") || pkg.contains("music") ||
                    pkg.contains("video") || pkg.contains("bluetooth") || pkg.contains("bt") ||
                    pkg.contains("navi") || pkg.contains("weather") || pkg.contains("player") ||
                    pkg.contains("radar") || pkg.contains("strelka") || pkg.contains("cam")
                if (!launchable && !interesting) continue
                val label = try { pm.getApplicationLabel(ai).toString() } catch (e: Exception) { pkg }
                if (label.isBlank()) continue
                val o = JSONObject()
                o.put("pkg", pkg); o.put("label", label); o.put("launchable", launchable); o.put("icon", iconOf(pkg))
                tmp.add(o)
            }
        } catch (e: Exception) { }
        tmp.sortBy { it.optString("label").lowercase() }
        val arr = JSONArray()
        tmp.take(400).forEach { arr.put(it) }
        val s = arr.toString(); appsCache = s; return s
    }

    private fun iconOf(pkg: String): String = try {
        val d = a.packageManager.getApplicationIcon(pkg)
        val bmp = if (d is BitmapDrawable && d.bitmap != null) d.bitmap else {
            val b = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); d.setBounds(0, 0, 48, 48); d.draw(c); b
        }
        val small = Bitmap.createScaledBitmap(bmp, 48, 48, true)
        val bs = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.PNG, 70, bs)
        Base64.encodeToString(bs.toByteArray(), Base64.NO_WRAP)
    } catch (e: Exception) { "" }

    @JavascriptInterface fun launchPackage(pkg: String) { Hub.main.post { a.launchPackage(pkg) } }
    @JavascriptInterface fun launchApp(key: String) { Hub.main.post { a.launchApp(key) } }
    @JavascriptInterface fun bringToFront() { Hub.main.post { a.bringToFront() } }
    @JavascriptInterface fun media(cmd: String) { Hub.main.post { Hub.service?.media(cmd) } }
    @JavascriptInterface fun setVolume(pct: Int) { Hub.main.post { Hub.service?.setVolume(pct) } }
    @JavascriptInterface fun toggleMute() { Hub.main.post { Hub.service?.toggleMute() } }
    @JavascriptInterface fun setBrightness(pct: Int): Boolean = Hub.service?.setBrightness(pct) ?: false
    @JavascriptInterface fun goHome() {
        Hub.main.post {
            Hub.service?.suppressReturn(60000)
            a.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    @JavascriptInterface fun closeApp() { Hub.main.post { a.finish() } }
    @JavascriptInterface fun permStatus(): String = a.statusJson().toString()
    @JavascriptInterface fun requestOverlay() { a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName))) }
    @JavascriptInterface fun requestNotif() { a.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    @JavascriptInterface fun requestAccessibility() { a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    @JavascriptInterface fun requestLocation() {
        val p = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS)
        a.requestPermissions(p.toTypedArray(), 7)
    }
    @JavascriptInterface fun requestStorage() {
        val p = if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        a.requestPermissions(p, 8)
    }
    @JavascriptInterface fun requestWrite() { a.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + a.packageName))) }
    @JavascriptInterface fun openBattery() { a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    @JavascriptInterface fun openAppInfo() { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.packageName))) }
    @JavascriptInterface fun openAutostart() {
        if (!(a.tryStart("com.teyes.settings") || a.tryStart("com.teyes.carsettings")))
            a.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
    @JavascriptInterface fun toast(m: String) { Hub.main.post { Toast.makeText(a, m, Toast.LENGTH_SHORT).show() } }
    @JavascriptInterface fun startDataService() { Hub.main.post { a.startForegroundService(Intent(a, DataService::class.java)) } }
    @JavascriptInterface fun stopDataService() { Hub.main.post { a.stopService(Intent(a, DataService::class.java)) } }
    @JavascriptInterface fun refreshApps() { appsCache = null }

    @JavascriptInterface fun getRoots(): String {
        val arr = JSONArray(); val seen = HashSet<String>()
        fun add(f: File?, label: String) {
            if (f == null) return
            try {
                if (!f.exists() || !f.canRead() || !seen.add(f.absolutePath)) return
                val o = JSONObject(); o.put("path", f.absolutePath); o.put("label", label); arr.put(o)
            } catch (e: Exception) { }
        }
        add(Environment.getExternalStorageDirectory(), "Память устройства")
        try {
            File("/storage").listFiles()?.forEach { f ->
                if (f.isDirectory && f.canRead() && f.name != "self" && f.name != "emulated") add(f, "USB / " + f.name)
            }
        } catch (e: Exception) { }
        try {
            a.getExternalFilesDirs(null)?.forEach { f ->
                if (f != null) add(File(f.absolutePath.substringBefore("/Android/")), "Накопитель")
            }
        } catch (e: Exception) { }
        add(File("/sdcard"), "sdcard"); add(a.filesDir, "Папка приложения")
        return arr.toString()
    }

    @JavascriptInterface fun listDir(path: String, kind: String): String {
        val o = JSONObject(); val dir = File(path)
        o.put("path", dir.absolutePath); o.put("parent", dir.parentFile?.absolutePath ?: "")
        val entries = JSONArray()
        try {
            val files = dir.listFiles()?.toList() ?: emptyList()
            val sorted = files.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            var n = 0
            for (f in sorted) {
                if (n >= 400) break
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) {
                    val e = JSONObject(); e.put("name", f.name); e.put("path", f.absolutePath); e.put("dir", true); e.put("size", 0)
                    entries.put(e); n++
                } else {
                    val ext = f.extension.lowercase()
                    val ok = when (kind) { "image" -> ext in IMG; "audio" -> ext in AUD; else -> true }
                    if (!ok) continue
                    val e = JSONObject(); e.put("name", f.name); e.put("path", f.absolutePath); e.put("dir", false); e.put("size", f.length())
                    entries.put(e); n++
                }
            }
        } catch (e: Exception) { o.put("error", "Нет доступа") }
        o.put("entries", entries)
        return o.toString()
    }

    @JavascriptInterface fun useFile(path: String, kind: String): String = try {
        val src = File(path)
        if (!src.exists() || src.length() > 20L * 1024 * 1024) ""
        else {
            val dst = File(a.filesDir, if (kind == "audio") "greet.mp3" else "bg.jpg")
            src.inputStream().use { i -> dst.outputStream().use { i.copyTo(it) } }
            if (kind == "audio") "ok" else "data:image/jpeg;base64," + Base64.encodeToString(dst.readBytes(), Base64.NO_WRAP)
        }
    } catch (e: Exception) { "" }

    @JavascriptInterface fun getBackground(): String = try {
        val f = File(a.filesDir, "bg.jpg")
        if (!f.exists()) "" else "data:image/jpeg;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
    } catch (e: Exception) { "" }
    @JavascriptInterface fun clearBackground() { try { File(a.filesDir, "bg.jpg").delete() } catch (e: Exception) {} }
    @JavascriptInterface fun hasGreeting(): Boolean = File(a.filesDir, "greet.mp3").exists()
    @JavascriptInterface fun clearGreeting() { try { File(a.filesDir, "greet.mp3").delete() } catch (e: Exception) {} }
}
