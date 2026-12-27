package com.emaraty.harbalhusun

import kotlin.random.Random

object StageCatalog {
    const val WORLD_W = 1600f
    const val WORLD_H = 900f
    const val GROUND_Y = 775f
    const val DECK_Y = 690f

    const val BLOCK_W = 82f
    const val BLOCK_H = 76f
    const val COLS = 4

    const val PLAYER_BASE_X = 96f
    const val ENEMY_BASE_X = 1176f

    private val themesCycle = arrayOf(
        ArenaTheme.SUNSET_OASIS,
        ArenaTheme.COASTAL_FORT,
        ArenaTheme.GOLDEN_NOON,
        ArenaTheme.RED_SANDSTORM,
        ArenaTheme.ARABIAN_NIGHT
    )

    private val weatherCycle = arrayOf(
        WeatherEffect.GOLDEN_DUST,
        WeatherEffect.DESERT_RAIN,
        WeatherEffect.SANDSTORM,
        WeatherEffect.VOLCANIC_EMBERS,
        WeatherEffect.FIREFLIES
    )

    /**
     * Generates deterministic campaign definition for any Level (1..50) and Match (1..5).
     * Every Level 1..50 has its OWN unique visual atmosphere (5 painted worlds x 10 moods/weathers)
     * AND its OWN unique War Music track (trackId = level).
     * Match 5 of every Level is the Level Boss Battle!
     */
    fun getBattle(levelInput: Int, matchInput: Int): StageDef {
        val level = levelInput.coerceIn(1, GameStorage.TOTAL_LEVELS)
        val match = matchInput.coerceIn(1, GameStorage.MATCHES_PER_LEVEL)
        val isBoss = (match == 5)

        val levelIdx = level - 1
        // 5 distinct painted worlds x 10 distinct atmospheric moods = 50 unique visual arenas!
        val theme = themesCycle[levelIdx % themesCycle.size]
        val moodIndex = (levelIdx / themesCycle.size).coerceIn(0, 9)
        val mirrorBg = (moodIndex % 2 == 1)

        // Choose thematic weather that varies across levels
        val weather = when (theme) {
            ArenaTheme.ARABIAN_NIGHT -> if (moodIndex % 2 == 0) WeatherEffect.FIREFLIES else WeatherEffect.DESERT_RAIN
            ArenaTheme.RED_SANDSTORM -> if (moodIndex % 2 == 0) WeatherEffect.SANDSTORM else WeatherEffect.VOLCANIC_EMBERS
            ArenaTheme.COASTAL_FORT -> if (moodIndex % 3 == 0) WeatherEffect.DESERT_RAIN else WeatherEffect.GOLDEN_DUST
            else -> weatherCycle[(levelIdx + moodIndex) % weatherCycle.size]
        }

        val rng = Random(level * 1009 + match * 97)

        // Smooth progressive difficulty across 50 levels x 5 matches
        val progress = ((level - 1) * 5 + (match - 1)) / 249f // 0.0 .. 1.0

        val windMag = if (level == 1 && match <= 2) {
            0f
        } else {
            (16f + progress * 104f) * (if (rng.nextBoolean()) 1f else -1f)
        }

        val enemyBlueprint = (level + match) % 3

        val enemyWallTier = when {
            level <= 4 && !isBoss -> 0
            level <= 14 -> if (isBoss || match >= 4) 1 else 0
            level <= 26 -> if (isBoss) 2 else 1
            else -> 2
        }

        val baseEnemyLvl = (1 + (level - 1) * 14 / 49).coerceIn(1, 15)
        val enemyHeroLevel = (baseEnemyLvl + if (isBoss) 1 else 0).coerceIn(1, 16)

        val pool = when {
            level <= 2 -> listOf(HeroType.BOMBER, HeroType.SNIPER)
            level <= 5 -> listOf(HeroType.BOMBER, HeroType.SNIPER, HeroType.TRIFIRE)
            level <= 8 -> listOf(HeroType.BOMBER, HeroType.SNIPER, HeroType.TRIFIRE, HeroType.CRUSHER)
            else -> HeroType.values().toList()
        }
        val squad = List(3) { slot ->
            if (isBoss && slot == 1 && level >= 4) HeroType.HEALER
            else pool[rng.nextInt(pool.size)]
        }

        val aiAccuracy = (0.54f + progress * 0.41f + if (isBoss) 0.04f else 0f).coerceIn(0.54f, 0.96f)
        val rewardGold = (115 + level * 16 + match * 12 + if (isBoss) 95 else 0)
        val rewardTrophies = 15 + (level / 3) + if (isBoss) 20 else 0
        val levelClearBonus = if (isBoss) 180 + level * 24 else 0

        return StageDef(
            level = level,
            match = match,
            theme = theme,
            moodIndex = moodIndex,
            mirrorBg = mirrorBg,
            weather = weather,
            musicTrackId = level,
            wind = windMag,
            enemyBlueprint = enemyBlueprint,
            enemyWallTier = enemyWallTier,
            enemyHeroLevel = enemyHeroLevel,
            enemySquad = squad,
            aiAccuracy = aiAccuracy,
            rewardGold = rewardGold,
            rewardTrophies = rewardTrophies,
            levelClearBonusGold = levelClearBonus
        )
    }

    private fun blueprintHeights(blueprint: Int): IntArray = when (blueprint) {
        1 -> intArrayOf(3, 2, 2, 3)
        2 -> intArrayOf(2, 2, 2, 2)
        else -> intArrayOf(3, 2, 2, 2)
    }

    fun buildCastle(
        isPlayer: Boolean,
        blueprint: Int,
        wallTier: Int,
        squad: List<HeroType>,
        heroLevelProvider: (HeroType) -> Int,
        idStart: Int,
        bossHpMul: Float = 1f
    ): Pair<MutableList<CastleBlock>, MutableList<HeroUnit>> {
        val blocks = mutableListOf<CastleBlock>()
        val heroes = mutableListOf<HeroUnit>()
        val heights = blueprintHeights(blueprint)
        val baseX = if (isPlayer) PLAYER_BASE_X else ENEMY_BASE_X
        val baseMat = BlockMaterial.fromTier(wallTier)

        var nextId = idStart

        for (localCol in 0 until COLS) {
            val worldCol = if (isPlayer) localCol else (COLS - 1 - localCol)
            val colX = baseX + worldCol * BLOCK_W
            val colHeight = heights[localCol]

            for (row in 0 until colHeight) {
                val y = DECK_Y - (row + 1) * BLOCK_H
                val hpBonus = when {
                    blueprint == 2 && row == 0 -> 1.25f
                    localCol == 3 && row == 0 -> 1.15f
                    else -> 1.0f
                }
                val mat = if (localCol == 3 && row == 0 && wallTier < 2 && blueprint == 2) {
                    BlockMaterial.fromTier(wallTier + 1)
                } else {
                    baseMat
                }
                val maxHp = mat.baseHp * hpBonus * bossHpMul
                val isDome = (localCol == 3 && row == colHeight - 1)
                blocks.add(
                    CastleBlock(
                        id = nextId++,
                        isPlayer = isPlayer,
                        col = worldCol,
                        row = row,
                        x = colX,
                        y = y,
                        w = BLOCK_W,
                        h = BLOCK_H,
                        material = mat,
                        maxHp = maxHp,
                        hp = maxHp,
                        isRoofDome = isDome
                    )
                )
            }
        }

        val safeSquad = if (squad.size >= 3) squad.take(3) else listOf(HeroType.BOMBER, HeroType.SNIPER, HeroType.TRIFIRE)
        for (i in 0 until 3) {
            val localCol = i
            val worldCol = if (isPlayer) localCol else (COLS - 1 - localCol)
            val colHeight = heights[localCol]
            val heroType = safeSquad[i]
            val lvl = heroLevelProvider(heroType).coerceIn(1, 16)
            val maxHp = heroType.baseHp * (1f + (lvl - 1) * 0.14f) * bossHpMul
            val hx = baseX + worldCol * BLOCK_W + BLOCK_W * 0.5f
            val hy = DECK_Y - colHeight * BLOCK_H - 38f
            heroes.add(
                HeroUnit(
                    id = nextId++,
                    isPlayer = isPlayer,
                    type = heroType,
                    level = lvl,
                    col = worldCol,
                    x = hx,
                    y = hy,
                    radius = 38f,
                    maxHp = maxHp,
                    hp = maxHp,
                    animPhase = i * 1.4f
                )
            )
        }

        return blocks to heroes
    }
}
