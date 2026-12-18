package com.firerobot.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent

/** Serializes screen gestures and reports completion/cancellation to the caller. */
class RobotAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile private var instance: RobotAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            val expected = "${context.packageName}/${RobotAccessibilityService::class.java.name}"
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) if (splitter.next().equals(expected, ignoreCase = true)) return true
            return false
        }

        /** A StrokeDescription ending at endX/endY generates the touch release (ACTION_UP). */
        fun dragAndRelease(
            startX: Float, startY: Float, endX: Float, endY: Float,
            durationMs: Long = 340L,
            onResult: (completed: Boolean) -> Unit
        ): Boolean {
            val service = instance ?: return false
            if (Looper.myLooper() != Looper.getMainLooper() || service.gestureInFlight) return false
            if (!startX.isFinite() || !startY.isFinite() || !endX.isFinite() || !endY.isFinite()) return false
            val path = Path().apply { moveTo(startX, startY); lineTo(endX, endY) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(180L, 700L))
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            service.gestureInFlight = true
            val accepted = service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    service.gestureInFlight = false
                    onResult(true)
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    service.gestureInFlight = false
                    onResult(false)
                }
            }, Handler(Looper.getMainLooper()))
            if (!accepted) service.gestureInFlight = false
            return accepted
        }
    }

    @Volatile private var gestureInFlight = false

    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { gestureInFlight = false }
    override fun onDestroy() { gestureInFlight = false; if (instance === this) instance = null; super.onDestroy() }
}
