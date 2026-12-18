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
        fun down(x: Float, y: Float): Boolean = inst?.holdStart(x, y) ?: false
        fun up() { inst?.holdEnd() }
    }

    private var stroke: GestureDescription.StrokeDescription? = null
    private var path = Path()
    private var holding = false
    private var releasePending = false

    /** Palec w dół = klawisz wciśnięty (dotyk trwa, dopóki nie wywołasz holdEnd). */
    private fun holdStart(x: Float, y: Float): Boolean {
        holding = true; releasePending = false; stroke = null
        path = Path().apply { moveTo(x, y) }
        val st = GestureDescription.StrokeDescription(path, 0, 50, true)
        return dispatchGesture(GestureDescription.Builder().addStroke(st).build(),
            object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { stroke = st; if (releasePending) finish() }
                override fun onCancelled(g: GestureDescription?) { holding = false; stroke = null }
            }, null)
    }

    private fun finish() {
        val st = stroke ?: return
        stroke = null; holding = false; releasePending = false
        dispatchGesture(GestureDescription.Builder().addStroke(st.continueStroke(path, 0, 30, false)).build(), null, null)
    }

    private fun holdEnd() { if (stroke != null) finish() else if (holding) releasePending = true }

    override fun onServiceConnected() { inst = this }
    override fun onUnbind(intent: Intent?): Boolean { inst = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
