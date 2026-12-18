package com.firerobot.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

class ScreenCaptureService : Service() {
    companion object {
    const val ACTION_START = "com.firerobot.android.START_CAPTURE"
    const val ACTION_TOGGLE_ANALYSIS = "com.firerobot.android.TOGGLE_ANALYSIS"
    const val EXTRA_RESULT_CODE = "result_code"
    const val EXTRA_RESULT_DATA = "result_data"
    private const val CHANNEL_ID = "firerobot_capture_v031"
    private const val NOTIFICATION_ID = 313
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var analyzer: FrameAnalyzer? = null
    private val analyzing = AtomicBoolean(false)
    private var lastFrameAt = 0L
    private var lastNotificationAt = 0L
    private var frameCount = 0L
    private var screenWidth = 0
    private var screenHeight = 0
    private var densityDpi = 0
    private var statusBarPx = 0
    private var navigationBarPx = 0
    private var gestureInFlight = false
    private var shotSentForCurrentTarget = false
    private var gestureAttempts = 0
    private var targetMissingFrames = 0
    private var lastShotAt = 0L
    private val mainHandler = Handler(android.os.Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("در حال آماده‌سازی جلسه"))
        worker = HandlerThread("FireRobotVision").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        analyzer = FrameAnalyzer().also { it.initialize() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startCapture(intent)
            ACTION_TOGGLE_ANALYSIS -> {
                val next = !analyzing.get()
                analyzing.set(next)
                updateNotification(if (next) "تحلیل فعال است | برای مکث دکمه شناور را بزن" else "تحلیل مکث شده | دریافت تصویر برقرار است")
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        if (projection != null) return
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (data == null) {
            updateNotification("مجوز ضبط صفحه دریافت نشد")
            stopSelf()
            return
        }

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        densityDpi = metrics.densityDpi
        statusBarPx = systemDimension("status_bar_height")
        navigationBarPx = systemDimension("navigation_bar_height")

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, workerHandler)

        // Single capture surface, reduced resolution and an 8 FPS analysis ceiling.
        val scale = minOf(1.0, 800.0 / screenHeight.toDouble())
        val captureWidth = (screenWidth * scale).toInt().coerceAtLeast(1)
        val captureHeight = (screenHeight * scale).toInt().coerceAtLeast(1)
        reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        reader?.setOnImageAvailableListener({ imageReader ->
            val image = imageReader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrameAt < 125L) return@setOnImageAvailableListener
                lastFrameAt = now
                frameCount++
                if (analyzing.get()) {
                    val fullBitmap = imageToBitmap(image)
                    if (fullBitmap != null) {
                        val gameBitmap = cropSystemBars(fullBitmap)
                        val result = analyzer?.analyze(gameBitmap)
                        val message = result?.let { vision ->
                            if (vision.targetFound) {
                                targetMissingFrames = 0
                                val prefs = getSharedPreferences("firerobot_settings", MODE_PRIVATE)
                                val autoEnabled = prefs.getBoolean("auto_fire_enabled", true)
                                val nowShot = System.currentTimeMillis()
                                val canAttempt = autoEnabled && vision.targetStable && !shotSentForCurrentTarget &&
                                    !gestureInFlight && gestureAttempts < 2 && nowShot - lastShotAt >= 1200L &&
                                    RobotAccessibilityService.isEnabled(this)
                                if (canAttempt) {
                                    val scaleX = screenWidth.toFloat() / vision.frameWidth.coerceAtLeast(1)
                                    val scaleY = screenHeight.toFloat() / fullBitmap.height.coerceAtLeast(1)
                                    val topOffset = statusBarPx * scaleY
                                    val endX = (vision.targetX * scaleX).coerceIn(1f, screenWidth - 1f)
                                    val endY = (vision.targetY * scaleY + topOffset).coerceIn(1f, screenHeight - 1f)
                                    // Calibrated estimate from the supplied mobile nozzle coordinates; still needs device testing.
                                    val startX = screenWidth * 0.204f
                                    val startY = screenHeight * 0.90f
                                    gestureAttempts++
                                    gestureInFlight = true
                                    lastShotAt = nowShot
                                    mainHandler.post {
                                        val accepted = RobotAccessibilityService.dragAndRelease(startX, startY, endX, endY, 340L) { completed ->
                                            workerHandler?.post {
                                                gestureInFlight = false
                                                if (completed) {
                                                    // Android confirms the gesture ended, NOT that the game target was hit.
                                                    shotSentForCurrentTarget = true
                                                }
                                            }
                                        }
                                        if (!accepted) {
                                            workerHandler?.post { gestureInFlight = false }
                                        }
                                    }
                                }
                            } else {
                                targetMissingFrames++
                                if (targetMissingFrames >= 8) {
                                    shotSentForCurrentTarget = false
                                    gestureInFlight = false
                                    gestureAttempts = 0
                                }
                            }
                            val autoEnabled = getSharedPreferences("firerobot_settings", MODE_PRIVATE).getBoolean("auto_fire_enabled", true)
                            val targetName = when (vision.targetKind) {
                                "fire" -> "آتش"
                                "orange_cat" -> "گربه نارنجی"
                                "gray_cat" -> "گربه خاکستری"
                                else -> "هدف"
                            }
                            val state = when {
                                !autoEnabled -> "شلیک خودکار خاموش"
                                !RobotAccessibilityService.isEnabled(this) -> "Accessibility فعال نیست"
                                gestureInFlight -> "حرکت لمسی در حال اجرا"
                                shotSentForCurrentTarget -> "حرکت انجام شد؛ برخورد هنوز تأیید نشده"
                                vision.targetStable && gestureAttempts >= 2 -> "حرکت ناموفق؛ سقف تلاش این هدف"
                                vision.targetStable -> "هدف پایدار؛ آماده ارسال حرکت"
                                else -> vision.status
                            }
                            "تحلیل | فریم $frameCount | آتش ${vision.fireCandidates} | گربه نارنجی ${vision.orangeCandidates} | خاکستری ${vision.grayCandidates} | هشدار ${vision.warningCandidates} | $targetName | $state"
                        } ?: "تحلیل‌گر آماده نیست"
                        if (gameBitmap !== fullBitmap) gameBitmap.recycle()
                        fullBitmap.recycle()
                        if (now - lastNotificationAt >= 1000L) {
                            lastNotificationAt = now
                            updateNotification(message)
                        }
                    }
                } else if (frameCount % 24L == 0L) {
                    updateNotification("آماده | دریافت تصویر فعال | دکمه شناور برای تحلیل")
                }
            } catch (_: Exception) {
                updateNotification("خطا در خواندن فریم؛ جلسه همچنان فعال است")
            } finally {
                image.close()
            }
        }, workerHandler)

        virtualDisplay = projection?.createVirtualDisplay(
            "FireRobotCaptureV040", captureWidth, captureHeight, densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface, null, workerHandler
        )
        updateNotification("جلسه آماده است | نوارهای بالا و پایین از تحلیل کنار گذاشته می‌شوند")
    }

    private fun cropSystemBars(source: Bitmap): Bitmap {
        val scaleY = source.height.toDouble() / screenHeight.coerceAtLeast(1).toDouble()
        val top = (statusBarPx * scaleY).toInt().coerceIn(0, source.height / 4)
        val bottom = (navigationBarPx * scaleY).toInt().coerceIn(0, source.height / 4)
        val height = (source.height - top - bottom).coerceAtLeast(1)
        if (top == 0 && bottom == 0) return source
        return Bitmap.createBitmap(source, 0, top, source.width, height)
    }

    private fun systemDimension(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer: ByteBuffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val result = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return result
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "FireRobot session", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(message: String): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("FireRobot 0.4.0")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()

    private fun updateNotification(message: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onDestroy() {
        analyzing.set(false)
        mainHandler.removeCallbacksAndMessages(null)
        virtualDisplay?.release(); virtualDisplay = null
        reader?.setOnImageAvailableListener(null, null)
        reader?.close(); reader = null
        val oldProjection = projection
        projection = null
        oldProjection?.stop()
        worker?.quitSafely(); worker = null
        workerHandler = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
