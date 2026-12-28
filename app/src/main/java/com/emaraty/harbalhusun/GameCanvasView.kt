package com.emaraty.harbalhusun

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-bleed 60 FPS AAA sprite-rendered battlefield view (v3.0).
 * Features:
 * - Hand-painted panoramic Arabian desert arenas
 * - Rolling gilded-ram siege wagons with elastic hit wobble & contact shadows
 * - Hand-painted castle blocks, turquoise-gold crescent dome, & warm night lantern glows
 * - 5 illustrated Arabian warriors with breathing bob, recoil squash/stretch, & spotlight
 * - Animated rotating brass cannons + painted projectiles (bomb, molten boulder, comet fireball)
 * - Expanding hand-painted cartoon explosion cloud bursts + shockwaves + debris + smoke
 * - Subtle cinematic impact camera zoom + drifting desert dust motes / fireflies
 * - 100% foldable-safe dynamic viewport (21:9 phones AND Samsung Galaxy Z Fold inner displays)
 */
class GameCanvasView(
    context: Context,
    val engine: BattleEngine,
    private val assets: GameAssets
) : View(context) {

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val alphaBmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val flashBmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        val cm = ColorMatrix(
            floatArrayOf(
                1.45f, 0f, 0f, 0f, 115f,
                0f, 1.45f, 0f, 0f, 115f,
                0f, 0f, 1.45f, 0f, 115f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        colorFilter = ColorMatrixColorFilter(cm)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val textOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeWidth = 7f
        color = 0xEE120A04.toInt()
    }
    private val path = Path()
    private val rectF = RectF()
    private val srcRect = Rect()

    private var lastFrameMs: Long = SystemClock.uptimeMillis()
    private var running: Boolean = true

    private var worldScale: Float = 1f
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f
    private var cachedW: Int = -1
    private var cachedH: Int = -1

    // Ambient living desert particles (golden dust motes / glowing fireflies at night)
    private val ambientMotes = Array(26) { i ->
        FloatArray(4).apply {
            this[0] = ((i * 97 + 31) % 100) / 100f // x frac
            this[1] = 0.15f + ((i * 53 + 17) % 72) / 100f // y frac
            this[2] = 2.2f + (i % 4) * 1.3f // radius
            this[3] = i * 0.85f // phase
        }
    }

    fun resumeLoop() {
        running = true
        lastFrameMs = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    fun pauseLoop() {
        running = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recomputeViewport(w, h)
    }

    private fun recomputeViewport(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        cachedW = w
        cachedH = h
        val wf = w.toFloat()
        val hf = h.toFloat()
        worldScale = min(wf / 1560f, hf / 860f)
        offsetX = (wf - StageCatalog.WORLD_W * worldScale) * 0.5f
        val aspect = wf / hf
        val desiredGroundScreenY = if (aspect < 1.55f) hf * 0.80f else hf * 0.84f
        offsetY = desiredGroundScreenY - StageCatalog.GROUND_Y * worldScale
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (engine.demoMode || engine.paused) return false
        val wx = (event.x - offsetX) / worldScale
        val wy = (event.y - offsetY) / worldScale

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                engine.onTouchDown(wx, wy)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                engine.onTouchMove(wx, wy)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                engine.onTouchUp()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        try {
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameMs) / 1000f).coerceIn(0.001f, 0.05f)
            lastFrameMs = now

            engine.update(dt)

            val w = width
            val h = height
            if (w <= 0 || h <= 0) return
            if (cachedW != w || cachedH != h) {
                recomputeViewport(w, h)
            }

            // 1. Full-bleed hand-painted Arabian Desert Arena Background
            drawPaintedBackdrop(canvas, w.toFloat(), h.toFloat(), engine.currentStage.theme)

            // 2. Ambient atmospheric motes / sunbeams / night fireflies
            drawAmbientAtmosphere(canvas, w.toFloat(), h.toFloat(), engine.currentStage.theme)

            // 3. World-space battlefield with subtle cinematic camera zoom + shake
            canvas.save()
            var shakeX = 0f
            var shakeY = 0f
            if (engine.shakeTimer > 0f) {
                val mag = engine.shakeIntensity * (engine.shakeTimer / 0.34f).coerceAtMost(1f)
                shakeX = sin(engine.elapsedTime * 82f) * mag
                shakeY = cos(engine.elapsedTime * 68f) * mag
            }

            val z = engine.cameraZoom
            val pivotScreenX = offsetX + engine.cameraFocusX * worldScale
            val pivotScreenY = offsetY + (StageCatalog.GROUND_Y - 180f) * worldScale
            if (abs(z - 1f) > 0.002f) {
                canvas.scale(z, z, pivotScreenX, pivotScreenY)
            }

            canvas.translate(offsetX + shakeX * worldScale, offsetY + shakeY * worldScale)
            canvas.scale(worldScale, worldScale)

            drawWindDustStreaks(canvas)

            // Smooth rolling entrance offset
            val easeInv = 1f - engine.introProgress
            val slideDist = easeInv * easeInv * 360f

            // Player side fortress (slides in from left + elastic hit wobble)
            canvas.save()
            val pWobbleAngle = sin(engine.elapsedTime * 42f) * engine.playerCastleWobble * 2.6f
            canvas.translate(-slideDist, 0f)
            canvas.rotate(pWobbleAngle, StageCatalog.PLAYER_BASE_X + 164f, StageCatalog.GROUND_Y)
            drawSiegeWagon(canvas, isPlayer = true)
            drawBlocks(canvas, isPlayer = true)
            drawMountedCannon(canvas, isPlayer = true)
            drawHeroes(canvas, isPlayer = true)
            canvas.restore()

            // Enemy side fortress (slides in from right + elastic hit wobble)
            canvas.save()
            val eWobbleAngle = sin(engine.elapsedTime * 42f) * engine.enemyCastleWobble * 2.6f
            canvas.translate(slideDist, 0f)
            canvas.rotate(eWobbleAngle, StageCatalog.ENEMY_BASE_X + 164f, StageCatalog.GROUND_Y)
            drawSiegeWagon(canvas, isPlayer = false)
            drawBlocks(canvas, isPlayer = false)
            drawMountedCannon(canvas, isPlayer = false)
            drawHeroes(canvas, isPlayer = false)
            canvas.restore()

            drawAimTrajectoryAndReticle(canvas)
            drawProjectiles(canvas)
            drawShockwaves(canvas)
            drawPaintedExplosions(canvas)
            drawParticles(canvas)
            drawFloatingTexts(canvas)

            canvas.restore()
        } catch (_: Throwable) {
        }

        if (running) {
            postInvalidateOnAnimation()
        }
    }

    private var cachedMoodIdx: Int = -1
    private val bgMoodPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun getBgPaintForMood(moodIndex: Int): Paint {
        if (cachedMoodIdx == moodIndex) return bgMoodPaint
        cachedMoodIdx = moodIndex
        // 10 distinct atmospheric color/lighting grades so every level 1..50 has its own visual identity!
        val cm: ColorMatrix? = when (moodIndex % 10) {
            0 -> null // Pure original painted palette
            1 -> ColorMatrix(floatArrayOf(1.12f,0f,0f,0f,14f, 0f,1.02f,0f,0f,6f, 0f,0f,0.88f,0f,-6f, 0f,0f,0f,1f,0f)) // Golden Dawn
            2 -> ColorMatrix(floatArrayOf(1.18f,0f,0f,0f,18f, 0f,0.86f,0f,0f,-4f, 0f,0f,0.82f,0f,-8f, 0f,0f,0f,1f,0f)) // Crimson Dusk
            3 -> ColorMatrix(floatArrayOf(0.86f,0f,0f,0f,-6f, 0f,1.08f,0f,0f,10f, 0f,0f,1.06f,0f,8f, 0f,0f,0f,1f,0f)) // Emerald Oasis
            4 -> ColorMatrix(floatArrayOf(0.95f,0f,0f,0f,6f, 0f,0.84f,0f,0f,-6f, 0f,0f,1.22f,0f,18f, 0f,0f,0f,1f,0f)) // Royal Violet Twilight
            5 -> ColorMatrix(floatArrayOf(1.10f,0f,0f,0f,12f, 0f,1.06f,0f,0f,10f, 0f,0f,0.96f,0f,0f, 0f,0f,0f,1f,0f)) // Blazing Sunburst
            6 -> ColorMatrix(floatArrayOf(1.14f,0f,0f,0f,12f, 0f,0.96f,0f,0f,4f, 0f,0f,0.74f,0f,-14f, 0f,0f,0f,1f,0f)) // Amber Sandstorm
            7 -> ColorMatrix(floatArrayOf(0.80f,0f,0f,0f,-10f, 0f,0.94f,0f,0f,2f, 0f,0f,1.20f,0f,16f, 0f,0f,0f,1f,0f)) // Moonlit Sapphire
            8 -> ColorMatrix(floatArrayOf(0.92f,0f,0f,0f,8f, 0f,0.82f,0f,0f,-8f, 0f,0f,0.82f,0f,-8f, 0f,0f,0f,1f,0f)) // Volcanic Ash
            else -> ColorMatrix(floatArrayOf(1.16f,0f,0f,0f,16f, 0f,1.05f,0f,0f,8f, 0f,0f,1.08f,0f,10f, 0f,0f,0f,1f,0f)) // Imperial Radiance
        }
        bgMoodPaint.colorFilter = if (cm != null) ColorMatrixColorFilter(cm) else null
        return bgMoodPaint
    }

    private fun drawPaintedBackdrop(canvas: Canvas, w: Float, h: Float, theme: ArenaTheme) {
        val st = engine.currentStage
        val bg = assets.getBackground(theme, st.mirrorBg)
        val scale = maxOf(w / bg.width.toFloat(), h / bg.height.toFloat())
        val drawW = bg.width * scale
        val drawH = bg.height * scale
        val left = (w - drawW) * 0.5f
        val groundScreenY = offsetY + StageCatalog.GROUND_Y * worldScale
        val idealTop = groundScreenY - drawH * 0.84f
        val top = idealTop.coerceIn(h - drawH, 0f)

        srcRect.set(0, 0, bg.width, bg.height)
        rectF.set(left, top, left + drawW, top + drawH)
        canvas.drawBitmap(bg, srcRect, rectF, getBgPaintForMood(st.moodIndex))
    }

    private fun drawAmbientAtmosphere(canvas: Canvas, w: Float, h: Float, theme: ArenaTheme) {
        val t = engine.elapsedTime
        val weather = engine.currentStage.weather
        val isNight = (theme == ArenaTheme.ARABIAN_NIGHT)

        if (!isNight && weather != WeatherEffect.DESERT_RAIN) {
            val glowX = if (engine.currentStage.mirrorBg) w * 0.66f else w * 0.36f
            val glowY = h * 0.30f
            val beamColor = when (weather) {
                WeatherEffect.VOLCANIC_EMBERS -> 0x2AFF5722
                WeatherEffect.SANDSTORM -> 0x2CE67E22
                else -> 0x26FFE082
            }
            paint.shader = RadialGradient(
                glowX, glowY, w * 0.44f,
                beamColor, 0x00FFE082, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(glowX, glowY, w * 0.44f, paint)
            paint.shader = null
        }

        when (weather) {
            WeatherEffect.DESERT_RAIN -> {
                // Slanted dramatic desert storm rain + occasional distant lightning flash!
                strokePaint.color = 0x77CBE8FF
                strokePaint.strokeWidth = 2.2f
                val windDir = if (engine.currentStage.wind >= 0) 1f else -1f
                for (i in 0 until 26) {
                    val rx = (((i * 97f + t * (210f * windDir)) % w) + w) % w
                    val ry = ((i * 73f + t * 620f) % h)
                    canvas.drawLine(rx, ry, rx + 14f * windDir, ry + 32f, strokePaint)
                }
                val flashWave = sin(t * 0.85f) * sin(t * 7.3f)
                if (flashWave > 0.965f) {
                    paint.color = 0x28E0F2FE
                    canvas.drawRect(0f, 0f, w, h, paint)
                }
            }
            WeatherEffect.VOLCANIC_EMBERS -> {
                // Rising glowing volcanic embers & heat sparks
                for (m in ambientMotes) {
                    val ex = ((m[0] * w + sin(t * 1.8f + m[3]) * 36f + t * engine.currentStage.wind * 0.3f) % w + w) % w
                    val ey = (((m[1] * h - t * 55f) % h) + h) % h
                    val pulse = 0.55f + 0.45f * sin(t * 5f + m[3])
                    val rad = m[2] * worldScale.coerceAtLeast(0.75f)
                    paint.color = Color.argb((pulse * 120).toInt(), 255, 87, 34)
                    canvas.drawCircle(ex, ey, rad * 2.2f, paint)
                    paint.color = Color.argb((pulse * 240).toInt(), 255, 224, 102)
                    canvas.drawCircle(ex, ey, rad, paint)
                }
            }
            WeatherEffect.SANDSTORM -> {
                // Swirling sandy haze & blowing golden sand grains
                paint.color = 0x1AE89C4B
                canvas.drawRect(0f, 0f, w, h, paint)
                val dir = if (engine.currentStage.wind >= 0) 1f else -1f
                for (m in ambientMotes) {
                    val sx = (((m[0] * w + t * 240f * dir) % w) + w) % w
                    val sy = m[1] * h + sin(t * 3.5f + m[3]) * 20f
                    paint.color = 0xAAFFE4B5.toInt()
                    canvas.drawCircle(sx, sy, m[2] * 0.9f, paint)
                }
            }
            WeatherEffect.FIREFLIES -> {
                for (m in ambientMotes) {
                    val fx = ((m[0] * w + t * 14f + sin(t + m[3]) * 22f) % w + w) % w
                    val fy = m[1] * h + cos(t * 0.9f + m[3]) * 16f
                    val pulse = 0.45f + 0.55f * sin(t * 2.6f + m[3])
                    val rad = m[2] * worldScale.coerceAtLeast(0.7f)
                    paint.color = Color.argb((pulse * 115).toInt(), 110, 231, 183)
                    canvas.drawCircle(fx, fy, rad * 2.4f, paint)
                    paint.color = Color.argb((pulse * 235).toInt(), 255, 245, 190)
                    canvas.drawCircle(fx, fy, rad, paint)
                }
            }
            WeatherEffect.GOLDEN_DUST -> {
                for (m in ambientMotes) {
                    val driftX = ((m[0] * w + t * (12f + engine.currentStage.wind * 0.25f) + sin(t + m[3]) * 18f) % w + w) % w
                    val driftY = m[1] * h + cos(t * 0.9f + m[3]) * 14f
                    val pulse = 0.45f + 0.55f * sin(t * 2.4f + m[3])
                    val rad = m[2] * worldScale.coerceAtLeast(0.7f)
                    paint.color = Color.argb((pulse * 135).toInt(), 255, 236, 175)
                    canvas.drawCircle(driftX, driftY, rad, paint)
                }
            }
        }
    }

    private fun drawWindDustStreaks(canvas: Canvas) {
        val wind = engine.currentStage.wind
        if (abs(wind) < 8f) return
        val dir = if (wind > 0) 1f else -1f
        val alpha = ((abs(wind) / 120f) * 140f).toInt().coerceIn(45, 145)
        strokePaint.color = Color.argb(alpha, 255, 244, 210)
        strokePaint.strokeWidth = 3.2f

        for (i in 0 until 8) {
            val baseX = ((i * 230f + engine.windOffset * (1.2f + (i % 3) * 0.35f)) % StageCatalog.WORLD_W + StageCatalog.WORLD_W) % StageCatalog.WORLD_W
            val y = 165f + i * 74f
            val len = (48f + abs(wind) * 0.65f) * dir
            canvas.drawLine(baseX, y, baseX + len, y + sin(engine.elapsedTime * 2.4f + i) * 6f, strokePaint)
        }
    }

    private fun drawSiegeWagon(canvas: Canvas, isPlayer: Boolean) {
        val baseX = if (isPlayer) StageCatalog.PLAYER_BASE_X else StageCatalog.ENEMY_BASE_X
        val totalW = StageCatalog.COLS * StageCatalog.BLOCK_W

        // Ground contact shadow beneath rolling siege wagon
        paint.color = 0x85160A04.toInt()
        rectF.set(baseX - 42f, StageCatalog.GROUND_Y - 12f, baseX + totalW + 50f, StageCatalog.GROUND_Y + 24f)
        canvas.drawOval(rectF, paint)

        val wagon = if (isPlayer) assets.wagonRight else assets.wagonLeft
        val wagonTop = StageCatalog.DECK_Y - 22f
        val wagonBot = StageCatalog.GROUND_Y + 8f
        val leftPad = if (isPlayer) 26f else 66f
        val rightPad = if (isPlayer) 66f else 26f
        val bob = sin(engine.chassisBobPhase + if (isPlayer) 0f else 1.7f) * 1.4f

        srcRect.set(0, 0, wagon.width, wagon.height)
        rectF.set(baseX - leftPad, wagonTop + bob, baseX + totalW + rightPad, wagonBot + bob)
        canvas.drawBitmap(wagon, srcRect, rectF, bmpPaint)

        // Waving team banner pole behind fortress
        val poleX = if (isPlayer) baseX - 18f else baseX + totalW + 18f
        val poleTopY = StageCatalog.DECK_Y - 155f
        strokePaint.color = 0xFFE8C166.toInt()
        strokePaint.strokeWidth = 5f
        canvas.drawLine(poleX, StageCatalog.DECK_Y - 8f, poleX, poleTopY, strokePaint)
        paint.color = 0xFFFFD166.toInt()
        canvas.drawCircle(poleX, poleTopY, 7f, paint)

        val flagDir = if (isPlayer) -1f else 1f
        val wave = sin(engine.elapsedTime * 5.8f + if (isPlayer) 0f else 2f) * 7.5f
        paint.color = if (isPlayer) 0xFF10B981.toInt() else 0xFFDC2626.toInt()
        path.reset()
        path.moveTo(poleX, poleTopY + 6f)
        path.quadTo(poleX + flagDir * 30f, poleTopY + 2f + wave, poleX + flagDir * 62f, poleTopY + 17f + wave)
        path.lineTo(poleX + flagDir * 46f, poleTopY + 29f + wave * 0.6f)
        path.lineTo(poleX + flagDir * 62f, poleTopY + 42f + wave)
        path.quadTo(poleX + flagDir * 30f, poleTopY + 40f, poleX, poleTopY + 42f)
        path.close()
        canvas.drawPath(path, paint)
        strokePaint.color = 0xFFFFE57F.toInt()
        strokePaint.strokeWidth = 2.2f
        canvas.drawPath(path, strokePaint)
    }

    private fun drawBlocks(canvas: Canvas, isPlayer: Boolean) {
        val isNight = (engine.currentStage.theme == ArenaTheme.ARABIAN_NIGHT)
        for (b in engine.blocks) {
            if (!b.alive || b.isPlayer != isPlayer) continue
            val hpRatio = (b.hp / b.maxHp).coerceIn(0f, 1f)
            val bmp = assets.getBlock(b.material)
            val p = if (b.flashTimer > 0f) flashBmpPaint else bmpPaint

            // Subtle drop shadow grounding each block
            paint.color = 0x44000000
            canvas.drawRect(b.x + 2f, b.y + b.h - 4f, b.x + b.w - 2f, b.y + b.h + 4f, paint)

            srcRect.set(0, 0, bmp.width, bmp.height)
            rectF.set(b.x - 2f, b.y - 3f, b.x + b.w + 2f, b.y + b.h + 2f)
            canvas.drawBitmap(bmp, srcRect, rectF, p)

            // Warm flickering lantern glow inside sandstone arch windows at night!
            if (isNight && b.material == BlockMaterial.STONE) {
                val flick = 0.78f + 0.22f * sin(engine.elapsedTime * 7f + b.id)
                paint.shader = RadialGradient(
                    b.centerX, b.centerY + 4f, 36f,
                    Color.argb((flick * 125).toInt(), 255, 200, 75),
                    0x00FFC84B, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(b.centerX, b.centerY + 4f, 36f, paint)
                paint.shader = null
            }

            if (b.isRoofDome) {
                val dome = assets.roofDome
                val domeW = b.w * 1.14f
                val domeH = domeW * (dome.height.toFloat() / dome.width.toFloat())
                srcRect.set(0, 0, dome.width, dome.height)
                rectF.set(
                    b.centerX - domeW * 0.5f,
                    b.y - domeH + 14f,
                    b.centerX + domeW * 0.5f,
                    b.y + 14f
                )
                canvas.drawBitmap(dome, srcRect, rectF, p)
            }

            // Battle-damage cracks + scorch embers on weakened blocks
            if (hpRatio < 0.72f) {
                strokePaint.color = 0xEE180D05.toInt()
                strokePaint.strokeWidth = 3.2f
                canvas.drawLine(b.x + 14f, b.y + 12f, b.centerX + 2f, b.centerY + 4f, strokePaint)
                canvas.drawLine(b.centerX + 2f, b.centerY + 4f, b.x + b.w - 16f, b.y + b.h - 16f, strokePaint)
            }
            if (hpRatio < 0.42f) {
                strokePaint.color = 0xFF0F0602.toInt()
                strokePaint.strokeWidth = 3.8f
                canvas.drawLine(b.x + b.w - 14f, b.y + 14f, b.centerX - 4f, b.centerY + 2f, strokePaint)
                canvas.drawLine(b.centerX - 4f, b.centerY + 2f, b.x + 12f, b.y + b.h - 12f, strokePaint)
                paint.color = 0x48FF3D00
                canvas.drawRect(b.x + 3f, b.y + 3f, b.x + b.w - 3f, b.y + b.h - 3f, paint)
            }
        }
    }

    private fun drawMountedCannon(canvas: Canvas, isPlayer: Boolean) {
        val (cx, cy) = if (isPlayer) engine.getPlayerCannonOrigin() else engine.getEnemyCannonOrigin()
        val recoil = if (isPlayer) engine.playerCannonRecoil else engine.enemyCannonRecoil
        val angleDeg = if (isPlayer) engine.playerCannonAngleDeg else -engine.enemyCannonAngleDeg
        val cannonBmp = if (isPlayer) assets.cannonRight else assets.cannonLeft

        // Contact shadow under cannon
        paint.color = 0x66000000
        canvas.drawOval(cx - 34f, cy + 16f, cx + 34f, cy + 30f, paint)

        canvas.save()
        val kickX = (if (isPlayer) -1f else 1f) * recoil * 15f
        canvas.translate(cx + kickX, cy)
        val rot = (angleDeg + (if (isPlayer) 26f else -26f)).coerceIn(-38f, 38f)
        canvas.rotate(rot * 0.55f)

        val cw = 98f
        val ch = cw * (cannonBmp.height.toFloat() / cannonBmp.width.toFloat())
        srcRect.set(0, 0, cannonBmp.width, cannonBmp.height)
        rectF.set(-cw * 0.5f, -ch * 0.55f, cw * 0.5f, ch * 0.45f)
        canvas.drawBitmap(cannonBmp, srcRect, rectF, bmpPaint)
        canvas.restore()
    }

    private fun drawHeroes(canvas: Canvas, isPlayer: Boolean) {
        val activePlayerId = if (!engine.demoMode && engine.phase == TurnPhase.PLAYER_AIM) {
            engine.getActivePlayerHero()?.id ?: -1
        } else -1

        for (h in engine.heroes) {
            if (!h.alive || h.isPlayer != isPlayer) continue
            val bob = sin(h.animPhase) * 3.2f
            val cx = h.x
            val cy = h.y + bob

            // Grounding contact shadow beneath hero's boots
            paint.color = 0x77120904
            canvas.drawOval(cx - 32f, h.y + h.radius - 7f, cx + 32f, h.y + h.radius + 9f, paint)

            // Subtle shimmering golden-turquoise aura for summoned reinforcement champion
            if (h.isReinforcement) {
                val auraPulse = 1f + 0.10f * sin(engine.elapsedTime * 5.2f)
                paint.color = 0x4434D399
                canvas.drawOval(cx - 38f * auraPulse, h.y + h.radius - 9f, cx + 38f * auraPulse, h.y + h.radius + 11f, paint)
            }

            // Active player hero golden selection aura & pointer
            if (h.id == activePlayerId) {
                val pulse = 1f + 0.12f * sin(engine.elapsedTime * 6.5f)
                paint.color = 0x55FFD166
                canvas.drawOval(cx - 42f * pulse, h.y + h.radius - 10f, cx + 42f * pulse, h.y + h.radius + 10f, paint)
                strokePaint.color = 0xFFFFE57F.toInt()
                strokePaint.strokeWidth = 4f
                canvas.drawOval(cx - 42f * pulse, h.y + h.radius - 10f, cx + 42f * pulse, h.y + h.radius + 10f, strokePaint)

                val ay = cy - 70f + sin(engine.elapsedTime * 7.5f) * 5f
                paint.color = 0xFFFFE57F.toInt()
                path.reset()
                path.moveTo(cx - 14f, ay - 13f)
                path.lineTo(cx + 14f, ay - 13f)
                path.lineTo(cx, ay + 4f)
                path.close()
                canvas.drawPath(path, paint)
                strokePaint.color = 0xFF7C2D12.toInt()
                strokePaint.strokeWidth = 2.6f
                canvas.drawPath(path, strokePaint)
            }

            val bmp = assets.getHero(h.type, facingRight = h.isPlayer)
            val p = if (h.flashTimer > 0f) flashBmpPaint else bmpPaint

            val recoilScaleX = 1f + h.recoilTimer * 0.45f
            val recoilScaleY = 1f - h.recoilTimer * 0.30f
            val spriteH = 96f * recoilScaleY
            val spriteW = spriteH * (bmp.width.toFloat() / bmp.height.toFloat()) * recoilScaleX

            srcRect.set(0, 0, bmp.width, bmp.height)
            rectF.set(
                cx - spriteW * 0.5f,
                cy + h.radius - spriteH + 4f,
                cx + spriteW * 0.5f,
                cy + h.radius + 4f
            )
            canvas.drawBitmap(bmp, srcRect, rectF, p)

            // Crisp Framed HP Bar above hero
            val barW = 68f
            val barH = 9.5f
            val bx = cx - barW * 0.5f
            val by = cy - 56f
            paint.color = 0xDD0F172A.toInt()
            rectF.set(bx - 2f, by - 2f, bx + barW + 2f, by + barH + 2f)
            canvas.drawRoundRect(rectF, 5f, 5f, paint)

            val hpFrac = (h.hp / h.maxHp).coerceIn(0f, 1f)
            paint.color = when {
                h.isReinforcement -> 0xFF2DD4BF.toInt()
                h.isPlayer && hpFrac > 0.45f -> 0xFF22C55E.toInt()
                !h.isPlayer && hpFrac > 0.45f -> 0xFFEF4444.toInt()
                hpFrac > 0.22f -> 0xFFF59E0B.toInt()
                else -> 0xFFDC2626.toInt()
            }
            rectF.set(bx, by, bx + barW * hpFrac, by + barH)
            canvas.drawRoundRect(rectF, 4f, 4f, paint)

            if (h.isReinforcement) {
                textOutlinePaint.textSize = 20f
                textPaint.textSize = 20f
                textPaint.color = 0xFFFFE57F.toInt()
                canvas.drawText("★", bx - 10f, by + 11f, textOutlinePaint)
                canvas.drawText("★", bx - 10f, by + 11f, textPaint)
            }
        }
    }

    private fun drawAimTrajectoryAndReticle(canvas: Canvas) {
        if (!engine.isDraggingAim || engine.phase != TurnPhase.PLAYER_AIM) return
        val shooter = engine.getActivePlayerHero() ?: return
        val (pts, impact) = engine.getAimTrajectoryPreview()
        if (pts.isEmpty()) return

        // Show slingshot pull line only when dragging on left slingshot zone
        if (!engine.isDirectTargetAim) {
            strokePaint.color = 0xAAFFFBEB.toInt()
            strokePaint.strokeWidth = 3.2f
            canvas.drawCircle(engine.aimStartX, engine.aimStartY, 24f, strokePaint)
            canvas.drawLine(engine.aimStartX, engine.aimStartY, engine.aimCurrentX, engine.aimCurrentY, strokePaint)
            paint.color = 0xFFFFD166.toInt()
            canvas.drawCircle(engine.aimCurrentX, engine.aimCurrentY, 11f, paint)
        }

        val locked = engine.aimLockedOnEnemy
        val total = pts.size
        for (i in 0 until total) {
            val (px, py) = pts[i]
            val frac = 1f - (i.toFloat() / total.toFloat()) * 0.45f
            val rad = 5.2f + frac * 4.8f
            paint.color = Color.argb((frac * 210).toInt(), 20, 12, 5)
            canvas.drawCircle(px, py, rad + 2.6f, paint)
            paint.color = if (locked) {
                Color.argb((frac * 255).toInt(), 110, 245, 165)
            } else {
                Color.argb((frac * 255).toInt(), 255, 224, 96)
            }
            canvas.drawCircle(px, py, rad, paint)
        }

        if (impact != null) {
            val (ix, iy) = impact
            val pulse = 1f + 0.14f * sin(engine.elapsedTime * 11f)
            val rr = (if (locked) 34f else 28f) * pulse
            paint.color = if (locked) 0x5522C55E else 0x44EF4444
            canvas.drawCircle(ix, iy, rr, paint)
            strokePaint.color = if (locked) 0xFF4ADE80.toInt() else 0xFFFFE57F.toInt()
            strokePaint.strokeWidth = if (locked) 5.0f else 4.0f
            canvas.drawCircle(ix, iy, rr, strokePaint)
            strokePaint.color = if (locked) 0xFFFFE57F.toInt() else 0xFFEF4444.toInt()
            strokePaint.strokeWidth = 3.2f
            canvas.drawLine(ix - rr - 11f, iy, ix + rr + 11f, iy, strokePaint)
            canvas.drawLine(ix, iy - rr - 11f, ix, iy + rr + 11f, strokePaint)
        }

        val powerTxt = if (locked) "🎯 ${engine.aimPowerPct}%" else "${engine.aimPowerPct}%"
        textOutlinePaint.textSize = 34f
        textPaint.textSize = 34f
        textPaint.color = if (locked) 0xFF86EFAC.toInt() else 0xFFFFE57F.toInt()
        canvas.drawText(powerTxt, shooter.x, shooter.y - 88f, textOutlinePaint)
        canvas.drawText(powerTxt, shooter.x, shooter.y - 88f, textPaint)
    }

    private fun drawProjectiles(canvas: Canvas) {
        for (p in engine.projectiles) {
            if (!p.active) continue

            // Fiery glowing contrail
            val n = p.trail.size
            for (i in 0 until n) {
                val (tx, ty) = p.trail[i]
                val frac = (i + 1).toFloat() / (n + 1).toFloat()
                paint.color = Color.argb((frac * 185).toInt(), 255, 170, 45)
                canvas.drawCircle(tx, ty, p.radius * frac * 0.90f, paint)
            }

            // Bright radial fire glow around projectile
            paint.shader = RadialGradient(
                p.x, p.y, p.radius * 2.3f,
                0x88FFD166.toInt(), 0x00FF7A00, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(p.x, p.y, p.radius * 2.3f, paint)
            paint.shader = null

            val angleDeg = Math.toDegrees(atan2(p.vy.toDouble(), p.vx.toDouble())).toFloat()

            when (p.heroType) {
                HeroType.BOMBER -> {
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    canvas.rotate(p.age * 420f * if (p.isPlayer) 1f else -1f)
                    val sz = 54f
                    srcRect.set(0, 0, assets.projBomb.width, assets.projBomb.height)
                    rectF.set(-sz * 0.5f, -sz * 0.5f, sz * 0.5f, sz * 0.5f)
                    canvas.drawBitmap(assets.projBomb, srcRect, rectF, bmpPaint)
                    canvas.restore()
                }
                HeroType.CRUSHER -> {
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    canvas.rotate(p.age * 300f * if (p.isPlayer) 1f else -1f)
                    val sz = 62f
                    srcRect.set(0, 0, assets.projBoulder.width, assets.projBoulder.height)
                    rectF.set(-sz * 0.5f, -sz * 0.5f, sz * 0.5f, sz * 0.5f)
                    canvas.drawBitmap(assets.projBoulder, srcRect, rectF, bmpPaint)
                    canvas.restore()
                }
                HeroType.TRIFIRE -> {
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    // Comet tail points toward top-right in sprite -> orient along flight direction
                    canvas.rotate(angleDeg + 135f)
                    val sz = 62f
                    srcRect.set(0, 0, assets.projFireball.width, assets.projFireball.height)
                    rectF.set(-sz * 0.5f, -sz * 0.5f, sz * 0.5f, sz * 0.5f)
                    canvas.drawBitmap(assets.projFireball, srcRect, rectF, bmpPaint)
                    canvas.restore()
                }
                HeroType.SNIPER -> {
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    canvas.rotate(angleDeg)
                    paint.color = 0xFF10B981.toInt()
                    canvas.drawRect(-30f, -5.5f, 18f, 5.5f, paint)
                    paint.color = 0xFFFFF1B8.toInt()
                    path.reset()
                    path.moveTo(34f, 0f)
                    path.lineTo(14f, -11f)
                    path.lineTo(14f, 11f)
                    path.close()
                    canvas.drawPath(path, paint)
                    canvas.restore()
                }
                HeroType.HEALER -> {
                    paint.color = 0xFF14B8A6.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius + 4f, paint)
                    paint.color = 0xFFA7F3D0.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius * 0.60f, paint)
                }
            }
        }
    }

    private fun drawPaintedExplosions(canvas: Canvas) {
        val expBmp = assets.fxExplosion
        srcRect.set(0, 0, expBmp.width, expBmp.height)
        for (ex in engine.explosions) {
            val progress = 1f - (ex.life / ex.maxLife).coerceIn(0f, 1f)
            // Fast pop-in (0..0.28), then graceful expansion & fade-out
            val scaleFactor = if (progress < 0.28f) {
                0.35f + (progress / 0.28f) * 0.70f
            } else {
                1.05f + ((progress - 0.28f) / 0.72f) * 0.30f
            }
            val alpha = if (progress < 0.35f) 255 else ((1f - (progress - 0.35f) / 0.65f) * 255f).toInt().coerceIn(0, 255)
            val sz = ex.maxSize * scaleFactor

            canvas.save()
            canvas.translate(ex.x, ex.y)
            canvas.rotate(ex.rotation + progress * 24f)
            alphaBmpPaint.alpha = alpha
            rectF.set(-sz * 0.5f, -sz * 0.5f, sz * 0.5f, sz * 0.5f)
            canvas.drawBitmap(expBmp, srcRect, rectF, alphaBmpPaint)
            canvas.restore()
        }
    }

    private fun drawShockwaves(canvas: Canvas) {
        for (sw in engine.shockwaves) {
            val progress = 1f - (sw.life / sw.maxLife).coerceIn(0f, 1f)
            val rad = sw.maxRadius * (0.20f + 0.80f * progress)
            val alpha = ((1f - progress) * 235f).toInt().coerceIn(0, 235)
            strokePaint.color = Color.argb(alpha, Color.red(sw.color), Color.green(sw.color), Color.blue(sw.color))
            strokePaint.strokeWidth = (12f * (1f - progress)).coerceAtLeast(2.5f)
            canvas.drawCircle(sw.x, sw.y, rad, strokePaint)
        }
    }

    private fun drawParticles(canvas: Canvas) {
        for (pt in engine.particles) {
            val alpha = ((pt.life / pt.maxLife).coerceIn(0f, 1f) * 255f).toInt()
            paint.color = Color.argb(alpha, Color.red(pt.color), Color.green(pt.color), Color.blue(pt.color))
            if (pt.isRect) {
                canvas.save()
                canvas.translate(pt.x, pt.y)
                canvas.rotate(pt.rotation)
                canvas.drawRect(-pt.size * 0.5f, -pt.size * 0.5f, pt.size * 0.5f, pt.size * 0.5f, paint)
                canvas.restore()
            } else {
                canvas.drawCircle(pt.x, pt.y, pt.size * 0.6f, paint)
            }
        }
    }

    private fun drawFloatingTexts(canvas: Canvas) {
        for (ft in engine.floatingTexts) {
            val alpha = ((ft.life / ft.maxLife).coerceIn(0f, 1f) * 255f).toInt()
            textOutlinePaint.textSize = ft.textSize
            textOutlinePaint.alpha = alpha
            canvas.drawText(ft.text, ft.x, ft.y, textOutlinePaint)

            textPaint.textSize = ft.textSize
            textPaint.color = Color.argb(alpha, Color.red(ft.color), Color.green(ft.color), Color.blue(ft.color))
            canvas.drawText(ft.text, ft.x, ft.y, textPaint)
        }
    }
}
