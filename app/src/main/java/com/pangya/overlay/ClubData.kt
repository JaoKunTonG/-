package com.pangya.overlay

data class ClubDef(
    val name: String,
    val ratioToDrive: Float, // 1W = 1.0 (287y)
    val cValue: Float
) {
    val baseRange: Float
        get() = CharacterConfig.normalDrive() * ratioToDrive
}

enum class ShotType(val label: String, val distanceFactor: Float, val sideWindFactor: Float) {
    DUNK("Dunk", 1.00f, 1.00f),
    TOMAHAWK("Tomahawk", 0.96f, 0.85f),
    SPIKE("Spike", 0.92f, 0.70f),
    COBRA("Cobra", 0.95f, 0.50f),
    NORMAL("Normal", 1.00f, 1.00f)
}

object ClubData {
    val clubs = listOf(
        ClubDef("1W", 1.00f, 1.20f),
        ClubDef("2W", 0.94f, 1.10f),
        ClubDef("3W", 0.88f, 1.00f),
        ClubDef("2I", 0.64f, 0.80f), // 287 * 0.64 ≈ 183.7y
        ClubDef("3I", 0.59f, 0.75f),
        ClubDef("4I", 0.54f, 0.70f),
        ClubDef("5I", 0.49f, 0.65f),
        ClubDef("6I", 0.44f, 0.60f),
        ClubDef("7I", 0.40f, 0.55f),
        ClubDef("8I", 0.36f, 0.50f),
        ClubDef("9I", 0.32f, 0.45f),
        ClubDef("PW", 0.28f, 0.40f),
        ClubDef("SW", 0.24f, 0.35f)
    )

    fun find(name: String): ClubDef? =
        clubs.find { it.name.equals(name, ignoreCase = true) }

    fun next(current: ClubDef): ClubDef {
        val idx = clubs.indexOf(current)
        return clubs[(idx + 1) % clubs.size]
    }
}