package com.pangya.overlay

import android.graphics.PointF
import kotlin.math.*

data class ShotResult(
    val hitYd: Float,
    val powerPct: Float,
    val aimOffsetYd: Float,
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

        val elevYd = s.elevationM * 1.0936f * s.elevationFactor
        val rad = Math.toRadians(s.windAngleDeg.toDouble())
        val headYd = (s.windSpeed * cos(rad) * s.windFactorHead).toFloat()
        val crossYd = (s.windSpeed * sin(rad) * s.windFactorCross).toFloat()

        val cobraSubtract = s.shotType.rollingSubtractYd
        val sideFactor = s.shotType.sideWindFactor

        val hitYd = (s.targetDistanceYd + elevYd + headYd - cobraSubtract)
            .coerceAtLeast(1f)
        val power = (hitYd / s.clubMaxYd * 100f).coerceIn(0f, 130f)

        // ใช้ PhysicsEngine จำลองเพื่อดู carry จริง (สำหรับ trail)
        val v0 = PhysicsEngine.v0ForDistance(hitYd)
        val sim = PhysicsEngine.simulate(
            v0Yds = v0,
            launchAngleDeg = 45f,
            windSpeedMps = s.windSpeed,
            windAngleDeg = s.windAngleDeg,
            elevationYd = elevYd,
            groundPercent = s.groundPercent,
            spin = s.spin,
            curve = s.curve,
            slope = s.slope
        )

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

        val aimOff = crossYd * sideFactor
        val offAngle = atan2(aimOff.toDouble(), s.targetDistanceYd.toDouble())
        val aimAngle = yaw - offAngle

        val landX = (bx + cos(aimAngle) * pinPx).toFloat()
        val landY = (by + sin(aimAngle) * pinPx).toFloat()
        val aimEndX = (bx + cos(aimAngle) * pinPx * 1.15).toFloat()
        val aimEndY = (by + sin(aimAngle) * pinPx * 1.15).toFloat()

        val arc = ArrayList<PointF>(25)
        for (i in 0..24) {
            val t = i / 24f
            val x = bx + (landX - bx) * t
            val baseY = by + (landY - by) * t
            val lift = sin(t * Math.PI).toFloat() * 55f
            arc.add(PointF(x, baseY - lift))
        }

        return ShotResult(hitYd, power, aimOff, bx, by, px, py, landX, landY, aimEndX, aimEndY, arc)
    }
}