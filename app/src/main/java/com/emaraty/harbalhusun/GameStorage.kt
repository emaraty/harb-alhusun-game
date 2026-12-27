package com.emaraty.harbalhusun

import android.content.Context

class GameStorage(context: Context) {
    companion object {
        const val TOTAL_LEVELS = 50
        const val MATCHES_PER_LEVEL = 5
        const val TOTAL_MATCHES = TOTAL_LEVELS * MATCHES_PER_LEVEL // 250
        const val MAX_HERO_LEVEL = 15
    }

    private val prefs = context.getSharedPreferences("harb_alhusun_save_v1", Context.MODE_PRIVATE)

    var isArabic: Boolean
        get() = prefs.getBoolean("is_arabic", true)
        set(value) {
            prefs.edit().putBoolean("is_arabic", value).apply()
            Strings.isArabic = value
        }

    var musicEnabled: Boolean
        get() = prefs.getBoolean("music_enabled", true)
        set(value) = prefs.edit().putBoolean("music_enabled", value).apply()

    var soundEnabled: Boolean
        get() = prefs.getBoolean("sound_enabled", true)
        set(value) = prefs.edit().putBoolean("sound_enabled", value).apply()

    var vibrationEnabled: Boolean
        get() = prefs.getBoolean("vibration_enabled", true)
        set(value) = prefs.edit().putBoolean("vibration_enabled", value).apply()

    var gold: Int
        get() = prefs.getInt("gold", 280)
        set(value) = prefs.edit().putInt("gold", value.coerceAtLeast(0)).apply()

    var trophies: Int
        get() = prefs.getInt("trophies", 0)
        set(value) = prefs.edit().putInt("trophies", value.coerceAtLeast(0)).apply()

    /**
     * Global unlocked match count: 0 means Level 1 Match 1 is unlocked (0 matches beaten),
     * 5 means Level 1 completed (5/5) and Level 2 Match 1 unlocked, up to 250 (all beaten).
     */
    var completedMatchesCount: Int
        get() = prefs.getInt("completed_matches_v4", 0).coerceIn(0, TOTAL_MATCHES)
        set(value) = prefs.edit().putInt("completed_matches_v4", value.coerceIn(0, TOTAL_MATCHES)).apply()

    val unlockedLevel: Int
        get() = ((completedMatchesCount / MATCHES_PER_LEVEL) + 1).coerceIn(1, TOTAL_LEVELS)

    var currentLevel: Int
        get() = prefs.getInt("current_level_v4", unlockedLevel).coerceIn(1, unlockedLevel)
        set(value) = prefs.edit().putInt("current_level_v4", value.coerceIn(1, TOTAL_LEVELS)).apply()

    var currentMatch: Int
        get() {
            val maxM = getMaxUnlockedMatchInLevel(currentLevel)
            return prefs.getInt("current_match_v4", maxM).coerceIn(1, maxM)
        }
        set(value) = prefs.edit().putInt("current_match_v4", value.coerceIn(1, MATCHES_PER_LEVEL)).apply()

    fun getCompletedMatchesInLevel(level: Int): Int {
        val done = completedMatchesCount - (level - 1) * MATCHES_PER_LEVEL
        return done.coerceIn(0, MATCHES_PER_LEVEL)
    }

    fun getMaxUnlockedMatchInLevel(level: Int): Int {
        if (level > unlockedLevel) return 0
        if (level < unlockedLevel) return MATCHES_PER_LEVEL
        return ((completedMatchesCount % MATCHES_PER_LEVEL) + 1).coerceIn(1, MATCHES_PER_LEVEL)
    }

    fun markMatchCompleted(level: Int, match: Int) {
        val nextCount = (level - 1) * MATCHES_PER_LEVEL + match
        if (nextCount > completedMatchesCount) {
            completedMatchesCount = nextCount
        }
    }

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
        prefs.getInt("hero_lvl_${type.id}", 1).coerceIn(1, MAX_HERO_LEVEL)

    fun setHeroLevel(type: HeroType, level: Int) {
        prefs.edit().putInt("hero_lvl_${type.id}", level.coerceIn(1, MAX_HERO_LEVEL)).apply()
    }

    fun getHeroUpgradeCost(type: HeroType): Int {
        val lvl = getHeroLevel(type)
        return 110 * lvl + (lvl - 1) * 70
    }

    fun getWallUpgradeCost(): Int = when (wallTier) {
        0 -> 240
        1 -> 540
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
        val mus = musicEnabled
        val snd = soundEnabled
        val vib = vibrationEnabled
        prefs.edit().clear().apply()
        isArabic = lang
        musicEnabled = mus
        soundEnabled = snd
        vibrationEnabled = vib
    }
}
