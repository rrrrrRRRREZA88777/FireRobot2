package com.firerobot.android

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

class FloatingButtonService : Service() {
    companion object {
        const val ACTION_SHOW = "com.firerobot.android.FLOATING_SHOW"
        private const val ACTION_STOP = "com.firerobot.android.FLOATING_STOP"
    }

    private lateinit var windowManager: WindowManager
    private var button: TextView? = null
    private var analyzing = false
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false
    private var longPressTriggered = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val longPressAction = Runnable {
        longPressTriggered = true
        stopSession()
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showFloatingButton()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        if (button == null) showFloatingButton()
        return START_NOT_STICKY
    }

    private fun showFloatingButton() {
        val view = TextView(this).apply {
            text = "FR\nآماده"
            textSize = 12f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = makeBackground(false)
            elevation = dp(8).toFloat()
        }
        val params = WindowManager.LayoutParams(
            dp(68), dp(68),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(14)
            y = dp(180)
        }

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    moved = false
                    longPressTriggered = false
                    mainHandler.postDelayed(longPressAction, 650L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) + abs(dy) > dp(7)) { moved = true; mainHandler.removeCallbacks(longPressAction) }
                    if (moved) {
                        params.x = (startX - dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        windowManager.updateViewLayout(v, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPressAction)
                    if (!moved && !longPressTriggered) toggleAnalysis()
                    true
                }
                MotionEvent.ACTION_CANCEL -> { mainHandler.removeCallbacks(longPressAction); true }
                else -> true
            }
        }
        windowManager.addView(view, params)
        button = view
    }

    private fun toggleAnalysis() {
        analyzing = !analyzing
        button?.text = if (analyzing) "FR\nتحلیل" else "FR\nمکث"
        button?.background = makeBackground(analyzing)
        startService(Intent(this, ScreenCaptureService::class.java).apply {
            action = ScreenCaptureService.ACTION_TOGGLE_ANALYSIS
        })
    }

    private fun stopSession() {
        stopService(Intent(this, ScreenCaptureService::class.java))
        stopSelf()
    }

    private fun makeBackground(active: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (active) Color.rgb(18, 151, 115) else Color.rgb(47, 91, 145))
        setStroke(dp(2), Color.WHITE)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        button?.let { if (it.isAttachedToWindow) windowManager.removeView(it) }
        button = null
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
