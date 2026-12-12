package ru.teyesflow

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent

class FlowAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var connected = false
        @Volatile var topPackage = ""
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = true
        try {
            val i = serviceInfo ?: AccessibilityServiceInfo()
            i.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            i.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            i.notificationTimeout = 120
            i.packageNames = null
            serviceInfo = i
        } catch (e: Exception) { }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = event.packageName?.toString() ?: return
        if (p.isBlank() || p == "com.android.systemui") return
        topPackage = p
        Hub.main.post { Hub.service?.onTopPackage(p) }
    }

    override fun onInterrupt() { }

    override fun onDestroy() {
        connected = false
        super.onDestroy()
    }
}
