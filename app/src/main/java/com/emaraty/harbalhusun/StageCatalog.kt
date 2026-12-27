package com.emaraty.harbalhusun

object StageCatalog {
    const val WORLD_W = 1600f
    const val WORLD_H = 900f
    const val GROUND_Y = 775f
    const val DECK_Y = 690f

    const val BLOCK_W = 82f
    const val BLOCK_H = 76f
    const val COLS = 4

    const val PLAYER_BASE_X = 96f
    const val ENEMY_BASE_X = 1176f // 1176 + 4*82 = 1504

    val stages: List<StageDef> = listOf(
        StageDef(
            number = 1,
            theme = ArenaTheme.SUNSET_OASIS,
            wind = 0f,
            enemyBlueprint = 0,
            enemyWallTier = 0,
            enemyHeroLevel = 1,
            enemySquad = listOf(HeroType.BOMBER, HeroType.SNIPER, HeroType.BOMBER),
            aiAccuracy = 0.56f,
            rewardGold = 150,
            rewardTrophies = 20
        ),
        StageDef(
            number = 2,
            theme = ArenaTheme.GOLDEN_NOON,
            wind = 18f,
            enemyBlueprint = 2,
            enemyWallTier = 0,
            enemyHeroLevel = 1,
            enemySquad = listOf(HeroType.BOMBER, HeroType.TRIFIRE, HeroType.SNIPER),
            aiAccuracy = 0.62f,
            rewardGold = 180,
            rewardTrophies = 25
        ),
        StageDef(
            number = 3,
            theme = ArenaTheme.SUNSET_OASIS,
            wind = -30f,
            enemyBlueprint = 1,
            enemyWallTier = 0,
            enemyHeroLevel = 2,
            enemySquad = listOf(HeroType.SNIPER, HeroType.CRUSHER, HeroType.BOMBER),
            aiAccuracy = 0.66f,
            rewardGold = 210,
            rewardTrophies = 30
        ),
        StageDef(
            number = 4,
            theme = ArenaTheme.ARABIAN_NIGHT,
            wind = 40f,
            enemyBlueprint = 0,
            enemyWallTier = 1,
            enemyHeroLevel = 2,
            enemySquad = listOf(HeroType.BOMBER, HeroType.HEALER, HeroType.TRIFIRE),
            aiAccuracy = 0.70f,
            rewardGold = 250,
            rewardTrophies = 35
        ),
        StageDef(
            number = 5,
            theme = ArenaTheme.ARABIAN_NIGHT,
            wind = -52f,
            enemyBlueprint = 1,
            enemyWallTier = 1,
            enemyHeroLevel = 2,
            enemySquad = listOf(HeroType.TRIFIRE, HeroType.SNIPER, HeroType.CRUSHER),
            aiAccuracy = 0.74f,
            rewardGold = 290,
            rewardTrophies = 40
        ),
        StageDef(
            number = 6,
            theme = ArenaTheme.GOLDEN_NOON,
            wind = 62f,
            enemyBlueprint = 2,
            enemyWallTier = 1,
            enemyHeroLevel = 3,
            enemySquad = listOf(HeroType.CRUSHER, HeroType.HEALER, HeroType.BOMBER),
            aiAccuracy = 0.78f,
            rewardGold = 330,
            rewardTrophies = 45
        ),
        StageDef(
            number = 7,
            theme = ArenaTheme.SUNSET_OASIS,
            wind = -80f,
            enemyBlueprint = 1,
            enemyWallTier = 1,
            enemyHeroLevel = 3,
            enemySquad = listOf(HeroType.SNIPER, HeroType.TRIFIRE, HeroType.HEALER),
            aiAccuracy = 0.82f,
            rewardGold = 380,
            rewardTrophies = 50
        ),
        StageDef(
            number = 8,
            theme = ArenaTheme.ARABIAN_NIGHT,
            wind = 88f,
            enemyBlueprint = 2,
            enemyWallTier = 2,
            enemyHeroLevel = 4,
            enemySquad = listOf(HeroType.CRUSHER, HeroType.BOMBER, HeroType.HEALER),
            aiAccuracy = 0.86f,
            rewardGold = 440,
            rewardTrophies = 60
        ),
        StageDef(
            number = 9,
            theme = ArenaTheme.SUNSET_OASIS,
            wind = -98f,
            enemyBlueprint = 1,
            enemyWallTier = 2,
            enemyHeroLevel = 4,
            enemySquad = listOf(HeroType.SNIPER, HeroType.CRUSHER, HeroType.TRIFIRE),
            aiAccuracy = 0.90f,
            rewardGold = 520,
            rewardTrophies = 70
        ),
        StageDef(
            number = 10,
            theme = ArenaTheme.ARABIAN_NIGHT,
            wind = 108f,
            enemyBlueprint = 0,
            enemyWallTier = 2,
            enemyHeroLevel = 5,
            enemySquad = listOf(HeroType.CRUSHER, HeroType.HEALER, HeroType.TRIFIRE),
            aiAccuracy = 0.94f,
            rewardGold = 680,
            rewardTrophies = 100
        )
    )

    fun getStage(num: Int): StageDef = stages.firstOrNull { it.number == num } ?: stages.first()

    private fun blueprintHeights(blueprint: Int): IntArray = when (blueprint) {
        1 -> intArrayOf(3, 2, 2, 3) // High Minaret: tall sniper & tall front shield
        2 -> intArrayOf(2, 2, 2, 2) // Wide Bastion: sturdy reinforced low profile
        else -> intArrayOf(3, 2, 2, 2) // Balanced Keep
    }

    fun buildCastle(
        isPlayer: Boolean,
        blueprint: Int,
        wallTier: Int,
        squad: List<HeroType>,
        heroLevelProvider: (HeroType) -> Int,
        idStart: Int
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
                val maxHp = mat.baseHp * hpBonus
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
            val lvl = heroLevelProvider(heroType).coerceIn(1, 5)
            val maxHp = heroType.baseHp * (1f + (lvl - 1) * 0.15f)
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
