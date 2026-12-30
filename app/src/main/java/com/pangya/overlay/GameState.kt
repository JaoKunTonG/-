package com.pangya.overlay

object GameState {
    var screenW: Int = 1080
    var screenH: Int = 2400

    var targetDistanceYd: Float = 171.85f
    var elevationM: Float = -2.80f
    var clubName: String = "2I"
    var clubMaxYd: Float = 183f

    var windSpeed: Float = 2f
    var windAngleDeg: Float = 0f

    var windFactorHead: Float = 1.00f
    var windFactorCross: Float = 0.65f
    var elevationFactor: Float = 1.00f

    var ballX: Float = -1f
    var ballY: Float = -1f
    var pinX: Float = -1f
    var pinY: Float = -1f
    var autoPos: Boolean = true

    var lastOcrText: String = ""

    fun hasData(): Boolean = targetDistanceYd > 5f && clubMaxYd > 5f
}