package ru.teyesflow

import android.os.Handler
import android.os.Looper

object Hub {
    @Volatile var service: DataService? = null
    @Volatile var activity: MainActivity? = null
    val main = Handler(Looper.getMainLooper())
}
