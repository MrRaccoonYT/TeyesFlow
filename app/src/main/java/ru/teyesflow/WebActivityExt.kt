package ru.teyesflow

import android.webkit.WebView

// Расширение для MainActivity, чтобы DataService мог обратиться к WebView без публичного поля.
fun MainActivity.webView(): WebView? {
    return try {
        val f = MainActivity::class.java.getDeclaredField("web")
        f.isAccessible = true
        f.get(this) as WebView
    } catch (e: Exception) { null }
}
