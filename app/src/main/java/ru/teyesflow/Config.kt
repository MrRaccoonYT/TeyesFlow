package ru.teyesflow

import android.content.Context
import org.json.JSONObject

object Config {
    const val DEFAULT = """{"autostart":false,"sound":true,"accent":"amber","grid":2,"pkg":{"nav":"ru.yandex.yandexnavi","music":"com.krosbits.musicolet","radio":""},"shortcuts":["nav","music","radio","phone","bt","video","weather","settings"]}"""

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
