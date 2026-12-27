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
 * 2D artillery + block collapse physics engine for Harb Al-Husun.
 */
class BattleEngine(
    private val storage: GameStorage,
    private val sound: SoundEngine
) {
    companion object {
        const val GRAVITY = 780f
        const val MAX_LAUNCH_SPEED = 1140f
        const val MIN_LAUNCH_SPEED = 320f
        const val MAX_PULL_DIST = 210f
    }

    var listener: BattleListener? = null

    var currentStage: StageDef = StageCatalog.getStage(1)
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
    val floatingTexts = mutableListOf<FloatingText>()

    var activePlayerHeroId: Int = -1
        private set
    private var lastEnemyHeroIdx: Int = -1

    // Slingshot aiming state
    var isDraggingAim: Boolean = false
        private set
    var aimStartX: Float = 0f
    var aimStartY: Float = 0f
    var aimCurrentX: Float = 0f
    var aimCurrentY: Float = 0f
    var aimVx: Float = 0f
    var aimVy: Float = 0f

    // Visual effects timers
    var shakeTimer: Float = 0f
    var shakeIntensity: Float = 0f
    var elapsedTime: Float = 0f
    var windOffset: Float = 0f
    var chassisBobPhase: Float = 0f

    private var settleTimer: Float = 0f
    private var aiThinkTimer: Float = 0f
    private var lastTurnWasPlayer: Boolean = true
    private var demoFireTimer: Float = 1.6f
    private var demoSidePlayer: Boolean = true
    private var finishedEmitted: Boolean = false

    val playerHeroes: List<HeroUnit> get() = heroes.filter { it.isPlayer }
    val enemyHeroes: List<HeroUnit> get() = heroes.filter { !it.isPlayer }

    fun getActivePlayerHero(): HeroUnit? {
        val current = heroes.firstOrNull { it.id == activePlayerHeroId && it.isPlayer && it.alive }
        if (current != null) return current
        val fallback = heroes.firstOrNull { it.isPlayer && it.alive }
        activePlayerHeroId = fallback?.id ?: -1
        return fallback
    }

    fun startDemoBackdrop() {
        demoMode = true
        paused = false
        finishedEmitted = false
        currentStage = StageCatalog.getStage(storage.currentStage)
        rebuildFortresses(currentStage)
        phase = TurnPhase.DEMO_IDLE
        demoFireTimer = 1.2f
        demoSidePlayer = true
        isDraggingAim = false
    }

    fun startBattle(stageNumber: Int) {
        demoMode = false
        paused = false
        finishedEmitted = false
        currentStage = StageCatalog.getStage(stageNumber)
        storage.currentStage = currentStage.number
        rebuildFortresses(currentStage)
        phase = TurnPhase.PLAYER_AIM
        lastTurnWasPlayer = true
        isDraggingAim = false
        activePlayerHeroId = heroes.firstOrNull { it.isPlayer && it.alive }?.id ?: -1
        lastEnemyHeroIdx = -1
        listener?.onHudChanged()
    }

    private fun rebuildFortresses(stage: StageDef) {
        blocks.clear()
        heroes.clear()
        projectiles.clear()
        particles.clear()
        floatingTexts.clear()
        shakeTimer = 0f
        shakeIntensity = 0f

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
            idStart = 500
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
        if (demoMode || paused) return

        // Mid-air tap for Tri-Fire split!
        if (phase == TurnPhase.PROJECTILE_FLIGHT) {
            trySplitActiveTriFire()
            return
        }

        if (phase != TurnPhase.PLAYER_AIM) return

        // Tap on an alive player hero to switch active shooter
        val tappedHero = heroes.firstOrNull {
            it.isPlayer && it.alive && hypot(worldX - it.x, worldY - it.y) <= it.radius + 26f
        }
        if (tappedHero != null && tappedHero.id != activePlayerHeroId) {
            selectPlayerHeroById(tappedHero.id)
        }

        // Start slingshot drag anywhere on the arena
        isDraggingAim = true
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
        val pullDist = hypot(aimStartX - aimCurrentX, aimStartY - aimCurrentY)
        if (pullDist < 26f) return

        val shooter = getActivePlayerHero() ?: return
        if (shooter.type == HeroType.HEALER && aimVx < 90f) {
            // Pulling forward/down or aiming gently on self heals own fortress
            castHealerAbility(shooter)
            return
        }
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
        val healAmt = healer.damage * 1.15f
        val ownBlocks = blocks.filter { it.isPlayer == healer.isPlayer && it.alive }
        ownBlocks.forEach { b ->
            val before = b.hp
            b.hp = min(b.maxHp, b.hp + healAmt * 0.9f)
            if (b.hp > before + 2f) {
                b.flashTimer = 0.28f
            }
        }
        val ownHeroes = heroes.filter { it.isPlayer == healer.isPlayer && it.alive }
        ownHeroes.forEach { h ->
            val before = h.hp
            h.hp = min(h.maxHp, h.hp + healAmt * 0.8f)
            if (h.hp > before + 1f) {
                h.flashTimer = 0.30f
                floatingTexts.add(
                    FloatingText(
                        x = h.x,
                        y = h.y - 38f,
                        vy = -52f,
                        text = "+${(h.hp - before).toInt()}",
                        color = 0xFF34D399.toInt(),
                        life = 1.1f,
                        maxLife = 1.1f
                    )
                )
            }
        }
        floatingTexts.add(
            FloatingText(
                x = healer.x,
                y = healer.y - 64f,
                vy = -44f,
                text = Strings.healCast,
                color = 0xFF6EE7B7.toInt(),
                life = 1.25f,
                maxLife = 1.25f,
                textSize = 34f
            )
        )
        spawnHealBurst(healer.x, healer.y)

        lastTurnWasPlayer = healer.isPlayer
        phase = TurnPhase.SETTLING
        settleTimer = 0.75f
        listener?.onHudChanged()
    }

    private fun computeAimVelocity() {
        val shooter = getActivePlayerHero() ?: return
        var dx = aimStartX - aimCurrentX
        var dy = aimStartY - aimCurrentY
        val dist = hypot(dx, dy)
        if (dist < 1f) {
            aimVx = 0f
            aimVy = 0f
            return
        }
        val clamped = dist.coerceAtMost(MAX_PULL_DIST)
        val ratio = clamped / MAX_PULL_DIST
        val nx = dx / dist
        val ny = dy / dist
        val speed = (MIN_LAUNCH_SPEED + (MAX_LAUNCH_SPEED - MIN_LAUNCH_SPEED) * ratio) * shooter.type.projectileSpeedMul
        aimVx = nx * speed
        aimVy = ny * speed
    }

    fun getAimTrajectoryPoints(count: Int = 20): List<Pair<Float, Float>> {
        val shooter = getActivePlayerHero() ?: return emptyList()
        if (!isDraggingAim) return emptyList()
        val pullDist = hypot(aimStartX - aimCurrentX, aimStartY - aimCurrentY)
        if (pullDist < 24f) return emptyList()

        val pts = mutableListOf<Pair<Float, Float>>()
        var px = shooter.x + 20f
        var py = shooter.y - 10f
        var vx = aimVx
        var vy = aimVy
        val g = GRAVITY * shooter.type.gravityMul
        val wind = currentStage.wind
        val step = 0.045f

        for (i in 0 until count) {
            px += vx * step + 0.5f * wind * step * step
            py += vy * step + 0.5f * g * step * step
            vx += wind * step
            vy += g * step
            if (py > StageCatalog.GROUND_Y) break
            pts.add(px to py)
        }
        return pts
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
        floatingTexts.add(
            FloatingText(
                x = p.x,
                y = p.y - 26f,
                vy = -48f,
                text = Strings.splitText,
                color = 0xFFFFB703.toInt(),
                life = 0.95f,
                maxLife = 0.95f,
                textSize = 30f
            )
        )
        spawnExplosionParticles(p.x, p.y, 0xFFFF9F1C.toInt(), 12)

        val baseAngle = atan2(p.vy, p.vx)
        val speed = hypot(p.vx, p.vy) * 1.04f
        val spread = 0.16f // ~9 deg up and down
        val angles = floatArrayOf(baseAngle - spread, baseAngle + spread)
        for (a in angles) {
            projectiles.add(
                Projectile(
                    isPlayer = p.isPlayer,
                    heroType = p.heroType,
                    damage = p.damage * 0.88f,
                    splashRadius = p.splashRadius * 0.85f,
                    x = p.x,
                    y = p.y,
                    vx = cos(a) * speed,
                    vy = sin(a) * speed,
                    radius = 12f,
                    canSplit = false,
                    hasSplit = true
                )
            )
        }
        listener?.onHudChanged()
    }

    private fun launchProjectile(shooter: HeroUnit, vx: Float, vy: Float) {
        val startX = shooter.x + if (shooter.isPlayer) 22f else -22f
        val startY = shooter.y - 10f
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
                HeroType.CRUSHER -> 17f
                HeroType.SNIPER -> 10f
                else -> 14f
            },
            canSplit = (shooter.type == HeroType.TRIFIRE),
            pierceLeft = if (shooter.type == HeroType.SNIPER) 1 else 0
        )
        projectiles.add(p)
        sound.playLaunch(shooter.type)
        spawnMuzzleSmoke(startX, startY, shooter.isPlayer)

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
        chassisBobPhase += dt * 1.8f

        if (shakeTimer > 0f) {
            shakeTimer = (shakeTimer - dt).coerceAtLeast(0f)
        }

        // Hero idle animation & flash fade
        for (h in heroes) {
            h.animPhase += dt * 3.1f
            if (h.flashTimer > 0f) h.flashTimer = (h.flashTimer - dt).coerceAtLeast(0f)
        }
        for (b in blocks) {
            if (b.flashTimer > 0f) b.flashTimer = (b.flashTimer - dt).coerceAtLeast(0f)
        }

        updateProjectiles(dt)
        updateStructureGravity(dt)
        updateParticles(dt)
        updateFloatingTexts(dt)

        if (demoMode) {
            updateDemoLoop(dt)
            return
        }

        when (phase) {
            TurnPhase.PROJECTILE_FLIGHT -> {
                // Enemy AI auto-splits Tri-Fire near apex/descent
                for (p in projectiles.toList()) {
                    if (p.active && !p.isPlayer && p.canSplit && !p.hasSplit && p.vy > 40f && p.x < 680f) {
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
                val (vx, vy) = solveBallisticShot(
                    shooter.x, shooter.y - 10f,
                    target.centerX, target.centerY,
                    shooter.type.gravityMul,
                    0.75f
                )
                // Silent demo shot
                projectiles.add(
                    Projectile(
                        isPlayer = shooter.isPlayer,
                        heroType = shooter.type,
                        damage = shooter.damage * 0.45f,
                        splashRadius = shooter.type.splashRadius * 0.85f,
                        x = shooter.x + if (shooter.isPlayer) 20f else -20f,
                        y = shooter.y - 10f,
                        vx = vx,
                        vy = vy,
                        radius = 13f,
                        canSplit = false
                    )
                )
                demoSidePlayer = !demoSidePlayer
            }
            demoFireTimer = 2.4f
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
                    if (p.trail.size > 18) p.trail.removeAt(0)
                }

                // Out of bounds
                if (p.x < -120f || p.x > StageCatalog.WORLD_W + 120f || p.y < -650f) {
                    p.active = false
                    break
                }

                // Ground impact
                if (p.y + p.radius >= StageCatalog.GROUND_Y) {
                    p.y = StageCatalog.GROUND_Y - p.radius
                    detonateProjectile(p, directHero = null, directBlock = null)
                    p.active = false
                    break
                }

                // Hero hit check (opposing heroes)
                val hitHero = heroes.firstOrNull { h ->
                    h.alive && h.isPlayer != p.isPlayer &&
                        hypot(p.x - h.x, p.y - h.y) <= (p.radius + h.radius)
                }
                if (hitHero != null) {
                    detonateProjectile(p, directHero = hitHero, directBlock = null)
                    if (p.pierceLeft > 0) {
                        p.pierceLeft--
                        p.vx *= 0.82f
                    } else {
                        p.active = false
                    }
                    break
                }

                // Block hit check (opposing blocks)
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
        }
        shakeTimer = if (isHeavy) 0.28f else 0.16f
        shakeIntensity = if (isHeavy) 12f else 6.5f

        val expColor = when (p.heroType) {
            HeroType.SNIPER -> 0xFF34D399.toInt()
            HeroType.TRIFIRE -> 0xFFA855F7.toInt()
            HeroType.HEALER -> 0xFF2DD4BF.toInt()
            HeroType.CRUSHER -> 0xFFF59E0B.toInt()
            HeroType.BOMBER -> 0xFFFF5722.toInt()
        }
        spawnExplosionParticles(p.x, p.y, expColor, if (isHeavy) 24 else 15)

        // Splash & direct damage to opposing blocks
        for (b in blocks) {
            if (!b.alive || b.isPlayer == p.isPlayer) continue
            val dist = hypot(b.centerX - p.x, b.centerY - p.y)
            val isDirect = (b.id == directBlock?.id)
            if (isDirect || dist <= p.splashRadius) {
                val falloff = if (isDirect) 1.0f else (1f - (dist / p.splashRadius) * 0.68f).coerceAtLeast(0.25f)
                var mult = 1.0f
                if (p.heroType == HeroType.CRUSHER && (b.material == BlockMaterial.STONE || b.material == BlockMaterial.STEEL)) {
                    mult = 2.0f
                } else if (p.heroType == HeroType.BOMBER && b.material == BlockMaterial.WOOD) {
                    mult = 1.35f
                }
                val dmg = p.damage * falloff * mult
                b.hp -= dmg
                b.flashTimer = 0.18f
                if (b.hp <= 0f) {
                    b.hp = 0f
                    spawnBlockDebris(b)
                }
            }
        }

        // Splash & direct damage to opposing heroes
        for (h in heroes) {
            if (!h.alive || h.isPlayer == p.isPlayer) continue
            val dist = hypot(h.x - p.x, h.y - p.y)
            val isDirect = (h.id == directHero?.id)
            if (isDirect || dist <= p.splashRadius + h.radius * 0.6f) {
                val falloff = if (isDirect) 1.15f else (1f - (dist / (p.splashRadius + h.radius)) * 0.65f).coerceAtLeast(0.25f)
                val crit = isDirect && p.heroType == HeroType.SNIPER
                val dmg = p.damage * falloff * (if (crit) 1.35f else 1.0f)
                h.hp = (h.hp - dmg).coerceAtLeast(0f)
                h.flashTimer = 0.25f

                if (!demoMode) {
                    floatingTexts.add(
                        FloatingText(
                            x = h.x,
                            y = h.y - 38f,
                            vy = -58f,
                            text = if (crit) "${Strings.critHit} -${dmg.toInt()}" else "-${dmg.toInt()}",
                            color = if (crit) 0xFFFFD166.toInt() else 0xFFFF5A5F.toInt(),
                            life = 1.1f,
                            maxLife = 1.1f,
                            textSize = if (crit) 34f else 28f
                        )
                    )
                }
                if (!h.alive) {
                    spawnExplosionParticles(h.x, h.y, h.type.accentColor, 18)
                }
            }
        }
    }

    /**
     * Vertical column gravity collapse: when lower blocks break, upper blocks & heroes drop onto the surface below.
     */
    private fun updateStructureGravity(dt: Float) {
        val sides = booleanArrayOf(true, false)
        for (isPlayerSide in sides) {
            for (col in 0 until StageCatalog.COLS) {
                val colBlocks = blocks
                    .filter { it.isPlayer == isPlayerSide && it.col == col && it.alive }
                    .sortedByDescending { it.y } // bottom-most first (larger y = lower on screen)

                var supportTopY = StageCatalog.DECK_Y
                for (b in colBlocks) {
                    val targetY = supportTopY - b.h
                    if (b.y < targetY - 0.5f) {
                        b.vy += 1250f * dt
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

                // Heroes standing on this column
                val colHeroes = heroes.filter { it.isPlayer == isPlayerSide && it.col == col && it.alive }
                for (h in colHeroes) {
                    val targetY = supportTopY - h.radius
                    if (h.y < targetY - 0.5f) {
                        h.vy += 1250f * dt
                        h.y += h.vy * dt
                        if (h.y >= targetY) {
                            val fallSpeed = h.vy
                            h.y = targetY
                            h.vy = 0f
                            if (fallSpeed > 320f && !demoMode) {
                                val fallDmg = ((fallSpeed - 280f) * 0.09f).coerceAtMost(35f)
                                h.hp = (h.hp - fallDmg).coerceAtLeast(0f)
                                h.flashTimer = 0.22f
                                floatingTexts.add(
                                    FloatingText(
                                        x = h.x,
                                        y = h.y - 34f,
                                        vy = -50f,
                                        text = "-${fallDmg.toInt()}",
                                        color = 0xFFFF9F1C.toInt(),
                                        life = 0.9f,
                                        maxLife = 0.9f,
                                        textSize = 26f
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
            // Auto-ensure an alive hero is selected
            getActivePlayerHero()
        }
        listener?.onHudChanged()
    }

    private fun emitFinished(victory: Boolean) {
        if (finishedEmitted) return
        finishedEmitted = true
        var goldEarned = 0
        var trophiesEarned = 0
        if (victory) {
            sound.playVictory()
            goldEarned = currentStage.rewardGold
            trophiesEarned = currentStage.rewardTrophies
            storage.gold += goldEarned
            storage.trophies += trophiesEarned
            storage.wins += 1
            if (currentStage.number >= storage.unlockedStage && currentStage.number < 10) {
                storage.unlockedStage = currentStage.number + 1
            }
        } else {
            sound.playDefeat()
            goldEarned = (currentStage.rewardGold * 0.25f).toInt().coerceAtLeast(30)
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

        // Cycle through alive enemy heroes
        lastEnemyHeroIdx = (lastEnemyHeroIdx + 1) % aliveEnemies.size
        val shooter = aliveEnemies[lastEnemyHeroIdx]

        // If enemy has a Healer and allies/blocks are damaged, heal 45% of the time
        if (shooter.type == HeroType.HEALER) {
            val damagedCount = blocks.count { !it.isPlayer && it.alive && it.hp < it.maxHp * 0.72f } +
                aliveEnemies.count { it.hp < it.maxHp * 0.75f }
            if (damagedCount >= 2 && Random.nextFloat() < 0.55f) {
                castHealerAbility(shooter)
                return
            }
        }

        // Pick a player target (prefer alive player heroes, sometimes front shield block)
        val alivePlayers = heroes.filter { it.isPlayer && it.alive }
        val playerBlocks = blocks.filter { it.isPlayer && it.alive }

        val (targetX, targetY) = if (alivePlayers.isNotEmpty() && (Random.nextFloat() < 0.75f || playerBlocks.isEmpty())) {
            val targetHero = alivePlayers.random()
            targetHero.x to targetHero.y
        } else if (playerBlocks.isNotEmpty()) {
            val tb = playerBlocks.random()
            tb.centerX to tb.centerY
        } else {
            240f to 620f
        }

        val (vx, vy) = solveBallisticShot(
            startX = shooter.x - 22f,
            startY = shooter.y - 10f,
            targetX = targetX,
            targetY = targetY,
            gravityMul = shooter.type.gravityMul,
            accuracy = currentStage.aiAccuracy
        )
        launchProjectile(shooter, vx, vy)
    }

    /**
     * Analytically solves ballistic velocity (vx, vy) including desert wind acceleration,
     * with controlled inaccuracy spread scaled by stage difficulty.
     */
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

        // Choose a pleasing high-arc flight time proportional to horizontal distance
        val flightTime = (abs(dx) / 680f).coerceIn(1.25f, 2.05f)

        var vx = (dx - 0.5f * wind * flightTime * flightTime) / flightTime
        var vy = (dy - 0.5f * g * flightTime * flightTime) / flightTime

        // Apply inaccuracy jitter based on stage AI accuracy (0.55..0.95)
        val spread = (1f - accuracy).coerceIn(0.03f, 0.45f)
        val jitterVx = (Random.nextFloat() * 2f - 1f) * 190f * spread
        val jitterVy = (Random.nextFloat() * 2f - 1f) * 150f * spread
        vx += jitterVx
        vy += jitterVy

        // Clamp total velocity so shots stay fair
        val spd = hypot(vx, vy)
        val maxSpd = MAX_LAUNCH_SPEED * 1.12f
        if (spd > maxSpd) {
            val k = maxSpd / spd
            vx *= k
            vy *= k
        }
        return vx to vy
    }

    private fun spawnExplosionParticles(x: Float, y: Float, mainColor: Int, count: Int) {
        val colors = intArrayOf(mainColor, 0xFFFFD166.toInt(), 0xFFFF7A00.toInt(), 0xFFE5E7EB.toInt())
        for (i in 0 until count) {
            val angle = Random.nextFloat() * (2f * PI.toFloat())
            val speed = 80f + Random.nextFloat() * 340f
            particles.add(
                Particle(
                    x = x,
                    y = y,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed - 90f,
                    size = 5f + Random.nextFloat() * 9f,
                    color = colors[i % colors.size],
                    life = 0.35f + Random.nextFloat() * 0.45f,
                    maxLife = 0.8f,
                    gravity = 520f,
                    isRect = (i % 3 == 0)
                )
            )
        }
    }

    private fun spawnBlockDebris(b: CastleBlock) {
        val col = when (b.material) {
            BlockMaterial.WOOD -> 0xFF9C6631.toInt()
            BlockMaterial.STONE -> 0xFFD4A76A.toInt()
            BlockMaterial.STEEL -> 0xFF64748B.toInt()
        }
        for (i in 0 until 12) {
            particles.add(
                Particle(
                    x = b.centerX + (Random.nextFloat() - 0.5f) * b.w * 0.7f,
                    y = b.centerY + (Random.nextFloat() - 0.5f) * b.h * 0.7f,
                    vx = (Random.nextFloat() - 0.5f) * 320f,
                    vy = -120f - Random.nextFloat() * 240f,
                    size = 7f + Random.nextFloat() * 9f,
                    color = col,
                    life = 0.55f + Random.nextFloat() * 0.45f,
                    maxLife = 1.0f,
                    gravity = 840f,
                    rotation = Random.nextFloat() * 360f,
                    vRot = (Random.nextFloat() - 0.5f) * 420f,
                    isRect = true
                )
            )
        }
    }

    private fun spawnMuzzleSmoke(x: Float, y: Float, rightDir: Boolean) {
        val dir = if (rightDir) 1f else -1f
        for (i in 0 until 8) {
            particles.add(
                Particle(
                    x = x,
                    y = y,
                    vx = dir * (60f + Random.nextFloat() * 140f),
                    vy = -40f + (Random.nextFloat() - 0.5f) * 100f,
                    size = 7f + Random.nextFloat() * 8f,
                    color = 0xFFD6D3D1.toInt(),
                    life = 0.3f + Random.nextFloat() * 0.25f,
                    maxLife = 0.55f,
                    gravity = -40f
                )
            )
        }
    }

    private fun spawnDustPuff(x: Float, y: Float) {
        for (i in 0 until 5) {
            particles.add(
                Particle(
                    x = x + (Random.nextFloat() - 0.5f) * 34f,
                    y = y,
                    vx = (Random.nextFloat() - 0.5f) * 90f,
                    vy = -25f - Random.nextFloat() * 55f,
                    size = 5f + Random.nextFloat() * 6f,
                    color = 0xFFE6C58D.toInt(),
                    life = 0.35f,
                    maxLife = 0.35f,
                    gravity = 120f
                )
            )
        }
    }

    private fun spawnHealBurst(x: Float, y: Float) {
        for (i in 0 until 18) {
            val angle = Random.nextFloat() * (2f * PI.toFloat())
            val r = 20f + Random.nextFloat() * 110f
            particles.add(
                Particle(
                    x = x + cos(angle) * r,
                    y = y + sin(angle) * r,
                    vx = (Random.nextFloat() - 0.5f) * 40f,
                    vy = -90f - Random.nextFloat() * 90f,
                    size = 6f + Random.nextFloat() * 7f,
                    color = if (i % 2 == 0) 0xFF34D399.toInt() else 0xFFA7F3D0.toInt(),
                    life = 0.65f + Random.nextFloat() * 0.35f,
                    maxLife = 1.0f,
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
