package ru.teyesflow

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.widget.Toast

class Bridge(private val a: MainActivity) {
    @JavascriptInterface fun getConfig(): String = Config.get(a)
    @JavascriptInterface fun setConfig(json: String) { Config.set(a, json) }
    @JavascriptInterface fun launchApp(key: String) {
        Hub.main.post { a.launchApp(key) }
    }
    @JavascriptInterface fun media(cmd: String) {
        Hub.main.post { Hub.service?.media(cmd) }
    }
    @JavascriptInterface fun setVolume(pct: Int) {
        Hub.main.post { Hub.service?.setVolume(pct) }
    }
    @JavascriptInterface fun toggleMute() {
        Hub.main.post { Hub.service?.toggleMute() }
    }
    @JavascriptInterface fun setBrightness(pct: Int): Boolean {
        return Hub.service?.setBrightness(pct) ?: false
    }
    @JavascriptInterface fun goHome() {
        Hub.main.post {
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            a.startActivity(i)
        }
    }
    @JavascriptInterface fun closeApp() {
        Hub.main.post { a.finish() }
    }
    @JavascriptInterface fun permStatus(): String = a.statusJson().toString()
    @JavascriptInterface fun requestOverlay() {
        a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName)))
    }
    @JavascriptInterface fun requestNotif() {
        a.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
    @JavascriptInterface fun requestLocation() {
        a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS), 7)
    }
    @JavascriptInterface fun requestWrite() {
        a.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + a.packageName)))
    }
    @JavascriptInterface fun openBattery() {
        a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
    @JavascriptInterface fun openAppInfo() {
        a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.packageName)))
    }
    @JavascriptInterface fun toast(m: String) {
        Hub.main.post { Toast.makeText(a, m, Toast.LENGTH_SHORT).show() }
    }
    @JavascriptInterface fun startDataService() {
        Hub.main.post {
            a.startForegroundService(Intent(a, DataService::class.java))
        }
    }
    @JavascriptInterface fun stopDataService() {
        Hub.main.post { a.stopService(Intent(a, DataService::class.java)) }
    }
}
