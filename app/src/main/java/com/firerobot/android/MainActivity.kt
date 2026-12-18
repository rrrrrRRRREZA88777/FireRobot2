package com.firerobot.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    companion object {
        private const val REQUEST_PROJECTION = 4102
        private const val REQUEST_NOTIFICATIONS = 4103
        private const val BG = 0xFF101827.toInt()
        private const val PANEL = 0xFF1B293B.toInt()
        private const val ACCENT = 0xFF27B6A5.toInt()
        private const val MUTED = 0xFF9FB0C5.toInt()
    }

    private lateinit var status: TextView
    private lateinit var permissionStatus: TextView
    private var waitingForOverlay = false
    private lateinit var autoFireButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.decorView.systemUiVisibility = 0
        buildUi()
        refreshPermissionStatus()
        refreshAutoFireButton()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(20), dp(18), dp(20), dp(20))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val cover = ImageView(this).apply {
            setImageResource(R.drawable.fire_robot_cover)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "کاور تکنولوژیک FireRobot"
        }
        content.addView(cover, LinearLayout.LayoutParams(dp(260), dp(260)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(7)
        })
        content.addView(label("ANDROID  •  VERSION 0.4.0", MUTED, 11f, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(18))
        }, matchWrap())

        val intro = panel()
        intro.addView(label("تشخیص آتش و گربه‌ها؛ هدف‌گیری خودکار", Color.WHITE, 18f, true))
        intro.addView(label("ابتدا مجوزها را بررسی کن؛ سپس جلسه تحلیل را شروع کن. بازی‌خان را خودت باز کن. آتش، گربه نارنجی و گربه خاکستری هدف‌های احتمالی هستند.", MUTED, 14f, false).apply {
            setPadding(0, dp(8), 0, 0)
        })
        content.addView(intro, matchWrap())

        permissionStatus = label("وضعیت مجوزها در حال بررسی…", MUTED, 13f, false)
        val permissionPanel = panel().apply {
            addView(label("آماده‌سازی", Color.WHITE, 16f, true))
            addView(permissionStatus.apply { setPadding(0, dp(9), 0, 0) })
        }
        content.addView(permissionPanel, matchWrap())

        val start = actionButton("شروع جلسه  ›", ACCENT) { beginSession() }
        content.addView(start, matchWrap())
        autoFireButton = actionButton("", 0xFF236B5A.toInt()) { toggleAutoFire() }
        content.addView(autoFireButton, matchWrap())
        val accessibility = actionButton("فعال‌سازی سرویس کنترل لمس", 0xFF34445A.toInt()) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        content.addView(accessibility, matchWrap())
        val stop = actionButton("پایان جلسه و آزادسازی منابع", 0xFF34445A.toInt()) { endSession("جلسه متوقف شد؛ منابع آزاد شدند.") }
        content.addView(stop, matchWrap())

        status = label("وضعیت: آماده برای شروع", 0xFF8FE3D7.toInt(), 14f, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(16), dp(10), dp(12))
        }
        content.addView(status, matchWrap())

        val note = label("راهنما: شلیک خودکار برای آتش و گربه‌های نارنجی/خاکستری پس از فعال‌سازی Accessibility انجام می‌شود. دکمه شناور تحلیل را روشن/خاموش می‌کند؛ لمس طولانی آن جلسه را می‌بندد. تشخیص رنگی و مختصات لمس هنوز آزمایشی‌اند و برخورد واقعی باید در بازی بررسی شود.", MUTED, 12f, false)
        note.setPadding(dp(4), dp(12), dp(4), dp(12))
        content.addView(note, matchWrap())

        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun beginSession() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            status.text = "وضعیت: اجازه اعلان را صادر کن و دوباره شروع را بزن."
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            waitingForOverlay = true
            status.text = "وضعیت: مجوز دکمه شناور لازم است. پس از فعال‌سازی، دوباره شروع را بزن."
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        status.text = "وضعیت: منتظر تأیید ضبط صفحه…"
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_PROJECTION)
    }

    @Deprecated("Kept for compatibility with the current Android target")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                val capture = Intent(this, ScreenCaptureService::class.java).apply {
                    action = ScreenCaptureService.ACTION_START
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                startForegroundService(capture)
                startService(Intent(this, FloatingButtonService::class.java).apply {
                    action = FloatingButtonService.ACTION_SHOW
                })
                status.text = "وضعیت: جلسه آماده است؛ برای تحلیل، دکمه شناور را لمس کن."
            } else {
                status.text = "وضعیت: اجازه ضبط صفحه داده نشد؛ جلسه شروع نشد."
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
        refreshAutoFireButton()
        if (waitingForOverlay && Settings.canDrawOverlays(this)) {
            waitingForOverlay = false
            status.text = "وضعیت: مجوز شناور فعال شد؛ اکنون شروع جلسه را بزن."
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) {
            status.text = if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
                "وضعیت: مجوز اعلان فعال شد؛ دوباره شروع را بزن."
            else "وضعیت: بدون اجازه اعلان ادامه نمی‌دهیم؛ مجوز را از تنظیمات فعال کن."
            refreshPermissionStatus()
        }
    }

    private fun endSession(message: String) {
        stopService(Intent(this, ScreenCaptureService::class.java))
        stopService(Intent(this, FloatingButtonService::class.java))
        status.text = "وضعیت: $message"
    }

    private fun refreshPermissionStatus() {
        if (!::permissionStatus.isInitialized) return
        val overlay = if (Settings.canDrawOverlays(this)) "✓ دکمه شناور" else "○ دکمه شناور لازم است"
        val notification = if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) "✓ اعلان سرویس" else "○ اعلان سرویس لازم است"
        val accessibility = if (RobotAccessibilityService.isEnabled(this)) "✓ کنترل لمس فعال" else "○ کنترل لمس باید در تنظیمات فعال شود"
        permissionStatus.text = "$overlay\n$notification\n$accessibility\nضبط صفحه: هنگام شروع از اندروید اجازه گرفته می‌شود."
    }

    private fun toggleAutoFire() {
        val prefs = getSharedPreferences("firerobot_settings", MODE_PRIVATE)
        val enabled = !prefs.getBoolean("auto_fire_enabled", true)
        prefs.edit().putBoolean("auto_fire_enabled", enabled).apply()
        refreshAutoFireButton()
        status.text = if (enabled) {
            if (RobotAccessibilityService.isEnabled(this)) "وضعیت: شلیک خودکار مسلح شد؛ آتش و گربه‌ها پس از تشخیص پایدار هدف‌گیری می‌شوند."
            else "وضعیت: شلیک خودکار روشن شد؛ برای اجرای آن سرویس کنترل لمس را فعال کن."
        } else "وضعیت: شلیک خودکار خاموش شد."
    }

    private fun refreshAutoFireButton() {
        if (!::autoFireButton.isInitialized) return
        val enabled = getSharedPreferences("firerobot_settings", MODE_PRIVATE).getBoolean("auto_fire_enabled", true)
        autoFireButton.text = if (enabled) "شلیک خودکار: روشن ✓" else "شلیک خودکار: خاموش"
        autoFireButton.background = rounded(if (enabled) 0xFF236B5A.toInt() else 0xFF34445A.toInt(), 14)
    }

    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(17), dp(16), dp(17), dp(16))
        background = rounded(PANEL, 18)
    }.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(13) } }

    private fun label(textValue: String, color: Int, size: Float, bold: Boolean) = TextView(this).apply {
        text = textValue
        setTextColor(color)
        textSize = size
        if (bold) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.START
    }

    private fun actionButton(title: String, color: Int, action: () -> Unit) = Button(this).apply {
        text = title
        textSize = 15f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = rounded(color, 14)
        setPadding(dp(10), dp(9), dp(10), dp(9))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(10) }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
