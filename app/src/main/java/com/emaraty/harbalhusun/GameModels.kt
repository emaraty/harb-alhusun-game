package com.emaraty.harbalhusun

enum class BlockMaterial(val baseHp: Float, val tier: Int) {
    WOOD(90f, 0),
    STONE(165f, 1),
    STEEL(250f, 2);

    companion object {
        fun fromTier(t: Int): BlockMaterial = values().firstOrNull { it.tier == t } ?: WOOD
    }
}

enum class HeroType(
    val id: Int,
    val baseHp: Float,
    val baseDamage: Float,
    val splashRadius: Float,
    val projectileSpeedMul: Float,
    val gravityMul: Float,
    val primaryColor: Int,
    val accentColor: Int
) {
    BOMBER(0, 130f, 58f, 135f, 1.00f, 1.00f, 0xFFD62828.toInt(), 0xFFFFB703.toInt()),
    SNIPER(1, 110f, 70f, 56f, 1.24f, 0.72f, 0xFF1E9E68.toInt(), 0xFF9EF0C0.toInt()),
    TRIFIRE(2, 115f, 38f, 92f, 1.04f, 0.94f, 0xFF4F46E5.toInt(), 0xFFFF7A1A.toInt()),
    CRUSHER(3, 155f, 64f, 112f, 0.92f, 1.12f, 0xFFD97706.toInt(), 0xFFFDE68A.toInt()),
    HEALER(4, 125f, 48f, 150f, 0.98f, 0.90f, 0xFF0EA5A4.toInt(), 0xFF99F6E4.toInt());

    companion object {
        fun fromId(id: Int): HeroType = values().firstOrNull { it.id == id } ?: BOMBER
    }
}

enum class ArenaTheme {
    SUNSET_OASIS,
    ARABIAN_NIGHT,
    GOLDEN_NOON
}

data class CastleBlock(
    val id: Int,
    val isPlayer: Boolean,
    var col: Int,
    var row: Int,
    var x: Float,
    var y: Float,
    val w: Float,
    val h: Float,
    var material: BlockMaterial,
    var maxHp: Float,
    var hp: Float,
    var vy: Float = 0f,
    var isRoofDome: Boolean = false,
    var flashTimer: Float = 0f
) {
    val alive: Boolean get() = hp > 0f
    val centerX: Float get() = x + w * 0.5f
    val centerY: Float get() = y + h * 0.5f
}

data class HeroUnit(
    val id: Int,
    val isPlayer: Boolean,
    val type: HeroType,
    val level: Int,
    var col: Int,
    var x: Float,
    var y: Float,
    val radius: Float = 38f,
    var maxHp: Float,
    var hp: Float,
    var vy: Float = 0f,
    var flashTimer: Float = 0f,
    var animPhase: Float = 0f,
    var recoilTimer: Float = 0f
) {
    val alive: Boolean get() = hp > 0f
    val damage: Float get() = type.baseDamage * (1f + (level - 1) * 0.16f)
}

data class Projectile(
    val isPlayer: Boolean,
    val heroType: HeroType,
    val damage: Float,
    val splashRadius: Float,
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val radius: Float,
    var active: Boolean = true,
    var canSplit: Boolean = false,
    var hasSplit: Boolean = false,
    var pierceLeft: Int = 0,
    var age: Float = 0f,
    val trail: MutableList<Pair<Float, Float>> = mutableListOf()
)

data class Particle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var size: Float,
    var color: Int,
    var life: Float,
    var maxLife: Float,
    var gravity: Float = 620f,
    var rotation: Float = 0f,
    var vRot: Float = 0f,
    var isRect: Boolean = false
)

data class Shockwave(
    val x: Float,
    val y: Float,
    val maxRadius: Float,
    val color: Int,
    var life: Float,
    val maxLife: Float
)

data class ExplosionSprite(
    val x: Float,
    val y: Float,
    val maxSize: Float,
    val rotation: Float,
    var life: Float,
    val maxLife: Float
)

data class FloatingText(
    var x: Float,
    var y: Float,
    var vy: Float,
    val text: String,
    val color: Int,
    var life: Float,
    var maxLife: Float,
    val textSize: Float = 36f
)

data class StageDef(
    val number: Int,
    val theme: ArenaTheme,
    val wind: Float,
    val enemyBlueprint: Int,
    val enemyWallTier: Int,
    val enemyHeroLevel: Int,
    val enemySquad: List<HeroType>,
    val aiAccuracy: Float,
    val rewardGold: Int,
    val rewardTrophies: Int
)
