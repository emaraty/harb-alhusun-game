package com.emaraty.harbalhusun

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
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
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-bleed 60 FPS custom Canvas battlefield view.
 * Automatically adapts to ultra-wide phones (21:9) and foldable inner screens (Samsung Z Fold ~5:4)
 * without cropping, stretching, or black bars.
 */
class GameCanvasView(
    context: Context,
    val engine: BattleEngine
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private val rectF = RectF()

    private var lastFrameMs: Long = SystemClock.uptimeMillis()
    private var running: Boolean = true

    // Dynamic viewport transform (world 1600x900 -> screen pixels)
    private var worldScale: Float = 1f
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f

    // Cached gradients
    private var cachedW: Int = -1
    private var cachedH: Int = -1
    private var cachedTheme: ArenaTheme? = null
    private var skyShader: Shader? = null
    private var groundShader: Shader? = null

    private val starSeeds = Array(42) { i ->
        Triple(
            ((i * 73 + 19) % 100) / 100f,
            ((i * 41 + 11) % 52) / 100f,
            1.4f + (i % 4) * 0.7f
        )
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
        val wf = w.toFloat()
        val hf = h.toFloat()
        // Fit the full 1560-wide combat span AND 840-tall sky arc cleanly on both 21:9 and Z Fold inner screens
        worldScale = min(wf / 1560f, hf / 840f)
        offsetX = (wf - StageCatalog.WORLD_W * worldScale) * 0.5f

        // Anchor ground nicely above bottom hero bar (works cleanly on both wide and near-square screens)
        val desiredGroundScreenY = if (wf / hf < 1.55f) hf * 0.79f else hf * 0.83f
        offsetY = desiredGroundScreenY - StageCatalog.GROUND_Y * worldScale

        cachedW = -1 // refresh sky/ground shaders
    }

    private fun ensureShaders(w: Int, h: Int, theme: ArenaTheme) {
        if (cachedW == w && cachedH == h && cachedTheme == theme) return
        cachedW = w
        cachedH = h
        cachedTheme = theme

        val skyColors = when (theme) {
            ArenaTheme.SUNSET_OASIS -> intArrayOf(
                0xFF1A1038.toInt(),
                0xFF5D1D48.toInt(),
                0xFFC94B38.toInt(),
                0xFFF5A94C.toInt()
            )
            ArenaTheme.ARABIAN_NIGHT -> intArrayOf(
                0xFF070B1E.toInt(),
                0xFF0E1B3D.toInt(),
                0xFF17315A.toInt(),
                0xFF284D6E.toInt()
            )
            ArenaTheme.GOLDEN_NOON -> intArrayOf(
                0xFF155E95.toInt(),
                0xFF2B8CC4.toInt(),
                0xFF7BC4E2.toInt(),
                0xFFF6DFB0.toInt()
            )
        }
        val groundScreenY = (offsetY + StageCatalog.GROUND_Y * worldScale).coerceIn(h * 0.5f, h * 0.95f)
        skyShader = LinearGradient(
            0f, 0f, 0f, groundScreenY,
            skyColors, floatArrayOf(0f, 0.38f, 0.72f, 1f), Shader.TileMode.CLAMP
        )

        val sandTop = when (theme) {
            ArenaTheme.SUNSET_OASIS -> 0xFFD9914A.toInt()
            ArenaTheme.ARABIAN_NIGHT -> 0xFF3E3556.toInt()
            ArenaTheme.GOLDEN_NOON -> 0xFFE3B162.toInt()
        }
        val sandBot = when (theme) {
            ArenaTheme.SUNSET_OASIS -> 0xFF7B431E.toInt()
            ArenaTheme.ARABIAN_NIGHT -> 0xFF1B162B.toInt()
            ArenaTheme.GOLDEN_NOON -> 0xFF9C692B.toInt()
        }
        groundShader = LinearGradient(
            0f, groundScreenY - 12f, 0f, h.toFloat(),
            sandTop, sandBot, Shader.TileMode.CLAMP
        )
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
            val theme = engine.currentStage.theme
            ensureShaders(w, h, theme)

            // 1. Full-bleed sky & desert backdrop in screen space (no black bars on Z Fold!)
            drawFullBleedBackdrop(canvas, w.toFloat(), h.toFloat(), theme)

            // 2. World-space battlefield with optional screen shake
            canvas.save()
            var shakeX = 0f
            var shakeY = 0f
            if (engine.shakeTimer > 0f) {
                val mag = engine.shakeIntensity * (engine.shakeTimer / 0.28f).coerceAtMost(1f)
                shakeX = (sin(engine.elapsedTime * 75f) * mag)
                shakeY = (cos(engine.elapsedTime * 63f) * mag)
            }
            canvas.translate(offsetX + shakeX * worldScale, offsetY + shakeY * worldScale)
            canvas.scale(worldScale, worldScale)

            drawWindDustStreaks(canvas)
            drawSiegeChassis(canvas, isPlayer = true)
            drawSiegeChassis(canvas, isPlayer = false)
            drawBlocks(canvas)
            drawHeroes(canvas)
            drawAimTrajectory(canvas)
            drawProjectiles(canvas)
            drawParticles(canvas)
            drawFloatingTexts(canvas)

            canvas.restore()
        } catch (_: Throwable) {
        }

        if (running) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawFullBleedBackdrop(canvas: Canvas, w: Float, h: Float, theme: ArenaTheme) {
        val groundY = offsetY + StageCatalog.GROUND_Y * worldScale

        // Sky gradient
        paint.shader = skyShader
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, w, groundY + 4f, paint)
        paint.shader = null

        // Celestial body (sun / crescent moon + stars)
        when (theme) {
            ArenaTheme.ARABIAN_NIGHT -> {
                // Twinkling stars
                for ((sx, sy, r) in starSeeds) {
                    val twinkle = 0.55f + 0.45f * sin(engine.elapsedTime * 2.5f + sx * 18f)
                    paint.color = Color.argb((twinkle * 225).toInt(), 255, 250, 224)
                    canvas.drawCircle(sx * w, sy * groundY, r * (worldScale.coerceAtLeast(0.7f)), paint)
                }
                // Glowing crescent moon
                val mx = w * 0.52f
                val my = groundY * 0.24f
                val mr = 40f * worldScale
                paint.shader = RadialGradient(
                    mx, my, mr * 2.6f,
                    0x55FDE68A.toInt(), 0x00FDE68A, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(mx, my, mr * 2.6f, paint)
                paint.shader = null

                paint.color = 0xFFFFF1B8.toInt()
                canvas.drawCircle(mx, my, mr, paint)
                paint.color = 0xFF0E1B3D.toInt()
                canvas.drawCircle(mx + mr * 0.36f, my - mr * 0.14f, mr * 0.86f, paint)
            }
            ArenaTheme.SUNSET_OASIS -> {
                val sx = w * 0.50f
                val sy = groundY * 0.54f
                val sr = 76f * worldScale
                paint.shader = RadialGradient(
                    sx, sy, sr * 2.8f,
                    0x88FFD166.toInt(), 0x00FF7A00, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(sx, sy, sr * 2.8f, paint)
                paint.shader = null
                paint.color = 0xFFFFE599.toInt()
                canvas.drawCircle(sx, sy, sr, paint)
            }
            ArenaTheme.GOLDEN_NOON -> {
                val sx = w * 0.72f
                val sy = groundY * 0.22f
                val sr = 46f * worldScale
                paint.shader = RadialGradient(
                    sx, sy, sr * 3.0f,
                    0x77FFFBEB.toInt(), 0x00FDE68A, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(sx, sy, sr * 3.0f, paint)
                paint.shader = null
                paint.color = 0xFFFFFBEB.toInt()
                canvas.drawCircle(sx, sy, sr, paint)
            }
        }

        // Far desert silhouette dunes + distant Arabian palace domes
        val farColor = when (theme) {
            ArenaTheme.SUNSET_OASIS -> 0xFF7B313B.toInt()
            ArenaTheme.ARABIAN_NIGHT -> 0xFF1A2240.toInt()
            ArenaTheme.GOLDEN_NOON -> 0xFFCBA067.toInt()
        }
        val midColor = when (theme) {
            ArenaTheme.SUNSET_OASIS -> 0xFFA64F33.toInt()
            ArenaTheme.ARABIAN_NIGHT -> 0xFF282848.toInt()
            ArenaTheme.GOLDEN_NOON -> 0xFFD9A659.toInt()
        }

        // Far dunes
        path.reset()
        path.moveTo(0f, groundY)
        path.lineTo(0f, groundY - 90f * worldScale)
        path.quadTo(w * 0.22f, groundY - 175f * worldScale, w * 0.45f, groundY - 95f * worldScale)
        path.quadTo(w * 0.72f, groundY - 190f * worldScale, w, groundY - 105f * worldScale)
        path.lineTo(w, groundY)
        path.close()
        paint.color = farColor
        canvas.drawPath(path, paint)

        // Distant Arabian skyline silhouette (dome + twin minarets in center horizon)
        val cx = w * 0.50f
        val baseY = groundY - 88f * worldScale
        val s = worldScale * 0.85f
        paint.color = farColor
        // Main dome
        canvas.drawCircle(cx, baseY - 22f * s, 28f * s, paint)
        canvas.drawRect(cx - 38f * s, baseY - 18f * s, cx + 38f * s, baseY + 26f * s, paint)
        // Left & right minarets
        canvas.drawRect(cx - 58f * s, baseY - 68f * s, cx - 44f * s, baseY + 26f * s, paint)
        canvas.drawCircle(cx - 51f * s, baseY - 70f * s, 9f * s, paint)
        canvas.drawRect(cx + 44f * s, baseY - 68f * s, cx + 58f * s, baseY + 26f * s, paint)
        canvas.drawCircle(cx + 51f * s, baseY - 70f * s, 9f * s, paint)

        // Mid dunes
        path.reset()
        path.moveTo(0f, groundY)
        path.lineTo(0f, groundY - 42f * worldScale)
        path.quadTo(w * 0.28f, groundY - 92f * worldScale, w * 0.55f, groundY - 38f * worldScale)
        path.quadTo(w * 0.82f, groundY - 86f * worldScale, w, groundY - 46f * worldScale)
        path.lineTo(w, groundY)
        path.close()
        paint.color = midColor
        canvas.drawPath(path, paint)

        // Foreground desert floor
        paint.shader = groundShader
        canvas.drawRect(0f, groundY - 4f, w, h, paint)
        paint.shader = null

        // Subtle highlight ridge on ground line
        paint.color = when (theme) {
            ArenaTheme.ARABIAN_NIGHT -> 0xFF6B5B8E.toInt()
            else -> 0xFFF7D08A.toInt()
        }
        canvas.drawRect(0f, groundY - 4f * worldScale, w, groundY + 2f * worldScale, paint)
    }

    private fun drawWindDustStreaks(canvas: Canvas) {
        val wind = engine.currentStage.wind
        if (abs(wind) < 8f) return
        val dir = if (wind > 0) 1f else -1f
        val alpha = ((abs(wind) / 120f) * 110f).toInt().coerceIn(30, 120)
        strokePaint.color = Color.argb(alpha, 255, 240, 200)
        strokePaint.strokeWidth = 2.6f
        strokePaint.pathEffect = null

        for (i in 0 until 7) {
            val baseX = ((i * 250f + engine.windOffset * (1.2f + (i % 3) * 0.35f)) % StageCatalog.WORLD_W + StageCatalog.WORLD_W) % StageCatalog.WORLD_W
            val y = 170f + i * 74f
            val len = (40f + abs(wind) * 0.55f) * dir
            canvas.drawLine(baseX, y, baseX + len, y + sin(engine.elapsedTime * 2f + i) * 5f, strokePaint)
        }
    }

    private fun drawSiegeChassis(canvas: Canvas, isPlayer: Boolean) {
        val baseX = if (isPlayer) StageCatalog.PLAYER_BASE_X else StageCatalog.ENEMY_BASE_X
        val totalW = StageCatalog.COLS * StageCatalog.BLOCK_W
        val deckY = StageCatalog.DECK_Y

        // Ground shadow under rolling fortress
        paint.color = 0x55000000
        rectF.set(baseX - 18f, StageCatalog.GROUND_Y - 6f, baseX + totalW + 18f, StageCatalog.GROUND_Y + 14f)
        canvas.drawOval(rectF, paint)

        // Heavy timber siege platform deck
        paint.color = 0xFF5A3418.toInt()
        rectF.set(baseX - 16f, deckY, baseX + totalW + 16f, deckY + 24f)
        canvas.drawRoundRect(rectF, 8f, 8f, paint)

        // Gold/iron trim bar along deck
        paint.color = if (isPlayer) 0xFF1B8A5A.toInt() else 0xFFB91C1C.toInt()
        canvas.drawRect(baseX - 10f, deckY + 6f, baseX + totalW + 10f, deckY + 14f, paint)

        strokePaint.color = 0xFFE8B949.toInt()
        strokePaint.strokeWidth = 2.5f
        canvas.drawRoundRect(rectF, 8f, 8f, strokePaint)

        // Brass studs
        paint.color = 0xFFF3C95D.toInt()
        for (i in 0..5) {
            val sx = baseX - 4f + i * (totalW + 8f) / 5f
            canvas.drawCircle(sx, deckY + 10f, 3.2f, paint)
        }

        // Front battering ram ornament facing center
        paint.color = 0xFFD4AF37.toInt()
        if (isPlayer) {
            path.reset()
            path.moveTo(baseX + totalW + 14f, deckY + 2f)
            path.lineTo(baseX + totalW + 34f, deckY + 12f)
            path.lineTo(baseX + totalW + 14f, deckY + 22f)
            path.close()
            canvas.drawPath(path, paint)
        } else {
            path.reset()
            path.moveTo(baseX - 14f, deckY + 2f)
            path.lineTo(baseX - 34f, deckY + 12f)
            path.lineTo(baseX - 14f, deckY + 22f)
            path.close()
            canvas.drawPath(path, paint)
        }

        // 3 Big spoked siege wheels
        val wheelR = 22f
        val wheelY = StageCatalog.GROUND_Y - wheelR + 1f
        val wheelPositions = floatArrayOf(baseX + 26f, baseX + totalW * 0.5f, baseX + totalW - 26f)
        for (wx in wheelPositions) {
            // Outer iron rim
            paint.color = 0xFF2B2D42.toInt()
            canvas.drawCircle(wx, wheelY, wheelR, paint)
            // Inner wood wheel
            paint.color = 0xFF7A4B23.toInt()
            canvas.drawCircle(wx, wheelY, wheelR - 4.5f, paint)
            // Spokes
            strokePaint.color = 0xFF3E220D.toInt()
            strokePaint.strokeWidth = 3f
            for (k in 0 until 4) {
                val a = k * (PI.toFloat() / 4f) + sin(engine.chassisBobPhase) * 0.04f
                canvas.drawLine(
                    wx + cos(a) * (wheelR - 5f), wheelY + sin(a) * (wheelR - 5f),
                    wx - cos(a) * (wheelR - 5f), wheelY - sin(a) * (wheelR - 5f),
                    strokePaint
                )
            }
            // Gold hubcap
            paint.color = 0xFFF3C95D.toInt()
            canvas.drawCircle(wx, wheelY, 6f, paint)
        }

        // Waving Arabian banner pole at the rear of the fortress
        val poleX = if (isPlayer) baseX - 10f else baseX + totalW + 10f
        val poleTopY = deckY - 110f
        strokePaint.color = 0xFFE8C166.toInt()
        strokePaint.strokeWidth = 4f
        canvas.drawLine(poleX, deckY, poleX, poleTopY, strokePaint)
        paint.color = 0xFFFFD166.toInt()
        canvas.drawCircle(poleX, poleTopY, 5f, paint)

        val flagDir = if (isPlayer) -1f else 1f
        val wave = sin(engine.elapsedTime * 5.2f + if (isPlayer) 0f else 2f) * 6f
        paint.color = if (isPlayer) 0xFF10B981.toInt() else 0xFFEF4444.toInt()
        path.reset()
        path.moveTo(poleX, poleTopY + 5f)
        path.quadTo(poleX + flagDir * 24f, poleTopY + 2f + wave, poleX + flagDir * 48f, poleTopY + 14f + wave)
        path.lineTo(poleX + flagDir * 36f, poleTopY + 24f + wave * 0.6f)
        path.lineTo(poleX + flagDir * 48f, poleTopY + 34f + wave)
        path.quadTo(poleX + flagDir * 24f, poleTopY + 32f, poleX, poleTopY + 34f)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawBlocks(canvas: Canvas) {
        for (b in engine.blocks) {
            if (!b.alive) continue
            val hpRatio = (b.hp / b.maxHp).coerceIn(0f, 1f)

            // Main material fill
            val fillCol: Int
            val borderCol: Int
            val detailCol: Int
            when (b.material) {
                BlockMaterial.WOOD -> {
                    fillCol = 0xFFA46A34.toInt()
                    borderCol = 0xFF5D3716.toInt()
                    detailCol = 0xFF7B4A1E.toInt()
                }
                BlockMaterial.STONE -> {
                    fillCol = 0xFFD9AE73.toInt()
                    borderCol = 0xFF8C6234.toInt()
                    detailCol = 0xFFB88A50.toInt()
                }
                BlockMaterial.STEEL -> {
                    fillCol = 0xFF64748B.toInt()
                    borderCol = 0xFF1E293B.toInt()
                    detailCol = 0xFF94A3B8.toInt()
                }
            }

            rectF.set(b.x + 1.5f, b.y + 1.5f, b.x + b.w - 1.5f, b.y + b.h - 1.5f)
            paint.color = if (b.flashTimer > 0f) 0xFFFFF3C4.toInt() else fillCol
            canvas.drawRoundRect(rectF, 5f, 5f, paint)

            // Material texture details
            when (b.material) {
                BlockMaterial.WOOD -> {
                    strokePaint.color = detailCol
                    strokePaint.strokeWidth = 2f
                    canvas.drawLine(b.x + 4f, b.y + b.h * 0.33f, b.x + b.w - 4f, b.y + b.h * 0.33f, strokePaint)
                    canvas.drawLine(b.x + 4f, b.y + b.h * 0.67f, b.x + b.w - 4f, b.y + b.h * 0.67f, strokePaint)
                    paint.color = 0xFFE8C166.toInt()
                    canvas.drawCircle(b.x + 8f, b.y + 8f, 2.2f, paint)
                    canvas.drawCircle(b.x + b.w - 8f, b.y + 8f, 2.2f, paint)
                }
                BlockMaterial.STONE -> {
                    // Masonry lines + Arabian pointed arch window
                    strokePaint.color = detailCol
                    strokePaint.strokeWidth = 2f
                    canvas.drawLine(b.x + 3f, b.y + b.h * 0.5f, b.x + b.w - 3f, b.y + b.h * 0.5f, strokePaint)
                    canvas.drawLine(b.x + b.w * 0.5f, b.y + 3f, b.x + b.w * 0.5f, b.y + b.h * 0.5f, strokePaint)

                    // Pointed Arabian arch niche
                    paint.color = if (engine.currentStage.theme == ArenaTheme.ARABIAN_NIGHT) {
                        0xFFFFC145.toInt() // Warm glowing lantern window at night!
                    } else {
                        0xFF5A3B1D.toInt()
                    }
                    path.reset()
                    val cx = b.centerX
                    val archBot = b.y + b.h - 10f
                    path.moveTo(cx - 10f, archBot)
                    path.lineTo(cx - 10f, b.y + 24f)
                    path.quadTo(cx - 10f, b.y + 12f, cx, b.y + 9f)
                    path.quadTo(cx + 10f, b.y + 12f, cx + 10f, b.y + 24f)
                    path.lineTo(cx + 10f, archBot)
                    path.close()
                    canvas.drawPath(path, paint)
                }
                BlockMaterial.STEEL -> {
                    // Damascus steel sheen + gold rivets
                    strokePaint.color = detailCol
                    strokePaint.strokeWidth = 2.5f
                    canvas.drawLine(b.x + 10f, b.y + b.h - 10f, b.x + b.w - 10f, b.y + 10f, strokePaint)
                    paint.color = 0xFFF3C95D.toInt()
                    canvas.drawCircle(b.x + 9f, b.y + 9f, 2.8f, paint)
                    canvas.drawCircle(b.x + b.w - 9f, b.y + 9f, 2.8f, paint)
                    canvas.drawCircle(b.x + 9f, b.y + b.h - 9f, 2.8f, paint)
                    canvas.drawCircle(b.x + b.w - 9f, b.y + b.h - 9f, 2.8f, paint)
                }
            }

            // Outer bevel frame
            strokePaint.color = borderCol
            strokePaint.strokeWidth = 2.6f
            canvas.drawRoundRect(rectF, 5f, 5f, strokePaint)

            // Ornate Arabian golden dome on front shield roof block
            if (b.isRoofDome) {
                val cx = b.centerX
                val topY = b.y + 2f
                paint.color = 0xFFEAB308.toInt()
                path.reset()
                path.moveTo(b.x + 8f, topY)
                path.cubicTo(b.x + 6f, topY - 26f, cx - 10f, topY - 34f, cx, topY - 42f)
                path.cubicTo(cx + 10f, topY - 34f, b.x + b.w - 6f, topY - 26f, b.x + b.w - 8f, topY)
                path.close()
                canvas.drawPath(path, paint)

                strokePaint.color = 0xFF92400E.toInt()
                strokePaint.strokeWidth = 2f
                canvas.drawPath(path, strokePaint)

                // Golden crescent finial
                strokePaint.color = 0xFFFFF1B8.toInt()
                strokePaint.strokeWidth = 2.4f
                canvas.drawLine(cx, topY - 42f, cx, topY - 52f, strokePaint)
                paint.color = 0xFFFFF1B8.toInt()
                canvas.drawCircle(cx, topY - 56f, 4.5f, paint)
            }

            // Damage cracks
            if (hpRatio < 0.72f) {
                strokePaint.color = 0xDD1F140A.toInt()
                strokePaint.strokeWidth = 2.4f
                canvas.drawLine(b.x + 12f, b.y + 10f, b.centerX, b.centerY + 4f, strokePaint)
                canvas.drawLine(b.centerX, b.centerY + 4f, b.x + b.w - 14f, b.y + b.h - 14f, strokePaint)
            }
            if (hpRatio < 0.38f) {
                strokePaint.color = 0xEE110A04.toInt()
                strokePaint.strokeWidth = 2.8f
                canvas.drawLine(b.x + b.w - 12f, b.y + 12f, b.centerX - 4f, b.centerY + 2f, strokePaint)
                canvas.drawLine(b.centerX - 4f, b.centerY + 2f, b.x + 10f, b.y + b.h - 10f, strokePaint)
            }
        }
    }

    private fun drawHeroes(canvas: Canvas) {
        val activePlayerId = if (!engine.demoMode && engine.phase == TurnPhase.PLAYER_AIM) {
            engine.getActivePlayerHero()?.id ?: -1
        } else -1

        for (h in engine.heroes) {
            if (!h.alive) continue
            val bob = sin(h.animPhase) * 2.5f
            val cx = h.x
            val cy = h.y + bob
            val r = h.radius
            val facing = if (h.isPlayer) 1f else -1f

            // Selection glow ring under active player hero
            if (h.id == activePlayerId) {
                val pulse = 1f + 0.14f * sin(engine.elapsedTime * 6.5f)
                strokePaint.color = 0xFFFFD166.toInt()
                strokePaint.strokeWidth = 3.5f
                canvas.drawCircle(cx, cy, (r + 9f) * pulse, strokePaint)

                // Bouncing golden chevron above active hero
                val ay = cy - r - 30f + sin(engine.elapsedTime * 7f) * 4f
                paint.color = 0xFFFFD166.toInt()
                path.reset()
                path.moveTo(cx - 10f, ay - 9f)
                path.lineTo(cx + 10f, ay - 9f)
                path.lineTo(cx, ay + 3f)
                path.close()
                canvas.drawPath(path, paint)
            }

            // Robe / armored body
            paint.color = if (h.flashTimer > 0f) Color.WHITE else h.type.primaryColor
            rectF.set(cx - r * 0.78f, cy - r * 0.25f, cx + r * 0.78f, cy + r)
            canvas.drawRoundRect(rectF, 12f, 12f, paint)

            // Gold sash belt
            paint.color = h.type.accentColor
            canvas.drawRect(cx - r * 0.72f, cy + r * 0.32f, cx + r * 0.72f, cy + r * 0.50f, paint)

            // Face / head
            paint.color = 0xFFE6B185.toInt()
            canvas.drawCircle(cx, cy - r * 0.32f, r * 0.56f, paint)

            // Expressive eyes facing opponent
            paint.color = 0xFF1A1412.toInt()
            canvas.drawCircle(cx + facing * 4f, cy - r * 0.34f, 2.7f, paint)
            canvas.drawCircle(cx + facing * 10f, cy - r * 0.34f, 2.7f, paint)

            // Arabian Turban / Keffiyeh wrap + gem
            paint.color = h.type.primaryColor
            rectF.set(cx - r * 0.72f, cy - r * 0.96f, cx + r * 0.72f, cy - r * 0.42f)
            canvas.drawRoundRect(rectF, 14f, 14f, paint)
            strokePaint.color = h.type.accentColor
            strokePaint.strokeWidth = 2.6f
            canvas.drawRoundRect(rectF, 14f, 14f, strokePaint)

            // Turban center jewel
            paint.color = 0xFFFFE066.toInt()
            canvas.drawCircle(cx + facing * 3f, cy - r * 0.70f, 4.2f, paint)

            // Signature Hero Weapon
            drawHeroWeapon(canvas, h, cx, cy, facing)

            // Crisp Overhead HP Bar
            val barW = 54f
            val barH = 7.5f
            val bx = cx - barW * 0.5f
            val by = cy - r - 18f
            paint.color = 0xBB0F172A.toInt()
            rectF.set(bx - 1.5f, by - 1.5f, bx + barW + 1.5f, by + barH + 1.5f)
            canvas.drawRoundRect(rectF, 4f, 4f, paint)

            val hpFrac = (h.hp / h.maxHp).coerceIn(0f, 1f)
            paint.color = when {
                h.isPlayer && hpFrac > 0.45f -> 0xFF22C55E.toInt()
                !h.isPlayer && hpFrac > 0.45f -> 0xFFEF4444.toInt()
                hpFrac > 0.22f -> 0xFFF59E0B.toInt()
                else -> 0xFFDC2626.toInt()
            }
            rectF.set(bx, by, bx + barW * hpFrac, by + barH)
            canvas.drawRoundRect(rectF, 3f, 3f, paint)
        }
    }

    private fun drawHeroWeapon(canvas: Canvas, h: HeroUnit, cx: Float, cy: Float, facing: Float) {
        val wx = cx + facing * 22f
        val wy = cy + 2f
        when (h.type) {
            HeroType.BOMBER -> {
                // Dark iron bomb with glowing fuse
                paint.color = 0xFF1F2937.toInt()
                canvas.drawCircle(wx, wy, 9f, paint)
                paint.color = 0xFFFF9F1C.toInt()
                canvas.drawCircle(wx + facing * 5f, wy - 9f, 3.8f, paint)
            }
            HeroType.SNIPER -> {
                // Curved Arabian composite bow
                strokePaint.color = 0xFFFDE68A.toInt()
                strokePaint.strokeWidth = 3.2f
                rectF.set(wx - 10f, wy - 18f, wx + 10f, wy + 18f)
                val startAng = if (facing > 0) -75f else 105f
                canvas.drawArc(rectF, startAng, 150f, false, strokePaint)
            }
            HeroType.TRIFIRE -> {
                // Mystic flame staff
                strokePaint.color = 0xFFD4AF37.toInt()
                strokePaint.strokeWidth = 3.2f
                canvas.drawLine(wx, wy + 16f, wx, wy - 16f, strokePaint)
                paint.color = 0xFFFF7A1A.toInt()
                canvas.drawCircle(wx, wy - 18f, 6.5f, paint)
                paint.color = 0xFFFFE066.toInt()
                canvas.drawCircle(wx, wy - 18f, 3.2f, paint)
            }
            HeroType.CRUSHER -> {
                // Heavy spiked siege boulder
                paint.color = 0xFF78716C.toInt()
                canvas.drawCircle(wx, wy - 2f, 11f, paint)
                strokePaint.color = 0xFFFDE68A.toInt()
                strokePaint.strokeWidth = 2f
                canvas.drawCircle(wx, wy - 2f, 11f, strokePaint)
            }
            HeroType.HEALER -> {
                // Crescent repair staff
                strokePaint.color = 0xFF99F6E4.toInt()
                strokePaint.strokeWidth = 3.2f
                canvas.drawLine(wx, wy + 16f, wx, wy - 14f, strokePaint)
                paint.color = 0xFF34D399.toInt()
                canvas.drawCircle(wx, wy - 17f, 6.5f, paint)
            }
        }
    }

    private fun drawAimTrajectory(canvas: Canvas) {
        if (!engine.isDraggingAim || engine.phase != TurnPhase.PLAYER_AIM) return
        val shooter = engine.getActivePlayerHero() ?: return
        val pts = engine.getAimTrajectoryPoints(22)
        if (pts.isEmpty()) return

        // Subtle pull-back slingshot ring at drag origin
        strokePaint.color = 0x88FFFFFF.toInt()
        strokePaint.strokeWidth = 2.5f
        canvas.drawCircle(engine.aimStartX, engine.aimStartY, 22f, strokePaint)
        canvas.drawLine(engine.aimStartX, engine.aimStartY, engine.aimCurrentX, engine.aimCurrentY, strokePaint)
        paint.color = shooter.type.accentColor
        canvas.drawCircle(engine.aimCurrentX, engine.aimCurrentY, 10f, paint)

        // Dotted predicted trajectory arc
        val total = pts.size
        for (i in 0 until total) {
            val (px, py) = pts[i]
            val frac = 1f - (i.toFloat() / total.toFloat())
            val alpha = (frac * 235f).toInt().coerceIn(40, 235)
            val rad = (4.5f + frac * 5.0f)
            paint.color = Color.argb(alpha, 255, 225, 110)
            canvas.drawCircle(px, py, rad, paint)
        }

        // Power % readout near shooter
        val pull = hypot(engine.aimStartX - engine.aimCurrentX, engine.aimStartY - engine.aimCurrentY)
        val pct = ((pull / BattleEngine.MAX_PULL_DIST) * 100f).toInt().coerceIn(10, 100)
        textPaint.textSize = 26f
        textPaint.color = 0xFF000000.toInt()
        canvas.drawText("$pct%", shooter.x + 2f, shooter.y - 62f + 2f, textPaint)
        textPaint.color = 0xFFFFE066.toInt()
        canvas.drawText("$pct%", shooter.x, shooter.y - 62f, textPaint)
    }

    private fun drawProjectiles(canvas: Canvas) {
        for (p in engine.projectiles) {
            if (!p.active) continue

            // Luminous contrail
            val n = p.trail.size
            for (i in 0 until n) {
                val (tx, ty) = p.trail[i]
                val frac = (i + 1).toFloat() / (n + 1).toFloat()
                paint.color = Color.argb((frac * 150).toInt(), 255, 195, 75)
                canvas.drawCircle(tx, ty, p.radius * frac * 0.75f, paint)
            }

            when (p.heroType) {
                HeroType.SNIPER -> {
                    val angle = atan2(p.vy, p.vx)
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    canvas.rotate(Math.toDegrees(angle.toDouble()).toFloat())
                    paint.color = 0xFF34D399.toInt()
                    canvas.drawRect(-18f, -3.5f, 14f, 3.5f, paint)
                    paint.color = 0xFFFFF1B8.toInt()
                    path.reset()
                    path.moveTo(22f, 0f)
                    path.lineTo(10f, -7f)
                    path.lineTo(10f, 7f)
                    path.close()
                    canvas.drawPath(path, paint)
                    canvas.restore()
                }
                HeroType.TRIFIRE -> {
                    paint.color = 0xFFA855F7.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius + 4f, paint)
                    paint.color = 0xFFFF7A1A.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius, paint)
                    paint.color = 0xFFFFF1B8.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius * 0.5f, paint)
                }
                HeroType.CRUSHER -> {
                    paint.color = 0xFF57534E.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius, paint)
                    strokePaint.color = 0xFFF59E0B.toInt()
                    strokePaint.strokeWidth = 3f
                    canvas.drawCircle(p.x, p.y, p.radius - 2f, strokePaint)
                }
                HeroType.HEALER -> {
                    paint.color = 0xFF14B8A6.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius + 2f, paint)
                    paint.color = 0xFFA7F3D0.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius * 0.55f, paint)
                }
                HeroType.BOMBER -> {
                    paint.color = 0xFF1E293B.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius, paint)
                    paint.color = 0xFFFF5722.toInt()
                    canvas.drawCircle(p.x - 4f, p.y - 6f, 5.5f, paint)
                    paint.color = 0xFFFFE066.toInt()
                    canvas.drawCircle(p.x - 4f, p.y - 6f, 2.8f, paint)
                }
            }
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
                canvas.drawCircle(pt.x, pt.y, pt.size * 0.55f, paint)
            }
        }
    }

    private fun drawFloatingTexts(canvas: Canvas) {
        for (ft in engine.floatingTexts) {
            val alpha = ((ft.life / ft.maxLife).coerceIn(0f, 1f) * 255f).toInt()
            textPaint.textSize = ft.textSize
            textPaint.color = Color.argb(alpha, 15, 10, 5)
            canvas.drawText(ft.text, ft.x + 2.5f, ft.y + 2.5f, textPaint)
            textPaint.color = Color.argb(alpha, Color.red(ft.color), Color.green(ft.color), Color.blue(ft.color))
            canvas.drawText(ft.text, ft.x, ft.y, textPaint)
        }
    }
}
