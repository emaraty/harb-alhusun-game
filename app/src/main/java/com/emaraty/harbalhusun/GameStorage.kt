package com.emaraty.harbalhusun

import android.content.Context

class GameStorage(context: Context) {
    private val prefs = context.getSharedPreferences("harb_alhusun_save_v1", Context.MODE_PRIVATE)

    var isArabic: Boolean
        get() = prefs.getBoolean("is_arabic", true)
        set(value) {
            prefs.edit().putBoolean("is_arabic", value).apply()
            Strings.isArabic = value
        }

    var soundEnabled: Boolean
        get() = prefs.getBoolean("sound_enabled", true)
        set(value) = prefs.edit().putBoolean("sound_enabled", value).apply()

    var vibrationEnabled: Boolean
        get() = prefs.getBoolean("vibration_enabled", true)
        set(value) = prefs.edit().putBoolean("vibration_enabled", value).apply()

    var gold: Int
        get() = prefs.getInt("gold", 260)
        set(value) = prefs.edit().putInt("gold", value.coerceAtLeast(0)).apply()

    var trophies: Int
        get() = prefs.getInt("trophies", 0)
        set(value) = prefs.edit().putInt("trophies", value.coerceAtLeast(0)).apply()

    var unlockedStage: Int
        get() = prefs.getInt("unlocked_stage", 1).coerceIn(1, 10)
        set(value) = prefs.edit().putInt("unlocked_stage", value.coerceIn(1, 10)).apply()

    var currentStage: Int
        get() = prefs.getInt("current_stage", 1).coerceIn(1, unlockedStage)
        set(value) = prefs.edit().putInt("current_stage", value.coerceIn(1, 10)).apply()

    var castleBlueprint: Int
        get() = prefs.getInt("castle_blueprint", 0).coerceIn(0, 2)
        set(value) = prefs.edit().putInt("castle_blueprint", value.coerceIn(0, 2)).apply()

    var wallTier: Int
        get() = prefs.getInt("wall_tier", 0).coerceIn(0, 2)
        set(value) = prefs.edit().putInt("wall_tier", value.coerceIn(0, 2)).apply()

    var wins: Int
        get() = prefs.getInt("wins", 0)
        set(value) = prefs.edit().putInt("wins", value).apply()

    fun getHeroLevel(type: HeroType): Int =
        prefs.getInt("hero_lvl_${type.id}", 1).coerceIn(1, 5)

    fun setHeroLevel(type: HeroType, level: Int) {
        prefs.edit().putInt("hero_lvl_${type.id}", level.coerceIn(1, 5)).apply()
    }

    fun getHeroUpgradeCost(type: HeroType): Int {
        val lvl = getHeroLevel(type)
        return 110 * lvl + (lvl - 1) * 65
    }

    fun getWallUpgradeCost(): Int = when (wallTier) {
        0 -> 220
        1 -> 480
        else -> 0
    }

    fun getSelectedSquad(): List<HeroType> {
        val raw = prefs.getString("squad_ids", "0,1,2") ?: "0,1,2"
        val list = raw.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .distinct()
            .map { HeroType.fromId(it) }
            .take(3)
        return if (list.size == 3) list else listOf(HeroType.BOMBER, HeroType.SNIPER, HeroType.TRIFIRE)
    }

    fun setSelectedSquad(squad: List<HeroType>) {
        val clean = squad.distinct().take(3)
        if (clean.size == 3) {
            prefs.edit().putString("squad_ids", clean.joinToString(",") { it.id.toString() }).apply()
        }
    }

    fun resetAllProgress() {
        val lang = isArabic
        val snd = soundEnabled
        val vib = vibrationEnabled
        prefs.edit().clear().apply()
        isArabic = lang
        soundEnabled = snd
        vibrationEnabled = vib
    }
}
