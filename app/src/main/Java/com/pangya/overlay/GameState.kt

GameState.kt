package com.pangya.overlay

object GameState {
    @Volatile var screenW: Int = 1080
    @Volatile var screenH: Int = 2400

    @Volatile var targetDistanceYd: Float = 171.85f
    @Volatile var elevationM: Float = -2.80f
    @Volatile var clubName: String = "2I"
    @Volatile var clubMaxYd: Float = 183f

    @Volatile var windSpeed: Float = 2f
    @Volatile var windAngleDeg: Float = 0f

    @Volatile var windFactorHead: Float = 1.00f
    @Volatile var windFactorCross: Float = 0.65f
    @Volatile var elevationFactor: Float = 1.00f

    @Volatile var ballX: Float = -1f
    @Volatile var ballY: Float = -1f
    @Volatile var pinX: Float = -1f
    @Volatile var pinY: Float = -1f
    @Volatile var autoPos: Boolean = true

    @Volatile var lastOcrText: String = ""

    fun hasData(): Boolean = targetDistanceYd > 5f && clubMaxYd > 5f
}