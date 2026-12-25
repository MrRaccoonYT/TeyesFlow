package ru.teyesflow
import android.webkit.WebView
fun MainActivity.webView(): WebView? = try {
    val f = MainActivity::class.java.getDeclaredField("web"); f.isAccessible = true; f.get(this) as WebView
} catch (e: Exception) { null }
