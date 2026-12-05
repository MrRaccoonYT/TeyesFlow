package ru.teyesflow

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Bridge(private val a: MainActivity) {
    @JavascriptInterface fun getConfig(): String = Config.get(a)
    @JavascriptInterface fun setConfig(json: String) { Config.set(a, json) }

    @JavascriptInterface fun getInstalledApps(): String {
        val pm = a.packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val arr = JSONArray(); val seen = HashSet<String>()
        for (r in list) {
            val pkg = r.activityInfo.packageName
            if (pkg == a.packageName || !seen.add(pkg)) continue
            val o = JSONObject(); o.put("pkg", pkg); o.put("label", r.loadLabel(pm).toString()); arr.put(o)
        }
        return arr.toString()
    }

    @JavascriptInterface fun launchPackage(pkg: String) {
        Hub.main.post {
            val i = a.packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); try { a.startActivity(i) } catch (e: Exception) {} }
            else toast("Приложение не найдено: " + pkg)
        }
    }
    @JavascriptInterface fun bringToFront() {
        Hub.main.post {
            a.startActivity(Intent(a, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }
    @JavascriptInterface fun launchApp(key: String) { Hub.main.post { a.launchApp(key) } }
    @JavascriptInterface fun media(cmd: String) { Hub.main.post { Hub.service?.media(cmd) } }
    @JavascriptInterface fun setVolume(pct: Int) { Hub.main.post { Hub.service?.setVolume(pct) } }
    @JavascriptInterface fun toggleMute() { Hub.main.post { Hub.service?.toggleMute() } }
    @JavascriptInterface fun setBrightness(pct: Int): Boolean = Hub.service?.setBrightness(pct) ?: false
    @JavascriptInterface fun goHome() {
        Hub.main.post { a.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    @JavascriptInterface fun closeApp() { Hub.main.post { a.finish() } }
    @JavascriptInterface fun permStatus(): String = a.statusJson().toString()
    @JavascriptInterface fun requestOverlay() { a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName))) }
    @JavascriptInterface fun requestNotif() { a.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    @JavascriptInterface fun requestLocation() { a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS), 7) }
    @JavascriptInterface fun requestWrite() { a.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + a.packageName))) }
    @JavascriptInterface fun openBattery() { a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    @JavascriptInterface fun openAppInfo() { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.packageName))) }
    @JavascriptInterface fun toast(m: String) { Hub.main.post { Toast.makeText(a, m, Toast.LENGTH_SHORT).show() } }
    @JavascriptInterface fun startDataService() { Hub.main.post { a.startForegroundService(Intent(a, DataService::class.java)) } }
    @JavascriptInterface fun stopDataService() { Hub.main.post { a.stopService(Intent(a, DataService::class.java)) } }

    @JavascriptInterface fun saveBackground(dataUrl: String) {
        try {
            val b = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
            File(a.filesDir, "bg.jpg").writeBytes(b)
        } catch (e: Exception) { }
    }
    @JavascriptInterface fun getBackground(): String {
        return try {
            val f = File(a.filesDir, "bg.jpg")
            if (!f.exists()) "" else "data:image/jpeg;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
        } catch (e: Exception) { "" }
    }
    @JavascriptInterface fun clearBackground() { try { File(a.filesDir, "bg.jpg").delete() } catch (e: Exception) {} }
    @JavascriptInterface fun saveGreet(dataUrl: String) {
        try {
            val b = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
            File(a.filesDir, "greet.mp3").writeBytes(b)
        } catch (e: Exception) { }
    }
}
