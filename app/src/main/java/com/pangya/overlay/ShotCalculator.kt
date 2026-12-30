package com.pangya.overlay

import android.graphics.PointF
import kotlin.math.*

data class ShotResult(
    val hitYd: Float,
    val powerPct: Float,
    val lateralYd: Float,
    val aimAngleDeg: Float,
    val aimSideText: String,
    val ballX: Float,
    val ballY: Float,
    val pinX: Float,
    val pinY: Float,
    val landX: Float,
    val landY: Float,
    val aimEndX: Float,
    val aimEndY: Float,
    val arc: List<PointF>
)

object ShotCalculator {
    fun compute(): ShotResult? {
        val s = GameState
        if (!s.hasData()) return null

        // 1. Elevation: ค่าติดลบ (-m) ต้องยิงไกลขึ้นตามสูตร Pangya
        val elevYd = -s.elevationM * 1.0936f * s.elevationFactor

        // 2. Wind components (0=ต้าน, 90=ขวา, 180=ตาม, 270=ซ้าย)
        val rad = Math.toRadians(s.windAngleDeg.toDouble())
        val headYd = (s.windSpeed * cos(rad) * s.windFactorHead).toFloat()
        val crossYd = (s.windSpeed * sin(rad) * s.windFactorCross).toFloat()

        // 3. Spin / Curve adjustments
        val spinAdjYd = -s.spin * 0.8f
        val curveAdjYd = -s.curve * 0.9f

        // 4. ShotType & PowerShot
        val shotFactor = s.shotType.distanceFactor
        val sideFactor = s.shotType.sideWindFactor
        val psBonus = when (s.powerShotMode) {
            1 -> 10f
            2 -> 20f
            3 -> 15f
            else -> 0f
        }
        val maxRange = (s.clubDef.baseRange * shotFactor + psBonus).coerceAtLeast(1f)

        val rawHit = (s.targetDistanceYd + elevYd + headYd + spinAdjYd + s.rollCompYd)
            .coerceAtLeast(1f)
        val hitYd = rawHit
        val power = (hitYd / maxRange * 100f).coerceIn(0f, 130f)

        // 5. Aim offset (ลมข้าง + curve)
        val totalSideYd = crossYd * sideFactor + curveAdjYd
        val aimDeg = Math.toDegrees(atan2(totalSideYd.toDouble(), s.targetDistanceYd.toDouble())).toFloat()
        val sideText = if (totalSideYd >= 0f) "ขวา" else "ซ้าย"

        // 6. Pixel mapping
        val w = s.screenW.toFloat()
        val h = s.screenH.toFloat()
        val bx = if (s.autoPos || s.ballX < 0f) w * 0.5f else s.ballX
        val by = if (s.autoPos || s.ballY < 0f) h * 0.78f else s.ballY
        val px = if (s.autoPos || s.pinX < 0f) w * 0.5f else s.pinX
        val py = if (s.autoPos || s.pinY < 0f) h * 0.18f else s.pinY

        val dx = (px - bx).toDouble()
        val dy = (py - by).toDouble()
        val pinPx = hypot(dx, dy).coerceAtLeast(1.0)
        val yaw = atan2(dy, dx)
        val aimAngleRad = yaw - Math.toRadians(aimDeg.toDouble())

        val landX = (bx + cos(aimAngleRad) * pinPx).toFloat()
        val landY = (by + sin(aimAngleRad) * pinPx).toFloat()
        val aimEndX = (bx + cos(aimAngleRad) * pinPx * 1.15).toFloat()
        val aimEndY = (by + sin(aimAngleRad) * pinPx * 1.15).toFloat()

        val arc = ArrayList<PointF>(25)
        for (i in 0..24) {
            val t = i / 24f
            val x = bx + (landX - bx) * t
            val baseY = by + (landY - by) * t
            val lift = sin(t * Math.PI).toFloat() * 55f
            arc.add(PointF(x, baseY - lift))
        }

        return ShotResult(
            hitYd = hitYd,
            powerPct = power,
            lateralYd = totalSideYd,
            aimAngleDeg = aimDeg,
            aimSideText = sideText,
            ballX = bx, ballY = by,
            pinX = px, pinY = py,
            landX = landX, landY = landY,
            aimEndX = aimEndX, aimEndY = aimEndY,
            arc = arc
        )
    }
}