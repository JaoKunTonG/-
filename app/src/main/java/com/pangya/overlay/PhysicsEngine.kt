package com.pangya.overlay

import kotlin.math.*

object PhysicsEngine {
    private const val DT = 0.02f
    private const val G = 9.8f / 0.9144f // ≈ 10.716 yd/s²
    private const val MPS_TO_YDS = 1.0936f

    data class TrailPoint(val x: Float, val y: Float, val z: Float)

    data class SimResult(
        val carryYd: Float,
        val sideYd: Float,
        val trail: List<TrailPoint>,
        val time: Float
    )

    fun simulate(
        v0Yds: Float,
        launchAngleDeg: Float,
        windSpeedMps: Float,
        windAngleDeg: Float, // 0=headwind, 90=right, 180=tailwind, 270=left
        elevationYd: Float,
        groundPercent: Float = 100f,
        spin: Float = 0f,
        curve: Float = 0f,
        slope: Float = 0f,
        dragCoef: Float = 0.0012f,
        windFactor: Float = 0.55f
    ): SimResult {
        val ang = Math.toRadians(launchAngleDeg.toDouble())
        val speedFactor = sqrt((groundPercent / 100f).coerceIn(0.5f, 1.5f))

        var vx = 0f
        var vy = (v0Yds * sin(ang) * speedFactor).toFloat()
        var vz = (v0Yds * cos(ang) * speedFactor).toFloat()

        var x = 0f; var y = 0f; var z = 0f

        val windYds = windSpeedMps * MPS_TO_YDS
        val wRad = Math.toRadians(windAngleDeg.toDouble())
        val windX = (windYds * sin(wRad) * windFactor).toFloat()
        val windZ = (-windYds * cos(wRad) * windFactor).toFloat()

        // Spin: < 58 yd ใช้ปรับมุมเหิน, >= 58 yd ใช้ลดอัตราหมุน
        val spinEffect = spin / 30f
        val spinLift = if (z < 58f) spinEffect * 0.8f else 0f
        val spinDrag = if (z >= 58f) spinEffect * 0.0005f else 0f

        val curveAccel = curve * 0.04f
        val slopeAccel = slope * 0.00875f * 3.2f * 0.1f

        val trail = ArrayList<TrailPoint>(200)
        trail.add(TrailPoint(0f, 0f, 0f))

        var t = 0f
        while (t < 12f) {
            val speed = sqrt(vx * vx + vy * vy + vz * vz)
            val drag = dragCoef * speed + spinDrag

            val ax = -vx * drag + windX + curveAccel + slopeAccel
            val ay = -vy * drag - G + spinLift
            val az = -vz * drag + windZ

            vx += ax * DT; vy += ay * DT; vz += az * DT
            x += vx * DT;  y += vy * DT;  z += vz * DT
            t += DT

            trail.add(TrailPoint(x, y, z))

            if (y <= elevationYd && vy < 0f) break
        }

        return SimResult(
            carryYd = z,
            sideYd = x,
            trail = trail,
            time = t
        )
    }

    fun v0ForDistance(distYd: Float, angleDeg: Float = 45f): Float {
        val a = Math.toRadians(angleDeg.toDouble())
        val sin2a = sin(2 * a)
        if (sin2a <= 0.01) return 30f
        return sqrt(distYd * G / sin2a).toFloat()
    }
}