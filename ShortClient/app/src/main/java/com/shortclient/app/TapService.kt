package com.shortclient.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/** Wykonuje dotknięcie ekranu w podanym punkcie (to jest "naciśnięcie klawisza"). */
class TapService : AccessibilityService() {
    companion object {
        @Volatile var inst: TapService? = null
        fun tap(x: Float, y: Float): Boolean {
            val s = inst ?: return false
            val path = Path().apply { moveTo(x, y) }
            val g = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 40)).build()
            return s.dispatchGesture(g, null, null)
        }
    }
    override fun onServiceConnected() { inst = this }
    override fun onUnbind(intent: Intent?): Boolean { inst = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
