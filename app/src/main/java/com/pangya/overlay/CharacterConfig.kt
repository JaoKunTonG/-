package com.pangya.overlay

import android.content.Context

object CharacterConfig {
    var power: Int = 42
    var ring: Int = 0
    var lolo: Int = 8
    var cardPwr: Int = 3
    var mascot: Int = 0
    var baseDrive: Int = 287

    fun normalDrive(): Int = baseDrive
    fun psDrive(): Int = baseDrive + lolo

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("pangya_char", Context.MODE_PRIVATE)
        power = p.getInt("power", 42)
        ring = p.getInt("ring", 0)
        lolo = p.getInt("lolo", 8)
        cardPwr = p.getInt("cardPwr", 3)
        mascot = p.getInt("mascot", 0)
        baseDrive = p.getInt("baseDrive", 287)
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences("pangya_char", Context.MODE_PRIVATE).edit()
            .putInt("power", power)
            .putInt("ring", ring)
            .putInt("lolo", lolo)
            .putInt("cardPwr", cardPwr)
            .putInt("mascot", mascot)
            .putInt("baseDrive", baseDrive)
            .apply()
    }
}