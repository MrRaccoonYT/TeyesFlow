package ru.teyesflow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!Config.obj(c).optBoolean("autostart", false)) return
        if (!Settings.canDrawOverlays(c)) return
        // Запускает DataService (он в фоне собирает данные), но НЕ запускает лаунчер.
        // Пользователь сам решает, открывать TEYES FLOW или штатный рабочий стол.
        c.startForegroundService(Intent(c, DataService::class.java))
    }
}
