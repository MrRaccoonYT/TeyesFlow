package ru.teyesflow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val a = i.action ?: return
        if (a != Intent.ACTION_BOOT_COMPLETED && a != Intent.ACTION_MY_PACKAGE_REPLACED &&
            a != "android.intent.action.QUICKBOOT_POWERON" && a != "com.htc.intent.action.QUICKBOOT_POWERON") return
        val cfg = Config.obj(c)
        if (!cfg.optBoolean("autostart", true) && !cfg.optBoolean("launchOnBoot", false)) return
        try {
            c.startForegroundService(Intent(c, DataService::class.java).setAction(DataService.ACT_BOOT))
        } catch (e: Exception) {
            try { c.startService(Intent(c, DataService::class.java).setAction(DataService.ACT_BOOT)) } catch (_: Exception) {}
        }
    }
}
