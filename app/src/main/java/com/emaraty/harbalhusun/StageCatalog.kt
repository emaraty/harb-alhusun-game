package com.emaraty.harbalhusun

object StageCatalog {
    const val WORLD_W = 1600f
    const val WORLD_H = 900f
    const val GROUND_Y = 740f
    const val DECK_Y = 700f

    const val BLOCK_W = 68f
    const val BLOCK_H = 62f
    const val COLS = 4

    const val PLAYER_BASE_X = 116f
    const val ENEMY_BASE_X = 1212f // 1212 + 4*68 = 1484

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
            rewardGold = 140,
            rewardTrophies = 20
        ),
        StageDef(
            number = 2,
            theme = ArenaTheme.GOLDEN_NOON,
            wind = 20f,
            enemyBlueprint = 2,
            enemyWallTier = 0,
            enemyHeroLevel = 1,
            enemySquad = listOf(HeroType.BOMBER, HeroType.TRIFIRE, HeroType.SNIPER),
            aiAccuracy = 0.62f,
            rewardGold = 170,
            rewardTrophies = 25
        ),
        StageDef(
            number = 3,
            theme = ArenaTheme.SUNSET_OASIS,
            wind = -32f,
            enemyBlueprint = 1,
            enemyWallTier = 0,
            enemyHeroLevel = 2,
            enemySquad = listOf(HeroType.SNIPER, HeroType.CRUSHER, HeroType.BOMBER),
            aiAccuracy = 0.66f,
            rewardGold = 200,
            rewardTrophies = 30
        ),
        StageDef(
            number = 4,
            theme = ArenaTheme.ARABIAN_NIGHT,
            wind = 42f,
            enemyBlueprint = 0,
            enemyWallTier = 1,
            enemyHeroLevel = 2,
            enemySquad = listOf(HeroType.BOMBER, HeroType.HEALER, HeroType.TRIFIRE),
            aiAccuracy = 0.70f,
            rewardGold = 240,
            rewardTrophies = 35
        ),
        StageDef(
            number = 5,
            theme = ArenaTheme.ARABIAN_NIGHT,
            wind = -55f,
            enemyBlueprint = 1,
            enemyWallTier = 1,
            enemyHeroLevel = 2,
            enemySquad = listOf(HeroType.TRIFIRE, HeroType.SNIPER, HeroType.CRUSHER),
            aiAccuracy = 0.74f,
            rewardGold = 280,
            rewardTrophies = 40
        ),
        StageDef(
            number = 6,
            theme = ArenaTheme.GOLDEN_NOON,
            wind = 65f,
            enemyBlueprint = 2,
            enemyWallTier = 1,
            enemyHeroLevel = 3,
            enemySquad = listOf(HeroType.CRUSHER, HeroType.HEALER, HeroType.BOMBER),
            aiAccuracy = 0.78f,
            rewardGold = 320,
            rewardTrophies = 45
        ),
        StageDef(
            number = 7,
            theme = ArenaTheme.SUNSET_OASIS,
            wind = -85f,
            enemyBlueprint = 1,
            enemyWallTier = 1,
            enemyHeroLevel = 3,
            enemySquad = listOf(HeroType.SNIPER, HeroType.TRIFIRE, HeroType.HEALER),
            aiAccuracy = 0.82f,
            rewardGold = 370,
            rewardTrophies = 50
        ),
        StageDef(
            number = 8,
            theme = ArenaTheme.ARABIAN_NIGHT,
            wind = 92f,
            enemyBlueprint = 2,
            enemyWallTier = 2,
            enemyHeroLevel = 4,
            enemySquad = listOf(HeroType.CRUSHER, HeroType.BOMBER, HeroType.HEALER),
            aiAccuracy = 0.86f,
            rewardGold = 430,
            rewardTrophies = 60
        ),
        StageDef(
            number = 9,
            theme = ArenaTheme.SUNSET_OASIS,
            wind = -102f,
            enemyBlueprint = 1,
            enemyWallTier = 2,
            enemyHeroLevel = 4,
            enemySquad = listOf(HeroType.SNIPER, HeroType.CRUSHER, HeroType.TRIFIRE),
            aiAccuracy = 0.90f,
            rewardGold = 500,
            rewardTrophies = 70
        ),
        StageDef(
            number = 10,
            theme = ArenaTheme.ARABIAN_NIGHT,
            wind = 112f,
            enemyBlueprint = 0,
            enemyWallTier = 2,
            enemyHeroLevel = 5,
            enemySquad = listOf(HeroType.CRUSHER, HeroType.HEALER, HeroType.TRIFIRE),
            aiAccuracy = 0.94f,
            rewardGold = 650,
            rewardTrophies = 100
        )
    )

    fun getStage(num: Int): StageDef = stages.firstOrNull { it.number == num } ?: stages.first()

    /**
     * Column heights (for local columns 0=back .. 3=front shield) for each fortress blueprint.
     */
    private fun blueprintHeights(blueprint: Int): IntArray = when (blueprint) {
        1 -> intArrayOf(4, 3, 2, 3) // High Minaret: tall sniper perch + high front tower
        2 -> intArrayOf(2, 2, 2, 3) // Wide Bastion: sturdy low center of gravity + reinforced base
        else -> intArrayOf(3, 2, 3, 2) // Balanced Keep: classic twin towers + front shield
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
                // Front shield wall & Wide Bastion ground floor get slightly sturdier armor feel
                val hpBonus = when {
                    blueprint == 2 && row == 0 -> 1.24f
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

        // Place 3 heroes on top of local columns 0, 1, 2
        val safeSquad = if (squad.size >= 3) squad.take(3) else listOf(HeroType.BOMBER, HeroType.SNIPER, HeroType.TRIFIRE)
        for (i in 0 until 3) {
            val localCol = i
            val worldCol = if (isPlayer) localCol else (COLS - 1 - localCol)
            val colHeight = heights[localCol]
            val heroType = safeSquad[i]
            val lvl = heroLevelProvider(heroType).coerceIn(1, 5)
            val maxHp = heroType.baseHp * (1f + (lvl - 1) * 0.15f)
            val hx = baseX + worldCol * BLOCK_W + BLOCK_W * 0.5f
            val hy = DECK_Y - colHeight * BLOCK_H - 27f
            heroes.add(
                HeroUnit(
                    id = nextId++,
                    isPlayer = isPlayer,
                    type = heroType,
                    level = lvl,
                    col = worldCol,
                    x = hx,
                    y = hy,
                    radius = 27f,
                    maxHp = maxHp,
                    hp = maxHp,
                    animPhase = i * 1.4f
                )
            )
        }

        return blocks to heroes
    }
}
