package ru.teyesflow

import android.content.Context
import org.json.JSONObject

object Config {
    const val DEFAULT = """{"autostart":true,"launchOnBoot":false,"returnHome":true,"autoReturn":true,"greet":true,"sound":true,"accent":"amber","source":"music","radarBanner":true,"radarSound":true,"resumeAudio":true,"nightMode":"auto","nightWarm":55,"nightScrim":58,"nightDim":0,"pkg":{"nav":"ru.yandex.yandexnavi","music":"","radio":"","bt":"","radar":"","video":"","weather":"","settings":""},"shortcuts":["nav","music","radio","phone","bt","radar","video","weather","settings"],"autoApps":[]}"""

    fun get(c: Context): String =
        c.getSharedPreferences("teyesflow", 0).getString("cfg", DEFAULT) ?: DEFAULT

    fun set(c: Context, json: String) {
        try {
            JSONObject(json)
            c.getSharedPreferences("teyesflow", 0).edit().putString("cfg", json).apply()
        } catch (e: Exception) { }
    }

    fun obj(c: Context): JSONObject =
        try { JSONObject(get(c)) } catch (e: Exception) { JSONObject(DEFAULT) }
}
