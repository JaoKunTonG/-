package com.pangya.overlay

data class ClubDef(
    val name: String,
    val baseRange: Float, // ระยะเต็มไม้ที่ 100% (หลา)
    val cValue: Float
)

enum class ShotType(val label: String, val rollingSubtractYd: Float, val sideWindFactor: Float) {
    NORMAL("Normal", 0f, 1f),
    DUNK("Dunk", 0f, 1f),
    TOMAHAWK("Tomahawk", 0f, 1f),
    SPIKE("Spike", 0f, 1f),
    COBRA("Cobra", 12f, 0.5f)
}

object ClubData {
    // ระยะอ้างอิงจาก SuperSS-Dev (1W = 258 yd ที่ Power 29)
    val clubs = listOf(
        ClubDef("1W", 258f, 1.20f),
        ClubDef("2W", 240f, 1.05f),
        ClubDef("3W", 225f, 0.95f),
        ClubDef("2I", 200f, 0.80f),
        ClubDef("3I", 190f, 0.75f),
        ClubDef("4I", 180f, 0.70f),
        ClubDef("5I", 170f, 0.65f),
        ClubDef("6I", 160f, 0.60f),
        ClubDef("7I", 150f, 0.55f),
        ClubDef("8I", 140f, 0.50f),
        ClubDef("9I", 130f, 0.45f),
        ClubDef("PW", 120f, 0.40f),
        ClubDef("SW", 100f, 0.35f)
    )

    fun find(name: String): ClubDef? =
        clubs.find { it.name.equals(name, ignoreCase = true) }

    fun next(current: ClubDef): ClubDef {
        val idx = clubs.indexOf(current)
        return clubs[(idx + 1) % clubs.size]
    }
}