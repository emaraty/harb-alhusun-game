package com.emaraty.harbalhusun

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class TurnPhase {
    DEMO_IDLE,
    PLAYER_AIM,
    PROJECTILE_FLIGHT,
    SETTLING,
    AI_THINK,
    VICTORY,
    DEFEAT
}

interface BattleListener {
    fun onHudChanged()
    fun onBattleFinished(victory: Boolean, stage: StageDef, goldEarned: Int, trophiesEarned: Int)
}

/**
 * 2D artillery + block collapse physics engine for Harb Al-Husun v4.0.1.
 * Features calibrated per-hero aiming (Slingshot on left half + Direct Target Drag on right half),
 * full 120-step trajectory preview with target lock-on detection, animated siege cannon recoil,
 * rolling castle intro, shockwaves, painted explosions, hit-stop, and progressive AI.
 */
class BattleEngine(
    private val storage: GameStorage,
    private val sound: SoundEngine
) {
    companion object {
        const val GRAVITY = 760f
        const val MAX_LAUNCH_SPEED = 1320f
        const val MIN_LAUNCH_SPEED = 660f
        const val MAX_PULL_DIST = 340f
    }

    var listener: BattleListener? = null

    var currentStage: StageDef = StageCatalog.getBattle(1, 1)
        private set

    var phase: TurnPhase = TurnPhase.DEMO_IDLE
        private set

    var paused: Boolean = false
    var demoMode: Boolean = true
        private set

    val blocks = mutableListOf<CastleBlock>()
    val heroes = mutableListOf<HeroUnit>()
    val projectiles = mutableListOf<Projectile>()
    val particles = mutableListOf<Particle>()
    val shockwaves = mutableListOf<Shockwave>()
    val explosions = mutableListOf<ExplosionSprite>()
    val floatingTexts = mutableListOf<FloatingText>()

    var activePlayerHeroId: Int = -1
        private set
    private var lastEnemyHeroIdx: Int = -1

    // Aiming state (Calibrated Left-Slingshot + Right-Direct-Target Aiming)
    var isDraggingAim: Boolean = false
        private set
    var isDirectTargetAim: Boolean = false
        private set
    var aimLockedOnEnemy: Boolean = false
        private set
    var aimStartX: Float = 0f
    var aimStartY: Float = 0f
    var aimCurrentX: Float = 0f
    var aimCurrentY: Float = 0f
    var aimVx: Float = 940f
    var aimVy: Float = -680f
    var aimPowerPct: Int = 65
        private set

    // Mounted Siege Cannon states & elastic fortress impact wobble
    var playerCannonAngleDeg: Float = -35f
        private set
    var enemyCannonAngleDeg: Float = -35f
        private set
    var playerCannonRecoil: Float = 0f
        private set
    var enemyCannonRecoil: Float = 0f
        private set
    var playerCastleWobble: Float = 0f
        private set
    var enemyCastleWobble: Float = 0f
        private set

    // Dynamic cinematic impact camera zoom (subtle 1.0 -> 1.08 on heavy impact)
    var cameraZoom: Float = 1f
        private set
    var targetCameraZoom: Float = 1f
        private set
    var cameraFocusX: Float = StageCatalog.WORLD_W * 0.5f
        private set
    var targetCameraFocusX: Float = StageCatalog.WORLD_W * 0.5f
        private set
    private var cameraHoldTimer: Float = 0f

    // Rolling entrance animation (0 = offscreen, 1 = arrived at battle positions)
    var introProgress: Float = 1f
        private set

    // Visual effects timers
    var shakeTimer: Float = 0f
    var shakeIntensity: Float = 0f
    var hitStopTimer: Float = 0f
    var elapsedTime: Float = 0f
    var windOffset: Float = 0f
    var chassisBobPhase: Float = 0f

    private var settleTimer: Float = 0f
    private var aiThinkTimer: Float = 0f
    private var lastTurnWasPlayer: Boolean = true
    private var demoFireTimer: Float = 1.6f
    private var demoSidePlayer: Boolean = true
    private var finishedEmitted: Boolean = false
    var playerReinforcementUsed: Boolean = false
        private set

    val playerHeroes: List<HeroUnit> get() = heroes.filter { it.isPlayer }
    val enemyHeroes: List<HeroUnit> get() = heroes.filter { !it.isPlayer }

    fun getPlayerVictoryStars(): Int {
        val aliveCount = heroes.count { it.isPlayer && it.alive }
        return when {
            aliveCount >= 3 -> 3
            aliveCount == 2 -> 2
            else -> 1
        }
    }

    fun getPlayerCastleHpFraction(): Float {
        val hMax = heroes.filter { it.isPlayer }.sumOf { it.maxHp.toDouble() }.toFloat()
        val hCur = heroes.filter { it.isPlayer && it.alive }.sumOf { it.hp.toDouble() }.toFloat()
        val bMax = blocks.filter { it.isPlayer }.sumOf { it.maxHp.toDouble() }.toFloat()
        val bCur = blocks.filter { it.isPlayer && it.alive }.sumOf { it.hp.toDouble() }.toFloat()
        val denom = (hMax + bMax * 0.4f).coerceAtLeast(1f)
        return ((hCur + bCur * 0.4f) / denom).coerceIn(0f, 1f)
    }

    fun getEnemyCastleHpFraction(): Float {
        val hMax = heroes.filter { !it.isPlayer }.sumOf { it.maxHp.toDouble() }.toFloat()
        val hCur = heroes.filter { !it.isPlayer && it.alive }.sumOf { it.hp.toDouble() }.toFloat()
        val bMax = blocks.filter { !it.isPlayer }.sumOf { it.maxHp.toDouble() }.toFloat()
        val bCur = blocks.filter { !it.isPlayer && it.alive }.sumOf { it.hp.toDouble() }.toFloat()
        val denom = (hMax + bMax * 0.4f).coerceAtLeast(1f)
        return ((hCur + bCur * 0.4f) / denom).coerceIn(0f, 1f)
    }

    fun getActivePlayerHero(): HeroUnit? {
        val current = heroes.firstOrNull { it.id == activePlayerHeroId && it.isPlayer && it.alive }
        if (current != null) return current
        val fallback = heroes.firstOrNull { it.isPlayer && it.alive }
        activePlayerHeroId = fallback?.id ?: -1
        return fallback
    }

    fun getPlayerCannonOrigin(): Pair<Float, Float> {
        val frontColTop = blocks
            .filter { it.isPlayer && it.col == 3 && it.alive }
            .minOfOrNull { it.y } ?: StageCatalog.DECK_Y
        return (StageCatalog.PLAYER_BASE_X + 3.55f * StageCatalog.BLOCK_W) to (frontColTop - 22f)
    }

    fun getEnemyCannonOrigin(): Pair<Float, Float> {
        val frontColTop = blocks
            .filter { !it.isPlayer && it.col == 0 && it.alive }
            .minOfOrNull { it.y } ?: StageCatalog.DECK_Y
        return (StageCatalog.ENEMY_BASE_X + 0.45f * StageCatalog.BLOCK_W) to (frontColTop - 22f)
    }

    fun startDemoBackdrop() {
        demoMode = true
        paused = false
        finishedEmitted = false
        introProgress = 1f
        currentStage = StageCatalog.getBattle(storage.currentLevel, storage.currentMatch)
        rebuildFortresses(currentStage)
        phase = TurnPhase.DEMO_IDLE
        demoFireTimer = 1.2f
        demoSidePlayer = true
        isDraggingAim = false
    }

    fun startBattle(level: Int, match: Int) {
        demoMode = false
        paused = false
        finishedEmitted = false
        currentStage = StageCatalog.getBattle(level, match)
        storage.currentLevel = currentStage.level
        storage.currentMatch = currentStage.match
        rebuildFortresses(currentStage)
        introProgress = 0f
        phase = TurnPhase.PLAYER_AIM
        lastTurnWasPlayer = true
        isDraggingAim = false
        activePlayerHeroId = heroes.firstOrNull { it.isPlayer && it.alive }?.id ?: -1
        lastEnemyHeroIdx = -1
        playerCannonAngleDeg = -36f
        enemyCannonAngleDeg = -36f
        listener?.onHudChanged()
    }

    private fun rebuildFortresses(stage: StageDef) {
        blocks.clear()
        heroes.clear()
        projectiles.clear()
        particles.clear()
        shockwaves.clear()
        explosions.clear()
        floatingTexts.clear()
        shakeTimer = 0f
        shakeIntensity = 0f
        hitStopTimer = 0f
        playerCastleWobble = 0f
        enemyCastleWobble = 0f
        cameraZoom = 1f
        targetCameraZoom = 1f
        cameraFocusX = StageCatalog.WORLD_W * 0.5f
        targetCameraFocusX = StageCatalog.WORLD_W * 0.5f
        cameraHoldTimer = 0f
        playerReinforcementUsed = false

        val (pBlocks, pHeroes) = StageCatalog.buildCastle(
            isPlayer = true,
            blueprint = storage.castleBlueprint,
            wallTier = storage.wallTier,
            squad = storage.getSelectedSquad(),
            heroLevelProvider = { storage.getHeroLevel(it) },
            idStart = 100
        )
        val (eBlocks, eHeroes) = StageCatalog.buildCastle(
            isPlayer = false,
            blueprint = stage.enemyBlueprint,
            wallTier = stage.enemyWallTier,
            squad = stage.enemySquad,
            heroLevelProvider = { stage.enemyHeroLevel },
            idStart = 500,
            bossHpMul = if (stage.isBoss) 1.18f else 1.0f
        )
        blocks.addAll(pBlocks)
        blocks.addAll(eBlocks)
        heroes.addAll(pHeroes)
        heroes.addAll(eHeroes)
    }

    fun selectPlayerHeroById(heroId: Int): Boolean {
        if (phase != TurnPhase.PLAYER_AIM || paused) return false
        val target = heroes.firstOrNull { it.id == heroId && it.isPlayer && it.alive } ?: return false
        if (activePlayerHeroId != target.id) {
            activePlayerHeroId = target.id
            sound.playClick()
            listener?.onHudChanged()
        }
        return true
    }

    fun onTouchDown(worldX: Float, worldY: Float) {
        if (demoMode || paused || introProgress < 0.85f) return

        // Mid-air tap for Tri-Fire split!
        if (phase == TurnPhase.PROJECTILE_FLIGHT) {
            trySplitActiveTriFire()
            return
        }

        if (phase != TurnPhase.PLAYER_AIM) return

        // Tap directly on an alive player hero to switch active shooter
        val tappedHero = heroes.firstOrNull {
            it.isPlayer && it.alive && hypot(worldX - it.x, worldY - it.y) <= it.radius + 30f
        }
        if (tappedHero != null && tappedHero.id != activePlayerHeroId) {
            selectPlayerHeroById(tappedHero.id)
        }

        isDraggingAim = true
        isDirectTargetAim = (worldX > 760f)
        aimStartX = worldX
        aimStartY = worldY
        aimCurrentX = worldX
        aimCurrentY = worldY
        computeAimVelocity()
    }

    fun onTouchMove(worldX: Float, worldY: Float) {
        if (!isDraggingAim || phase != TurnPhase.PLAYER_AIM || paused) return
        aimCurrentX = worldX
        aimCurrentY = worldY
        computeAimVelocity()
    }

    fun onTouchUp() {
        if (!isDraggingAim || phase != TurnPhase.PLAYER_AIM || paused) {
            isDraggingAim = false
            return
        }
        isDraggingAim = false
        val shooter = getActivePlayerHero() ?: return

        if (isDirectTargetAim) {
            // Direct target drag/tap on enemy half: fires accurately right at the aimed spot!
            launchProjectile(shooter, aimVx, aimVy)
            return
        }

        val pullDist = hypot(aimStartX - aimCurrentX, aimStartY - aimCurrentY)
        if (pullDist < 22f) return
        launchProjectile(shooter, aimVx, aimVy)
    }

    fun castHealerQuickSelf(): Boolean {
        if (phase != TurnPhase.PLAYER_AIM || paused) return false
        val shooter = getActivePlayerHero() ?: return false
        if (shooter.type != HeroType.HEALER) return false
        castHealerAbility(shooter)
        return true
    }

    private fun castHealerAbility(healer: HeroUnit) {
        sound.playHeal()
        healer.recoilTimer = 0.35f
        val healAmt = healer.damage * 1.25f
        val ownBlocks = blocks.filter { it.isPlayer == healer.isPlayer && it.alive }
        ownBlocks.forEach { b ->
            val before = b.hp
            b.hp = min(b.maxHp, b.hp + healAmt * 0.95f)
            if (b.hp > before + 2f) b.flashTimer = 0.30f
        }
        val ownHeroes = heroes.filter { it.isPlayer == healer.isPlayer && it.alive }
        ownHeroes.forEach { h ->
            val before = h.hp
            h.hp = min(h.maxHp, h.hp + healAmt * 0.85f)
            if (h.hp > before + 1f) {
                h.flashTimer = 0.30f
                floatingTexts.add(
                    FloatingText(
                        x = h.x,
                        y = h.y - 50f,
                        vy = -56f,
                        text = "+${(h.hp - before).toInt()}",
                        color = 0xFF34D399.toInt(),
                        life = 1.2f,
                        maxLife = 1.2f,
                        textSize = 36f
                    )
                )
            }
        }
        shockwaves.add(Shockwave(healer.x, healer.y, 180f, 0xFF34D399.toInt(), 0.55f, 0.55f))
        floatingTexts.add(
            FloatingText(
                x = healer.x,
                y = healer.y - 84f,
                vy = -48f,
                text = Strings.healCast,
                color = 0xFF6EE7B7.toInt(),
                life = 1.3f,
                maxLife = 1.3f,
                textSize = 40f
            )
        )
        spawnHealBurst(healer.x, healer.y)

        // One-time Reinforcement Ally Hero Summon when player activates the Engineer/Healer!
        if (healer.isPlayer && !playerReinforcementUsed) {
            summonPlayerReinforcement()
        }

        lastTurnWasPlayer = healer.isPlayer
        phase = TurnPhase.SETTLING
        settleTimer = 0.85f
        listener?.onHudChanged()
    }

    private fun summonPlayerReinforcement() {
        playerReinforcementUsed = true
        val aliveTypes = heroes.filter { it.isPlayer && it.alive }.map { it.type }.toSet()
        val preferredOrder = listOf(HeroType.CRUSHER, HeroType.TRIFIRE, HeroType.BOMBER, HeroType.SNIPER)
        val allyType = preferredOrder.firstOrNull { it !in aliveTypes } ?: HeroType.CRUSHER

        // Pick an open column on the player's fortress (prefer front column 3, else any column without alive player hero)
        val occupiedCols = heroes.filter { it.isPlayer && it.alive }.map { it.col }.toSet()
        val chosenCol = when {
            3 !in occupiedCols -> 3
            else -> (0 until StageCatalog.COLS).firstOrNull { it !in occupiedCols } ?: 3
        }

        val colTopY = blocks
            .filter { it.isPlayer && it.col == chosenCol && it.alive }
            .minOfOrNull { it.y } ?: StageCatalog.DECK_Y

        val allyX = StageCatalog.PLAYER_BASE_X + chosenCol * StageCatalog.BLOCK_W + StageCatalog.BLOCK_W * 0.5f
        val spawnY = (colTopY - 210f).coerceAtLeast(140f)
        val lvl = storage.getHeroLevel(allyType)
        val maxHp = allyType.baseHp * (1f + (lvl - 1) * 0.14f)
        val newId = (heroes.maxOfOrNull { it.id } ?: 900) + 1

        val ally = HeroUnit(
            id = newId,
            isPlayer = true,
            type = allyType,
            level = lvl,
            col = chosenCol,
            x = allyX,
            y = spawnY,
            radius = 38f,
            maxHp = maxHp,
            hp = maxHp,
            vy = 60f,
            flashTimer = 0.45f,
            animPhase = 0.5f,
            isReinforcement = true
        )
        heroes.add(ally)

        shockwaves.add(Shockwave(allyX, colTopY - 45f, 195f, 0xFFFFE066.toInt(), 0.62f, 0.62f))
        shockwaves.add(Shockwave(allyX, colTopY - 45f, 130f, 0xFF34D399.toInt(), 0.45f, 0.45f))
        spawnHealBurst(allyX, colTopY - 50f)
        floatingTexts.add(
            FloatingText(
                x = allyX,
                y = colTopY - 120f,
                vy = -44f,
                text = "★ ${Strings.allySummoned} (${Strings.heroName(allyType)})",
                color = 0xFFFFE57F.toInt(),
                life = 1.9f,
                maxLife = 1.9f,
                textSize = 36f
            )
        )
    }

    private fun getLaunchOrigin(shooter: HeroUnit): Pair<Float, Float> {
        return if (shooter.isPlayer) {
            (shooter.x + 30f) to (shooter.y - 16f)
        } else {
            (shooter.x - 30f) to (shooter.y - 16f)
        }
    }

    /**
     * Calibrated Dual-Mode Aiming (consistent, effortless reach for ALL 5 heroes):
     * - Right half (near enemy castle): Direct-Target Aiming! Slide finger over any enemy hero/block and the arc tracks directly to your finger!
     * - Left half (near your castle): Silky-smooth Slingshot pull-back normalized by sqrt(gravityMul) so Sniper never overshoots and Crusher never falls short!
     */
    private fun computeAimVelocity() {
        val shooter = getActivePlayerHero() ?: return
        val (sx, sy) = getLaunchOrigin(shooter)

        if (isDirectTargetAim) {
            val targetX = aimCurrentX.coerceIn(720f, StageCatalog.WORLD_W - 20f)
            val targetY = aimCurrentY.coerceIn(120f, StageCatalog.GROUND_Y - 12f)
            val dx = targetX - sx
            val dy = targetY - sy
            val g = GRAVITY * shooter.type.gravityMul
            val wind = currentStage.wind
            // Smooth heroic arc flight time scaled naturally by hero gravity
            val baseTime = (abs(dx) / (760f / sqrt(shooter.type.gravityMul))).coerceIn(0.85f, 1.85f)
            aimVx = (dx - 0.5f * wind * baseTime * baseTime) / baseTime
            aimVy = (dy - 0.5f * g * baseTime * baseTime) / baseTime
            val spd = hypot(aimVx, aimVy)
            aimPowerPct = ((spd / (MAX_LAUNCH_SPEED * sqrt(shooter.type.gravityMul))) * 100f).toInt().coerceIn(25, 100)
            playerCannonAngleDeg = Math.toDegrees(atan2(aimVy.toDouble(), aimVx.toDouble())).toFloat().coerceIn(-74f, -10f)
            return
        }

        // Left-side Slingshot mode (smooth, jitter-free, never flips unexpectedly)
        var dx = aimStartX - aimCurrentX
        var dy = aimStartY - aimCurrentY
        if (dx < -16f) {
            dx = -dx
            dy = -dy
        }

        val dist = hypot(dx, dy)
        val gravNorm = sqrt(shooter.type.gravityMul)
        if (dist < 4f) {
            val defSpd = 980f * gravNorm
            val defAng = (-36.0 * PI / 180.0).toFloat()
            aimVx = cos(defAng) * defSpd
            aimVy = sin(defAng) * defSpd
            aimPowerPct = 55
            playerCannonAngleDeg = -36f
            return
        }

        val clampedDist = dist.coerceAtMost(MAX_PULL_DIST)
        val ratio = (clampedDist / MAX_PULL_DIST).coerceIn(0f, 1f)
        aimPowerPct = (20 + ratio * 80f).toInt().coerceIn(20, 100)

        // Smooth continuous forward angle from -14° (flat sniper line) to -72° (high mortar arc)
        val forwardDx = abs(dx).coerceAtLeast(24f)
        val upwardDy = -abs(dy).coerceAtLeast(forwardDx * 0.25f)
        val rawAngle = atan2(upwardDy, forwardDx)
        val clampedAngle = rawAngle.coerceIn((-72.0 * PI / 180.0).toFloat(), (-14.0 * PI / 180.0).toFloat())

        // Range-normalized speed so ALL 5 heroes comfortably span the enemy castle at 45%..85% pull!
        val speed = (MIN_LAUNCH_SPEED + (MAX_LAUNCH_SPEED - MIN_LAUNCH_SPEED) * ratio) * gravNorm
        aimVx = cos(clampedAngle) * speed
        aimVy = sin(clampedAngle) * speed
        playerCannonAngleDeg = Math.toDegrees(clampedAngle.toDouble()).toFloat()
    }

    /**
     * Computes FULL predicted trajectory (up to 4.2s / 120 steps) AND detects whether reticle is LOCKED ON an enemy hero or block.
     */
    fun getAimTrajectoryPreview(): Pair<List<Pair<Float, Float>>, Pair<Float, Float>?> {
        val shooter = getActivePlayerHero() ?: return emptyList<Pair<Float, Float>>() to null
        if (!isDraggingAim) return emptyList<Pair<Float, Float>>() to null
        if (!isDirectTargetAim && hypot(aimStartX - aimCurrentX, aimStartY - aimCurrentY) < 16f) {
            return emptyList<Pair<Float, Float>>() to null
        }

        val pts = mutableListOf<Pair<Float, Float>>()
        val (startX, startY) = getLaunchOrigin(shooter)
        var px = startX
        var py = startY
        var vx = aimVx
        var vy = aimVy
        val g = GRAVITY * shooter.type.gravityMul
        val wind = currentStage.wind
        val step = 0.035f
        var impact: Pair<Float, Float>? = null
        aimLockedOnEnemy = false

        for (i in 0 until 120) {
            px += vx * step + 0.5f * wind * step * step
            py += vy * step + 0.5f * g * step * step
            vx += wind * step
            vy += g * step

            if (i % 2 == 0) {
                pts.add(px to py)
            }

            if (py >= StageCatalog.GROUND_Y) {
                impact = px to StageCatalog.GROUND_Y
                break
            }
            val hitEnemyBlock = blocks.any { b ->
                b.alive && !b.isPlayer && px >= b.x - 10f && px <= b.x + b.w + 10f && py >= b.y - 10f && py <= b.y + b.h + 10f
            }
            val hitEnemyHero = heroes.any { h ->
                h.alive && !h.isPlayer && hypot(px - h.x, py - h.y) <= h.radius + 16f
            }
            if (hitEnemyBlock || hitEnemyHero) {
                impact = px to py
                aimLockedOnEnemy = true
                break
            }
            if (px > StageCatalog.WORLD_W + 90f) break
        }
        return pts to impact
    }

    fun hasSplittableTriFireInFlight(): Boolean =
        projectiles.any { it.active && it.isPlayer && it.canSplit && !it.hasSplit }

    private fun trySplitActiveTriFire() {
        val target = projectiles.firstOrNull { it.active && it.isPlayer && it.canSplit && !it.hasSplit } ?: return
        splitProjectile(target)
    }

    private fun splitProjectile(p: Projectile) {
        p.hasSplit = true
        p.canSplit = false
        sound.playSplit()
        shockwaves.add(Shockwave(p.x, p.y, 110f, 0xFFFFB703.toInt(), 0.35f, 0.35f))
        floatingTexts.add(
            FloatingText(
                x = p.x,
                y = p.y - 34f,
                vy = -52f,
                text = Strings.splitText,
                color = 0xFFFFD166.toInt(),
                life = 1.0f,
                maxLife = 1.0f,
                textSize = 36f
            )
        )
        spawnExplosionParticles(p.x, p.y, 0xFFFF9F1C.toInt(), 16)

        val baseAngle = atan2(p.vy, p.vx)
        val speed = hypot(p.vx, p.vy) * 1.04f
        val spread = 0.14f
        for (a in floatArrayOf(baseAngle - spread, baseAngle + spread)) {
            projectiles.add(
                Projectile(
                    isPlayer = p.isPlayer,
                    heroType = p.heroType,
                    damage = p.damage * 0.90f,
                    splashRadius = p.splashRadius * 0.88f,
                    x = p.x,
                    y = p.y,
                    vx = cos(a) * speed,
                    vy = sin(a) * speed,
                    radius = 15f,
                    canSplit = false,
                    hasSplit = true
                )
            )
        }
        listener?.onHudChanged()
    }

    private fun launchProjectile(shooter: HeroUnit, vx: Float, vy: Float) {
        val (startX, startY) = getLaunchOrigin(shooter)
        val p = Projectile(
            isPlayer = shooter.isPlayer,
            heroType = shooter.type,
            damage = shooter.damage,
            splashRadius = shooter.type.splashRadius,
            x = startX,
            y = startY,
            vx = vx,
            vy = vy,
            radius = when (shooter.type) {
                HeroType.CRUSHER -> 22f
                HeroType.SNIPER -> 13f
                else -> 18f
            },
            canSplit = (shooter.type == HeroType.TRIFIRE),
            pierceLeft = if (shooter.type == HeroType.SNIPER) 1 else 0
        )
        projectiles.add(p)
        shooter.recoilTimer = 0.28f
        if (shooter.isPlayer) {
            playerCannonRecoil = 1f
        } else {
            enemyCannonRecoil = 1f
            enemyCannonAngleDeg = Math.toDegrees(atan2(vy.toDouble(), (-vx).toDouble())).toFloat().coerceIn(-75f, -12f)
        }

        sound.playLaunch(shooter.type)
        spawnMuzzleBlast(startX, startY, shooter.isPlayer)
        shockwaves.add(Shockwave(startX, startY, 68f, 0xFFFFD166.toInt(), 0.22f, 0.22f))

        if (!demoMode) {
            lastTurnWasPlayer = shooter.isPlayer
            phase = TurnPhase.PROJECTILE_FLIGHT
            listener?.onHudChanged()
        }
    }

    fun update(rawDt: Float) {
        if (paused) return
        val dt = rawDt.coerceIn(0.001f, 0.035f)
        elapsedTime += dt
        windOffset += currentStage.wind * dt * 0.65f
        chassisBobPhase += dt * 2.2f

        // Smooth rolling castle entrance at start of battle
        if (introProgress < 1f) {
            introProgress = (introProgress + dt * 1.25f).coerceAtMost(1f)
            if (Random.nextFloat() < 0.45f) {
                spawnDustPuff(StageCatalog.PLAYER_BASE_X + 160f - (1f - introProgress) * 320f, StageCatalog.GROUND_Y - 4f)
                spawnDustPuff(StageCatalog.ENEMY_BASE_X + 160f + (1f - introProgress) * 320f, StageCatalog.GROUND_Y - 4f)
            }
        }

        if (playerCannonRecoil > 0f) playerCannonRecoil = (playerCannonRecoil - dt * 4.5f).coerceAtLeast(0f)
        if (enemyCannonRecoil > 0f) enemyCannonRecoil = (enemyCannonRecoil - dt * 4.5f).coerceAtLeast(0f)
        if (playerCastleWobble > 0f) playerCastleWobble = (playerCastleWobble - dt * 2.8f).coerceAtLeast(0f)
        if (enemyCastleWobble > 0f) enemyCastleWobble = (enemyCastleWobble - dt * 2.8f).coerceAtLeast(0f)

        // Smooth cinematic impact camera zoom & pan
        if (cameraHoldTimer > 0f) {
            cameraHoldTimer = (cameraHoldTimer - dt).coerceAtLeast(0f)
        } else {
            targetCameraZoom = 1f
            targetCameraFocusX = StageCatalog.WORLD_W * 0.5f
        }
        cameraZoom += (targetCameraZoom - cameraZoom) * (dt * 6f).coerceAtMost(1f)
        cameraFocusX += (targetCameraFocusX - cameraFocusX) * (dt * 6f).coerceAtMost(1f)

        // Micro hit-stop freeze for meaty impact feel
        if (hitStopTimer > 0f) {
            hitStopTimer = (hitStopTimer - dt).coerceAtLeast(0f)
            return
        }

        if (shakeTimer > 0f) shakeTimer = (shakeTimer - dt).coerceAtLeast(0f)

        for (h in heroes) {
            h.animPhase += dt * 3.2f
            if (h.flashTimer > 0f) h.flashTimer = (h.flashTimer - dt).coerceAtLeast(0f)
            if (h.recoilTimer > 0f) h.recoilTimer = (h.recoilTimer - dt).coerceAtLeast(0f)
        }
        for (b in blocks) {
            if (b.flashTimer > 0f) b.flashTimer = (b.flashTimer - dt).coerceAtLeast(0f)
            // Rising smoke wisps from heavily damaged blocks
            if (b.alive && b.hp < b.maxHp * 0.45f && Random.nextFloat() < dt * 2.4f) {
                particles.add(
                    Particle(
                        x = b.centerX + (Random.nextFloat() - 0.5f) * b.w * 0.5f,
                        y = b.y + 10f,
                        vx = currentStage.wind * 0.25f + (Random.nextFloat() - 0.5f) * 20f,
                        vy = -38f - Random.nextFloat() * 30f,
                        size = 10f + Random.nextFloat() * 9f,
                        color = 0xFF334155.toInt(),
                        life = 0.75f,
                        maxLife = 0.75f,
                        gravity = -25f
                    )
                )
            }
        }

        updateProjectiles(dt)
        updateStructureGravity(dt)
        updateParticles(dt)
        updateShockwaves(dt)
        updateExplosions(dt)
        updateFloatingTexts(dt)

        if (demoMode) {
            updateDemoLoop(dt)
            return
        }

        when (phase) {
            TurnPhase.PROJECTILE_FLIGHT -> {
                // Enemy AI auto-splits Tri-Fire during descent
                for (p in projectiles.toList()) {
                    if (p.active && !p.isPlayer && p.canSplit && !p.hasSplit && p.vy > 30f && p.x < 720f) {
                        splitProjectile(p)
                    }
                }
                if (projectiles.none { it.active }) {
                    projectiles.clear()
                    phase = TurnPhase.SETTLING
                    settleTimer = 0.65f
                    listener?.onHudChanged()
                }
            }
            TurnPhase.SETTLING -> {
                settleTimer -= dt
                if (settleTimer <= 0f && isStructureSettled()) {
                    advanceTurnOrFinish()
                }
            }
            TurnPhase.AI_THINK -> {
                aiThinkTimer -= dt
                if (aiThinkTimer <= 0f) {
                    executeEnemyTurn()
                }
            }
            else -> {}
        }
    }

    private fun updateDemoLoop(dt: Float) {
        demoFireTimer -= dt
        if (demoFireTimer <= 0f && projectiles.isEmpty()) {
            val sideHeroes = heroes.filter { it.isPlayer == demoSidePlayer && it.alive }
            val oppBlocks = blocks.filter { it.isPlayer != demoSidePlayer && it.alive }
            if (sideHeroes.isEmpty() || oppBlocks.size < 4) {
                rebuildFortresses(currentStage)
            } else {
                val shooter = sideHeroes.random()
                val target = oppBlocks.random()
                val (sx, sy) = getLaunchOrigin(shooter)
                val (vx, vy) = solveBallisticShot(
                    sx, sy,
                    target.centerX, target.centerY,
                    shooter.type.gravityMul,
                    0.78f
                )
                projectiles.add(
                    Projectile(
                        isPlayer = shooter.isPlayer,
                        heroType = shooter.type,
                        damage = shooter.damage * 0.42f,
                        splashRadius = shooter.type.splashRadius * 0.85f,
                        x = sx,
                        y = sy,
                        vx = vx,
                        vy = vy,
                        radius = 17f,
                        canSplit = false
                    )
                )
                if (shooter.isPlayer) playerCannonRecoil = 0.9f else enemyCannonRecoil = 0.9f
                spawnMuzzleBlast(sx, sy, shooter.isPlayer)
                demoSidePlayer = !demoSidePlayer
            }
            demoFireTimer = 2.3f
        }
        projectiles.removeAll { !it.active }
    }

    private fun updateProjectiles(dt: Float) {
        val subSteps = 3
        val subDt = dt / subSteps

        for (p in projectiles.toList()) {
            if (!p.active) continue
            p.age += dt
            val g = GRAVITY * p.heroType.gravityMul

            for (s in 0 until subSteps) {
                if (!p.active) break
                p.vx += currentStage.wind * subDt
                p.vy += g * subDt
                p.x += p.vx * subDt
                p.y += p.vy * subDt

                if (s == 0) {
                    p.trail.add(p.x to p.y)
                    if (p.trail.size > 22) p.trail.removeAt(0)
                    // Emit fiery sparks behind projectile
                    if (Random.nextFloat() < 0.65f) {
                        particles.add(
                            Particle(
                                x = p.x + (Random.nextFloat() - 0.5f) * 8f,
                                y = p.y + (Random.nextFloat() - 0.5f) * 8f,
                                vx = -p.vx * 0.08f + (Random.nextFloat() - 0.5f) * 45f,
                                vy = -p.vy * 0.08f + (Random.nextFloat() - 0.5f) * 45f,
                                size = 5f + Random.nextFloat() * 6f,
                                color = if (Random.nextBoolean()) 0xFFFFB703.toInt() else 0xFFFF5722.toInt(),
                                life = 0.25f,
                                maxLife = 0.25f,
                                gravity = -30f
                            )
                        )
                    }
                }

                if (p.x < -160f || p.x > StageCatalog.WORLD_W + 160f || p.y < -800f) {
                    p.active = false
                    break
                }

                if (p.y + p.radius >= StageCatalog.GROUND_Y) {
                    p.y = StageCatalog.GROUND_Y - p.radius
                    detonateProjectile(p, directHero = null, directBlock = null)
                    p.active = false
                    break
                }

                val hitHero = heroes.firstOrNull { h ->
                    h.alive && h.isPlayer != p.isPlayer &&
                        hypot(p.x - h.x, p.y - h.y) <= (p.radius + h.radius)
                }
                if (hitHero != null) {
                    detonateProjectile(p, directHero = hitHero, directBlock = null)
                    if (p.pierceLeft > 0) {
                        p.pierceLeft--
                        p.vx *= 0.84f
                    } else {
                        p.active = false
                    }
                    break
                }

                val hitBlock = blocks.firstOrNull { b ->
                    b.alive && b.isPlayer != p.isPlayer &&
                        p.x + p.radius >= b.x && p.x - p.radius <= b.x + b.w &&
                        p.y + p.radius >= b.y && p.y - p.radius <= b.y + b.h
                }
                if (hitBlock != null) {
                    detonateProjectile(p, directHero = null, directBlock = hitBlock)
                    if (p.pierceLeft > 0) {
                        p.pierceLeft--
                        p.x += if (p.vx >= 0) hitBlock.w * 0.55f else -hitBlock.w * 0.55f
                    } else {
                        p.active = false
                    }
                    break
                }
            }
        }
    }

    private fun detonateProjectile(p: Projectile, directHero: HeroUnit?, directBlock: CastleBlock?) {
        val isHeavy = (p.heroType == HeroType.BOMBER || p.heroType == HeroType.CRUSHER)
        if (!demoMode) {
            sound.playExplosion(heavy = isHeavy)
            if (directHero != null || directBlock != null) {
                hitStopTimer = 0.045f
            }
        }
        shakeTimer = if (isHeavy) 0.34f else 0.22f
        shakeIntensity = if (isHeavy) 15f else 9f

        val expColor = when (p.heroType) {
            HeroType.SNIPER -> 0xFF34D399.toInt()
            HeroType.TRIFIRE -> 0xFFA855F7.toInt()
            HeroType.HEALER -> 0xFF2DD4BF.toInt()
            HeroType.CRUSHER -> 0xFFF59E0B.toInt()
            HeroType.BOMBER -> 0xFFFF5722.toInt()
        }
        shockwaves.add(Shockwave(p.x, p.y, p.splashRadius * 1.15f, expColor, 0.38f, 0.38f))
        shockwaves.add(Shockwave(p.x, p.y, p.splashRadius * 0.65f, 0xFFFFF1B8.toInt(), 0.24f, 0.24f))
        explosions.add(
            ExplosionSprite(
                x = p.x,
                y = p.y,
                maxSize = if (isHeavy) 210f else 155f,
                rotation = Random.nextFloat() * 360f,
                life = 0.44f,
                maxLife = 0.44f
            )
        )
        if (directBlock != null || directHero != null) {
            if (p.isPlayer) {
                enemyCastleWobble = if (isHeavy) 1.0f else 0.65f
            } else {
                playerCastleWobble = if (isHeavy) 1.0f else 0.65f
            }
            if (!demoMode) {
                targetCameraZoom = if (isHeavy) 1.085f else 1.05f
                targetCameraFocusX = p.x.coerceIn(420f, StageCatalog.WORLD_W - 420f)
                cameraHoldTimer = 0.55f
            }
        }
        spawnExplosionParticles(p.x, p.y, expColor, if (isHeavy) 32 else 22)

        var totalBlockDmg = 0f

        for (b in blocks) {
            if (!b.alive || b.isPlayer == p.isPlayer) continue
            val dist = hypot(b.centerX - p.x, b.centerY - p.y)
            val isDirect = (b.id == directBlock?.id)
            if (isDirect || dist <= p.splashRadius) {
                val falloff = if (isDirect) 1.0f else (1f - (dist / p.splashRadius) * 0.62f).coerceAtLeast(0.28f)
                var mult = 1.0f
                if (p.heroType == HeroType.CRUSHER && (b.material == BlockMaterial.STONE || b.material == BlockMaterial.STEEL)) {
                    mult = 2.0f
                } else if (p.heroType == HeroType.BOMBER && b.material == BlockMaterial.WOOD) {
                    mult = 1.35f
                }
                val dmg = p.damage * falloff * mult
                totalBlockDmg += dmg
                b.hp -= dmg
                b.flashTimer = 0.22f
                if (b.hp <= 0f) {
                    b.hp = 0f
                    spawnBlockDebris(b)
                }
            }
        }

        if (totalBlockDmg > 15f && !demoMode) {
            floatingTexts.add(
                FloatingText(
                    x = p.x,
                    y = p.y - 42f,
                    vy = -62f,
                    text = "-${totalBlockDmg.toInt()}",
                    color = 0xFFFFD166.toInt(),
                    life = 1.05f,
                    maxLife = 1.05f,
                    textSize = 36f
                )
            )
        }

        for (h in heroes) {
            if (!h.alive || h.isPlayer == p.isPlayer) continue
            val dist = hypot(h.x - p.x, h.y - p.y)
            val isDirect = (h.id == directHero?.id)
            if (isDirect || dist <= p.splashRadius + h.radius * 0.7f) {
                val falloff = if (isDirect) 1.18f else (1f - (dist / (p.splashRadius + h.radius)) * 0.62f).coerceAtLeast(0.28f)
                val crit = isDirect && p.heroType == HeroType.SNIPER
                val dmg = p.damage * falloff * (if (crit) 1.35f else 1.0f)
                h.hp = (h.hp - dmg).coerceAtLeast(0f)
                h.flashTimer = 0.28f

                if (!demoMode) {
                    floatingTexts.add(
                        FloatingText(
                            x = h.x,
                            y = h.y - 54f,
                            vy = -66f,
                            text = if (crit) "${Strings.critHit} -${dmg.toInt()}" else "-${dmg.toInt()}",
                            color = if (crit) 0xFFFFE066.toInt() else 0xFFFF4D4F.toInt(),
                            life = 1.25f,
                            maxLife = 1.25f,
                            textSize = if (crit) 42f else 36f
                        )
                    )
                }
                if (!h.alive) {
                    spawnExplosionParticles(h.x, h.y, h.type.accentColor, 24)
                    shockwaves.add(Shockwave(h.x, h.y, 120f, 0xFFFFD166.toInt(), 0.42f, 0.42f))
                }
            }
        }
        if (!demoMode) listener?.onHudChanged()
    }

    private fun updateStructureGravity(dt: Float) {
        val sides = booleanArrayOf(true, false)
        for (isPlayerSide in sides) {
            for (col in 0 until StageCatalog.COLS) {
                val colBlocks = blocks
                    .filter { it.isPlayer == isPlayerSide && it.col == col && it.alive }
                    .sortedByDescending { it.y }

                var supportTopY = StageCatalog.DECK_Y
                for (b in colBlocks) {
                    val targetY = supportTopY - b.h
                    if (b.y < targetY - 0.5f) {
                        b.vy += 1280f * dt
                        b.y += b.vy * dt
                        if (b.y >= targetY) {
                            val impactSpeed = b.vy
                            b.y = targetY
                            b.vy = 0f
                            if (impactSpeed > 260f) {
                                b.hp = (b.hp - (impactSpeed - 220f) * 0.08f).coerceAtLeast(1f)
                                spawnDustPuff(b.centerX, b.y + b.h)
                            }
                        }
                    } else {
                        b.y = targetY
                        b.vy = 0f
                    }
                    supportTopY = b.y
                }

                val colHeroes = heroes.filter { it.isPlayer == isPlayerSide && it.col == col && it.alive }
                for (h in colHeroes) {
                    val targetY = supportTopY - h.radius
                    if (h.y < targetY - 0.5f) {
                        h.vy += 1280f * dt
                        h.y += h.vy * dt
                        if (h.y >= targetY) {
                            val fallSpeed = h.vy
                            h.y = targetY
                            h.vy = 0f
                            if (fallSpeed > 320f && !demoMode) {
                                val fallDmg = ((fallSpeed - 280f) * 0.09f).coerceAtMost(35f)
                                h.hp = (h.hp - fallDmg).coerceAtLeast(0f)
                                h.flashTimer = 0.24f
                                floatingTexts.add(
                                    FloatingText(
                                        x = h.x,
                                        y = h.y - 44f,
                                        vy = -54f,
                                        text = "-${fallDmg.toInt()}",
                                        color = 0xFFFF9F1C.toInt(),
                                        life = 0.95f,
                                        maxLife = 0.95f,
                                        textSize = 32f
                                    )
                                )
                            }
                        }
                    } else {
                        h.y = targetY
                        h.vy = 0f
                    }
                }
            }
        }
    }

    private fun isStructureSettled(): Boolean {
        val movingBlock = blocks.any { it.alive && abs(it.vy) > 5f }
        val movingHero = heroes.any { it.alive && abs(it.vy) > 5f }
        return !movingBlock && !movingHero
    }

    private fun advanceTurnOrFinish() {
        val pAlive = heroes.any { it.isPlayer && it.alive }
        val eAlive = heroes.any { !it.isPlayer && it.alive }

        if (!eAlive) {
            phase = TurnPhase.VICTORY
            emitFinished(true)
            return
        }
        if (!pAlive) {
            phase = TurnPhase.DEFEAT
            emitFinished(false)
            return
        }

        if (lastTurnWasPlayer) {
            phase = TurnPhase.AI_THINK
            aiThinkTimer = 0.85f
        } else {
            phase = TurnPhase.PLAYER_AIM
            getActivePlayerHero()
        }
        listener?.onHudChanged()
    }

    private fun emitFinished(victory: Boolean) {
        if (finishedEmitted) return
        finishedEmitted = true
        val goldEarned: Int
        var trophiesEarned = 0
        if (victory) {
            sound.playVictory()
            goldEarned = currentStage.rewardGold + currentStage.levelClearBonusGold
            trophiesEarned = currentStage.rewardTrophies
            storage.gold += goldEarned
            storage.trophies += trophiesEarned
            storage.wins += 1
            storage.markMatchCompleted(currentStage.level, currentStage.match)
            // Advance pointer to next match or next level cleanly
            if (currentStage.match < GameStorage.MATCHES_PER_LEVEL) {
                storage.currentLevel = currentStage.level
                storage.currentMatch = currentStage.match + 1
            } else if (currentStage.level < GameStorage.TOTAL_LEVELS) {
                storage.currentLevel = currentStage.level + 1
                storage.currentMatch = 1
            }
        } else {
            sound.playDefeat()
            goldEarned = (currentStage.rewardGold * 0.25f).toInt().coerceAtLeast(35)
            storage.gold += goldEarned
        }
        listener?.onHudChanged()
        listener?.onBattleFinished(victory, currentStage, goldEarned, trophiesEarned)
    }

    private fun executeEnemyTurn() {
        val aliveEnemies = heroes.filter { !it.isPlayer && it.alive }
        if (aliveEnemies.isEmpty()) {
            advanceTurnOrFinish()
            return
        }

        lastEnemyHeroIdx = (lastEnemyHeroIdx + 1) % aliveEnemies.size
        val shooter = aliveEnemies[lastEnemyHeroIdx]

        if (shooter.type == HeroType.HEALER) {
            val damagedCount = blocks.count { !it.isPlayer && it.alive && it.hp < it.maxHp * 0.72f } +
                aliveEnemies.count { it.hp < it.maxHp * 0.75f }
            if (damagedCount >= 2 && Random.nextFloat() < 0.55f) {
                castHealerAbility(shooter)
                return
            }
        }

        val alivePlayers = heroes.filter { it.isPlayer && it.alive }
        val playerBlocks = blocks.filter { it.isPlayer && it.alive }

        val (targetX, targetY) = if (alivePlayers.isNotEmpty() && (Random.nextFloat() < 0.75f || playerBlocks.isEmpty())) {
            val targetHero = alivePlayers.random()
            targetHero.x to targetHero.y
        } else if (playerBlocks.isNotEmpty()) {
            val tb = playerBlocks.random()
            tb.centerX to tb.centerY
        } else {
            250f to 620f
        }

        val (sx, sy) = getLaunchOrigin(shooter)
        val (vx, vy) = solveBallisticShot(
            startX = sx,
            startY = sy,
            targetX = targetX,
            targetY = targetY,
            gravityMul = shooter.type.gravityMul,
            accuracy = currentStage.aiAccuracy
        )
        launchProjectile(shooter, vx, vy)
    }

    private fun solveBallisticShot(
        startX: Float,
        startY: Float,
        targetX: Float,
        targetY: Float,
        gravityMul: Float,
        accuracy: Float
    ): Pair<Float, Float> {
        val dx = targetX - startX
        val dy = targetY - startY
        val g = GRAVITY * gravityMul
        val wind = currentStage.wind

        val flightTime = (abs(dx) / 690f).coerceIn(1.15f, 1.95f)

        var vx = (dx - 0.5f * wind * flightTime * flightTime) / flightTime
        var vy = (dy - 0.5f * g * flightTime * flightTime) / flightTime

        val spread = (1f - accuracy).coerceIn(0.01f, 0.45f)
        vx += (Random.nextFloat() * 2f - 1f) * 185f * spread
        vy += (Random.nextFloat() * 2f - 1f) * 145f * spread

        val spd = hypot(vx, vy)
        val maxSpd = MAX_LAUNCH_SPEED * 1.10f
        if (spd > maxSpd) {
            val k = maxSpd / spd
            vx *= k
            vy *= k
        }
        return vx to vy
    }

    private fun spawnExplosionParticles(x: Float, y: Float, mainColor: Int, count: Int) {
        val colors = intArrayOf(mainColor, 0xFFFFE066.toInt(), 0xFFFF6B00.toInt(), 0xFFFEF3C7.toInt(), 0xFF475569.toInt())
        for (i in 0 until count) {
            val angle = Random.nextFloat() * (2f * PI.toFloat())
            val speed = 100f + Random.nextFloat() * 400f
            particles.add(
                Particle(
                    x = x,
                    y = y,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed - 110f,
                    size = 7f + Random.nextFloat() * 13f,
                    color = colors[i % colors.size],
                    life = 0.38f + Random.nextFloat() * 0.50f,
                    maxLife = 0.88f,
                    gravity = if (i % 5 == 4) -60f else 540f,
                    isRect = (i % 3 == 0)
                )
            )
        }
    }

    private fun spawnBlockDebris(b: CastleBlock) {
        val col = when (b.material) {
            BlockMaterial.WOOD -> 0xFF9C6631.toInt()
            BlockMaterial.STONE -> 0xFFD9AE73.toInt()
            BlockMaterial.STEEL -> 0xFF64748B.toInt()
        }
        for (i in 0 until 16) {
            particles.add(
                Particle(
                    x = b.centerX + (Random.nextFloat() - 0.5f) * b.w * 0.7f,
                    y = b.centerY + (Random.nextFloat() - 0.5f) * b.h * 0.7f,
                    vx = (Random.nextFloat() - 0.5f) * 380f,
                    vy = -150f - Random.nextFloat() * 280f,
                    size = 9f + Random.nextFloat() * 11f,
                    color = col,
                    life = 0.60f + Random.nextFloat() * 0.48f,
                    maxLife = 1.08f,
                    gravity = 880f,
                    rotation = Random.nextFloat() * 360f,
                    vRot = (Random.nextFloat() - 0.5f) * 460f,
                    isRect = true
                )
            )
        }
    }

    private fun spawnMuzzleBlast(x: Float, y: Float, rightDir: Boolean) {
        val dir = if (rightDir) 1f else -1f
        for (i in 0 until 14) {
            val isFire = i < 7
            particles.add(
                Particle(
                    x = x,
                    y = y,
                    vx = dir * (90f + Random.nextFloat() * 220f),
                    vy = -55f + (Random.nextFloat() - 0.5f) * 140f,
                    size = if (isFire) 9f + Random.nextFloat() * 8f else 11f + Random.nextFloat() * 10f,
                    color = if (isFire) 0xFFFFB703.toInt() else 0xFFE5E7EB.toInt(),
                    life = if (isFire) 0.22f else 0.45f,
                    maxLife = 0.45f,
                    gravity = -50f
                )
            )
        }
    }

    private fun spawnDustPuff(x: Float, y: Float) {
        for (i in 0 until 4) {
            particles.add(
                Particle(
                    x = x + (Random.nextFloat() - 0.5f) * 34f,
                    y = y,
                    vx = (Random.nextFloat() - 0.5f) * 90f,
                    vy = -25f - Random.nextFloat() * 55f,
                    size = 7f + Random.nextFloat() * 8f,
                    color = 0xFFE6C58D.toInt(),
                    life = 0.38f,
                    maxLife = 0.38f,
                    gravity = 90f
                )
            )
        }
    }

    private fun spawnHealBurst(x: Float, y: Float) {
        for (i in 0 until 22) {
            val angle = Random.nextFloat() * (2f * PI.toFloat())
            val r = 20f + Random.nextFloat() * 120f
            particles.add(
                Particle(
                    x = x + cos(angle) * r,
                    y = y + sin(angle) * r,
                    vx = (Random.nextFloat() - 0.5f) * 45f,
                    vy = -95f - Random.nextFloat() * 100f,
                    size = 7f + Random.nextFloat() * 8f,
                    color = if (i % 2 == 0) 0xFF34D399.toInt() else 0xFFA7F3D0.toInt(),
                    life = 0.70f + Random.nextFloat() * 0.35f,
                    maxLife = 1.05f,
                    gravity = -30f
                )
            )
        }
    }

    private fun updateParticles(dt: Float) {
        val it = particles.iterator()
        while (it.hasNext()) {
            val pt = it.next()
            pt.life -= dt
            if (pt.life <= 0f) {
                it.remove()
                continue
            }
            pt.vy += pt.gravity * dt
            pt.x += pt.vx * dt
            pt.y += pt.vy * dt
            pt.rotation += pt.vRot * dt
        }
    }

    private fun updateShockwaves(dt: Float) {
        val it = shockwaves.iterator()
        while (it.hasNext()) {
            val sw = it.next()
            sw.life -= dt
            if (sw.life <= 0f) it.remove()
        }
    }

    private fun updateExplosions(dt: Float) {
        val it = explosions.iterator()
        while (it.hasNext()) {
            val ex = it.next()
            ex.life -= dt
            if (ex.life <= 0f) it.remove()
        }
    }

    private fun updateFloatingTexts(dt: Float) {
        val it = floatingTexts.iterator()
        while (it.hasNext()) {
            val ft = it.next()
            ft.life -= dt
            if (ft.life <= 0f) {
                it.remove()
                continue
            }
            ft.y += ft.vy * dt
        }
    }
}
