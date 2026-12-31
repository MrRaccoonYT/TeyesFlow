package ru.teyesflow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CarBus {
    @Volatile var reverse = false
    @Volatile var tempL = -1.0
    @Volatile var tempR = -1.0
    @Volatile var fan = -1
    @Volatile var ac = false
    @Volatile var doors = 0
    @Volatile var parking = -1
    @Volatile var lastAction = ""
    @Volatile var hits = 0

    private val log = ArrayDeque<String>()
    private val watched = LinkedHashSet<String>()
    private var receiver: BroadcastReceiver? = null
    private var app: Context? = null
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val DEFAULTS = listOf(
        "android.intent.action.CANBUS", "android.intent.action.CANBUS_INFO", "android.intent.action.CAR_INFO",
        "android.intent.action.CAR_STATE", "android.intent.action.CAR_SIGNAL", "android.intent.action.REVERSE",
        "android.intent.action.BACKCAR", "android.intent.action.DOOR", "android.intent.action.PARKING",
        "android.intent.action.AIR_CONDITIONER", "com.android.backcar", "com.android.systemui.canbus",
        "com.fyt.canbus", "fyt.canbus.data", "com.fyt.reverse", "com.fyt.door", "com.fyt.aircondition",
        "com.fyt.parking", "com.teyes.canbus", "teyes.canbus.data", "com.teyes.carinfo",
        "com.teyes.airconditioner", "com.tw.canbus", "com.tw.cardata"
    )

    fun start(c: Context) {
        if (receiver != null) return
        app = c.applicationContext
        DEFAULTS.forEach { watched.add(it) }
        register()
    }

    fun watch(action: String) {
        val a = action.trim()
        if (a.isEmpty()) return
        watched.add(a)
        register()
    }

    fun watchedCount(): Int = watched.size

    private fun register() {
        val c = app ?: return
        receiver?.let { try { c.unregisterReceiver(it) } catch (e: Exception) {} }
        val f = IntentFilter()
        watched.forEach { f.addAction(it) }
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, i: Intent?) { if (i != null) handle(i) }
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
            else c.registerReceiver(r, f)
            receiver = r
        } catch (e: Exception) { }
    }

    private fun num(v: Any?): Double = try {
        when (v) {
            is Number -> v.toDouble()
            is Boolean -> if (v) 1.0 else 0.0
            is String -> v.replace(",", ".").filter { it.isDigit() || it == '.' || it == '-' }.toDouble()
            else -> Double.NaN
        }
    } catch (e: Exception) { Double.NaN }

    private fun handle(i: Intent) {
        val a = i.action ?: return
        lastAction = a
        hits++
        val sb = StringBuilder()
        val low = a.lowercase()
        try {
            val ex = i.extras
            if (ex != null) {
                for (k in ex.keySet()) {
                    val v = ex.get(k)
                    val vs = if (v is ByteArray) "bytes[" + v.size + "]" else v?.toString() ?: "null"
                    sb.append(k).append('=').append(vs).append(' ')
                    val kl = k.lowercase()
                    val d = num(v)
                    when {
                        kl.contains("reverse") || kl.contains("backcar") || kl.contains("back_gear") ->
                            if (!d.isNaN()) reverse = d != 0.0
                        kl.contains("temp") && (kl.contains("left") || kl.contains("driver") || kl.endsWith("l")) ->
                            if (!d.isNaN() && d in 10.0..35.0) tempL = d
                        kl.contains("temp") && (kl.contains("right") || kl.contains("pass") || kl.endsWith("r")) ->
                            if (!d.isNaN() && d in 10.0..35.0) tempR = d
                        kl.contains("fan") || kl.contains("blow") || kl.contains("wind") ->
                            if (!d.isNaN() && d in 0.0..12.0) fan = d.toInt()
                        kl == "ac" || kl.contains("compress") || kl.contains("a_c") ->
                            if (!d.isNaN()) ac = d != 0.0
                        kl.contains("door") -> if (!d.isNaN()) doors = d.toInt()
                        kl.contains("park") || kl.contains("radar") -> if (!d.isNaN()) parking = d.toInt()
                    }
                }
            }
        } catch (e: Exception) { }
        if (low.contains("reverse") || low.contains("backcar")) {
            val d = num(i.extras?.get("state") ?: i.extras?.get("value") ?: i.getIntExtra("state", 1))
            reverse = if (d.isNaN()) true else d != 0.0
        }
        val line = fmt.format(Date()) + "  " + a + (if (sb.isNotEmpty()) "  { " + sb.toString().trim() + " }" else "  { без extras }")
        synchronized(log) {
            log.addFirst(line.take(400))
            while (log.size > 120) log.removeLast()
        }
        Hub.main.post { Hub.service?.forcePush() }
    }

    fun status(): JSONObject {
        val o = JSONObject()
        o.put("reverse", reverse)
        o.put("tempL", if (tempL < 0) JSONObject.NULL else tempL)
        o.put("tempR", if (tempR < 0) JSONObject.NULL else tempR)
        o.put("fan", fan)
        o.put("ac", ac)
        o.put("doors", doors)
        o.put("parking", parking)
        o.put("lastAction", lastAction)
        o.put("hits", hits)
        o.put("watched", watched.size)
        return o
    }

    fun logJson(): String {
        val arr = JSONArray()
        synchronized(log) { log.take(60).forEach { arr.put(it) } }
        return arr.toString()
    }

    fun clear() { synchronized(log) { log.clear() }; hits = 0; lastAction = "" }
}
