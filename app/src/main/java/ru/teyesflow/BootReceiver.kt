package ru.teyesflow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED) return
        val cfg = Config.obj(c)
        val boot = cfg.optBoolean("launchOnBoot", false)
        val auto = cfg.optBoolean("autostart", false)
        if (!boot && !auto) return
        if (auto || boot) c.startForegroundService(Intent(c, DataService::class.java))
        if (boot && Settings.canDrawOverlays(c)) {
            c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
