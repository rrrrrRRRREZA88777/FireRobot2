package com.firerobot.android

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.ln

/** Multi-class color + geometry detector. It is still a heuristic, not a trained classifier. */
class FrameAnalyzer {
    private var ready = false
    private var previous: Candidate? = null
    private var stableFrames = 0

    fun initialize(): Boolean {
        ready = try { OpenCVLoader.initLocal() } catch (_: Throwable) { false }
        return ready
    }

    fun analyze(bitmap: Bitmap): VisionResult {
        if (!ready) return VisionResult(bitmap.width, bitmap.height, 0, 0, 0, 0, false, false, "", -1, -1, "OpenCV در دسترس نیست")

        val rgba = Mat(); val rgb = Mat(); val hsv = Mat()
        val fireMask = Mat(); val orangeMask = Mat(); val grayMask = Mat(); val warningMask = Mat()
        val fireClean = Mat(); val orangeClean = Mat(); val grayClean = Mat()
        val hierarchy = Mat()
        val openKernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(3.0, 3.0))
        val closeKernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(5.0, 5.0))

        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)

            // OpenCV hue is 0..179. Fire (~33 degrees) and orange cat (~42 degrees)
            // intentionally use separate hue bands to reduce class confusion.
            Core.inRange(hsv, Scalar(12.0, 145.0, 145.0), Scalar(18.5, 255.0, 255.0), fireMask)
            Core.inRange(hsv, Scalar(20.0, 115.0, 115.0), Scalar(30.0, 255.0, 255.0), orangeMask)
            // Gray-cat color is inherently ambiguous; geometry and temporal tracking are essential.
            Core.inRange(hsv, Scalar(0.0, 0.0, 78.0), Scalar(179.0, 62.0, 188.0), grayMask)
            Core.inRange(hsv, Scalar(24.0, 150.0, 165.0), Scalar(33.0, 255.0, 255.0), warningMask)

            cleanMask(fireMask, fireClean, openKernel, closeKernel)
            cleanMask(orangeMask, orangeClean, openKernel, closeKernel)
            cleanMask(grayMask, grayClean, openKernel, closeKernel)

            val fires = findCandidates(fireClean, "fire", bitmap.width, bitmap.height)
            val orangeCats = findCandidates(orangeClean, "orange_cat", bitmap.width, bitmap.height)
            val grayCats = findCandidates(grayClean, "gray_cat", bitmap.width, bitmap.height)
            val candidates = fires + orangeCats + grayCats

            val chosen = chooseCandidate(candidates, previous)
            if (chosen == null) {
                previous = null
                stableFrames = 0
            } else {
                val old = previous
                val same = old != null && old.kind == chosen.kind &&
                    abs(old.x - chosen.x) <= maxOf(24, bitmap.width / 12) &&
                    abs(old.y - chosen.y) <= maxOf(34, bitmap.height / 18)
                stableFrames = if (same) stableFrames + 1 else 1
                previous = chosen
            }

            val stable = chosen != null && stableFrames >= 3
            val kindLabel = when (chosen?.kind) {
                "fire" -> "آتش"
                "orange_cat" -> "گربه نارنجی"
                "gray_cat" -> "گربه خاکستری"
                else -> ""
            }
            val status = when {
                chosen == null -> "هدف قابل‌قبول پیدا نشد"
                stable -> "هدف پایدار: $kindLabel"
                else -> "هدف احتمالی $kindLabel؛ در انتظار تأیید"
            }

            return VisionResult(
                bitmap.width, bitmap.height,
                fires.size, orangeCats.size, grayCats.size, countWarningContours(warningMask, hierarchy),
                chosen != null, stable, chosen?.kind ?: "", chosen?.x ?: -1, chosen?.y ?: -1, status
            )
        } catch (e: Exception) {
            previous = null
            stableFrames = 0
            return VisionResult(bitmap.width, bitmap.height, 0, 0, 0, 0, false, false, "", -1, -1, "خطای تحلیل: ${e.message}")
        } finally {
            rgba.release(); rgb.release(); hsv.release()
            fireMask.release(); orangeMask.release(); grayMask.release(); warningMask.release()
            fireClean.release(); orangeClean.release(); grayClean.release()
            hierarchy.release(); openKernel.release(); closeKernel.release()
        }
    }

    private fun cleanMask(source: Mat, destination: Mat, openKernel: Mat, closeKernel: Mat) {
        Imgproc.morphologyEx(source, destination, Imgproc.MORPH_OPEN, openKernel)
        Imgproc.morphologyEx(destination, destination, Imgproc.MORPH_CLOSE, closeKernel)
    }

    private fun findCandidates(mask: Mat, kind: String, frameWidth: Int, frameHeight: Int): List<Candidate> {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val found = ArrayList<Candidate>()
        try {
            for (contour in contours) {
                val area = Imgproc.contourArea(contour)
                val rect: Rect = Imgproc.boundingRect(contour)
                val curve = MatOfPoint2f(*contour.toArray())
                val polygon = MatOfPoint2f()
                val perimeter = Imgproc.arcLength(curve, true)
                Imgproc.approxPolyDP(curve, polygon, perimeter * 0.035, true)
                val vertices = polygon.total().toInt()
                curve.release(); polygon.release()
                val w = rect.width.toDouble(); val h = rect.height.toDouble()
                if (w <= 0.0 || h <= 0.0) continue
                val ratio = w / h
                val extent = area / (w * h)
                val cx = rect.x + rect.width / 2
                val cy = rect.y + rect.height / 2
                val inPlayArea = cx > frameWidth * 0.025 && cx < frameWidth * 0.975 &&
                    cy > frameHeight * 0.07 && cy < frameHeight * 0.83

                val plausible = when (kind) {
                    "fire" -> area in 28.0..3800.0 && w >= 4 && h >= 5 &&
                        w <= frameWidth * 0.30 && h <= frameHeight * 0.27 && ratio in 0.25..2.0 && extent in 0.10..0.94
                    "orange_cat" -> area in 42.0..2600.0 && w >= 8 && h >= 8 &&
                        w <= frameWidth * 0.27 && h <= frameHeight * 0.20 && ratio in 0.42..1.95 && extent in 0.16..0.86 && vertices in 5..28
                    else -> area in 55.0..2600.0 && w >= 9 && h >= 9 &&
                        w <= frameWidth * 0.27 && h <= frameHeight * 0.20 && ratio in 0.42..1.85 && extent in 0.18..0.82 && vertices in 5..28
                }
                if (plausible && inPlayArea) {
                    val shapeScore = (1.0 - (abs(ln(ratio)) / 1.8)).coerceIn(0.0, 1.0)
                    val fillScore = (1.0 - abs(extent - 0.48) / 0.55).coerceIn(0.0, 1.0)
                    val sizeScore = (1.0 - abs(ln((area + 1.0) / 380.0)) / 4.5).coerceIn(0.0, 1.0)
                    val classBias = if (kind == "fire") 0.04 else 0.0
                    found.add(Candidate(kind, cx, cy, rect, area, shapeScore * 0.42 + fillScore * 0.38 + sizeScore * 0.20 + classBias))
                }
            }
        } finally {
            contours.forEach { it.release() }
            hierarchy.release()
        }
        return found
    }

    private fun chooseCandidate(candidates: List<Candidate>, old: Candidate?): Candidate? {
        if (candidates.isEmpty()) return null
        if (old != null) {
            val nearby = candidates.filter { it.kind == old.kind &&
                abs(it.x - old.x) <= maxOf(24, old.rect.width * 2) &&
                abs(it.y - old.y) <= maxOf(34, old.rect.height * 2) }
            if (nearby.isNotEmpty()) return nearby.maxByOrNull { it.score }
        }
        return candidates.maxByOrNull { it.score }
    }

    private fun countWarningContours(mask: Mat, hierarchy: Mat): Int {
        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        var count = 0
        try {
            for (c in contours) {
                val area = Imgproc.contourArea(c)
                val r = Imgproc.boundingRect(c)
                val ratio = r.width.toDouble() / r.height.coerceAtLeast(1)
                if (area in 18.0..2200.0 && r.width >= 5 && r.height >= 5 && ratio in 0.55..1.8) count++
            }
        } finally { contours.forEach { it.release() } }
        return count
    }

    private data class Candidate(val kind: String, val x: Int, val y: Int, val rect: Rect, val area: Double, val score: Double)
}

data class VisionResult(
    val frameWidth: Int,
    val frameHeight: Int,
    val fireCandidates: Int,
    val orangeCandidates: Int,
    val grayCandidates: Int,
    val warningCandidates: Int,
    val targetFound: Boolean,
    val targetStable: Boolean,
    val targetKind: String,
    val targetX: Int,
    val targetY: Int,
    val status: String
)
