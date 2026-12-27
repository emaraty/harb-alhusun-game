package com.emaraty.harbalhusun

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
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
 * Full-bleed 60 FPS AAA sprite-rendered battlefield view.
 * Renders hand-painted Arabian desert backdrops, rolling gilded siege wagons,
 * textured fortress blocks & domes, illustrated Arabian warriors, animated brass cannons,
 * shockwaves, and unmistakable trajectory + impact reticle aiming.
 * Adapts cleanly to both wide phones (21:9) and Samsung Galaxy Z Fold inner screens (~5:4).
 */
class GameCanvasView(
    context: Context,
    val engine: BattleEngine,
    private val assets: GameAssets
) : View(context) {

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val flashBmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        val cm = ColorMatrix(
            floatArrayOf(
                1.4f, 0f, 0f, 0f, 110f,
                0f, 1.4f, 0f, 0f, 110f,
                0f, 0f, 1.4f, 0f, 110f,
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
        strokeWidth = 6f
        color = 0xEE120A04.toInt()
    }
    private val path = Path()
    private val rectF = RectF()
    private val srcRect = Rect()

    private var lastFrameMs: Long = SystemClock.uptimeMillis()
    private var running: Boolean = true

    // Dynamic viewport transform (world 1600x900 -> screen pixels)
    private var worldScale: Float = 1f
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f
    private var cachedW: Int = -1
    private var cachedH: Int = -1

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
        // Guarantees BOTH fortresses + upper artillery arc fit cleanly on both 21:9 phones AND Z Fold ~5:4 inner screens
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

            // 1. Full-bleed hand-painted Arabian Desert Arena Background (zero black bars on Z Fold!)
            drawPaintedBackdrop(canvas, w.toFloat(), h.toFloat(), engine.currentStage.theme)

            // 2. World-space battlefield with shake
            canvas.save()
            var shakeX = 0f
            var shakeY = 0f
            if (engine.shakeTimer > 0f) {
                val mag = engine.shakeIntensity * (engine.shakeTimer / 0.34f).coerceAtMost(1f)
                shakeX = sin(engine.elapsedTime * 82f) * mag
                shakeY = cos(engine.elapsedTime * 68f) * mag
            }
            canvas.translate(offsetX + shakeX * worldScale, offsetY + shakeY * worldScale)
            canvas.scale(worldScale, worldScale)

            drawWindDustStreaks(canvas)

            // Smooth rolling entrance offset (eases out cleanly into place)
            val easeInv = 1f - engine.introProgress
            val slideDist = easeInv * easeInv * 360f

            // Player side fortress (slides in from left)
            canvas.save()
            canvas.translate(-slideDist, 0f)
            drawSiegeWagon(canvas, isPlayer = true)
            drawBlocks(canvas, isPlayer = true)
            drawMountedCannon(canvas, isPlayer = true)
            drawHeroes(canvas, isPlayer = true)
            canvas.restore()

            // Enemy side fortress (slides in from right)
            canvas.save()
            canvas.translate(slideDist, 0f)
            drawSiegeWagon(canvas, isPlayer = false)
            drawBlocks(canvas, isPlayer = false)
            drawMountedCannon(canvas, isPlayer = false)
            drawHeroes(canvas, isPlayer = false)
            canvas.restore()

            drawAimTrajectoryAndReticle(canvas)
            drawProjectiles(canvas)
            drawShockwaves(canvas)
            drawParticles(canvas)
            drawFloatingTexts(canvas)

            canvas.restore()
        } catch (_: Throwable) {
        }

        if (running) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawPaintedBackdrop(canvas: Canvas, w: Float, h: Float, theme: ArenaTheme) {
        val bg = assets.getBackground(theme)
        // Center-crop scale so the painted arena fills the entire screen cleanly with NO black bars
        val scale = maxOf(w / bg.width.toFloat(), h / bg.height.toFloat())
        val drawW = bg.width * scale
        val drawH = bg.height * scale
        val left = (w - drawW) * 0.5f
        // Align the painted sandy ground line smoothly with our world GROUND_Y!
        val groundScreenY = offsetY + StageCatalog.GROUND_Y * worldScale
        val paintedGroundRatio = 0.84f
        val idealTop = groundScreenY - drawH * paintedGroundRatio
        val top = idealTop.coerceIn(h - drawH, 0f)

        srcRect.set(0, 0, bg.width, bg.height)
        rectF.set(left, top, left + drawW, top + drawH)
        canvas.drawBitmap(bg, srcRect, rectF, bmpPaint)

        // Subtle atmospheric depth vignette so foreground castles pop crisply
        paint.color = when (theme) {
            ArenaTheme.ARABIAN_NIGHT -> 0x1F050818
            else -> 0x142A1205
        }
        canvas.drawRect(0f, 0f, w, h, paint)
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
        val totalW = StageCatalog.COLS * StageCatalog.BLOCK_W // 328f

        // Soft desert shadow beneath rolling siege wagon
        paint.color = 0x701A0E06
        rectF.set(baseX - 38f, StageCatalog.GROUND_Y - 12f, baseX + totalW + 46f, StageCatalog.GROUND_Y + 20f)
        canvas.drawOval(rectF, paint)

        // Draw hand-painted Arabian gilded-ram rolling siege wagon!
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
        val poleTopY = StageCatalog.DECK_Y - 145f
        strokePaint.color = 0xFFE8C166.toInt()
        strokePaint.strokeWidth = 5f
        canvas.drawLine(poleX, StageCatalog.DECK_Y - 8f, poleX, poleTopY, strokePaint)
        paint.color = 0xFFFFD166.toInt()
        canvas.drawCircle(poleX, poleTopY, 6.5f, paint)

        val flagDir = if (isPlayer) -1f else 1f
        val wave = sin(engine.elapsedTime * 5.6f + if (isPlayer) 0f else 2f) * 7f
        paint.color = if (isPlayer) 0xFF10B981.toInt() else 0xFFEF4444.toInt()
        path.reset()
        path.moveTo(poleX, poleTopY + 6f)
        path.quadTo(poleX + flagDir * 28f, poleTopY + 3f + wave, poleX + flagDir * 58f, poleTopY + 16f + wave)
        path.lineTo(poleX + flagDir * 44f, poleTopY + 28f + wave * 0.6f)
        path.lineTo(poleX + flagDir * 58f, poleTopY + 40f + wave)
        path.quadTo(poleX + flagDir * 28f, poleTopY + 38f, poleX, poleTopY + 40f)
        path.close()
        canvas.drawPath(path, paint)
        strokePaint.color = 0xFFFFE066.toInt()
        strokePaint.strokeWidth = 2f
        canvas.drawPath(path, strokePaint)
    }

    private fun drawBlocks(canvas: Canvas, isPlayer: Boolean) {
        for (b in engine.blocks) {
            if (!b.alive || b.isPlayer != isPlayer) continue
            val hpRatio = (b.hp / b.maxHp).coerceIn(0f, 1f)
            val bmp = assets.getBlock(b.material)
            val p = if (b.flashTimer > 0f) flashBmpPaint else bmpPaint

            // Slight overlap (2px) so castle masonry looks solidly interlocked
            srcRect.set(0, 0, bmp.width, bmp.height)
            rectF.set(b.x - 2f, b.y - 3f, b.x + b.w + 2f, b.y + b.h + 2f)
            canvas.drawBitmap(bmp, srcRect, rectF, p)

            // Painted turquoise & gold Arabian crescent dome on front parapet
            if (b.isRoofDome) {
                val dome = assets.roofDome
                val domeW = b.w * 1.12f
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

            // Crisp progressive battle damage cracks when weakened
            if (hpRatio < 0.72f) {
                strokePaint.color = 0xEE180D05.toInt()
                strokePaint.strokeWidth = 3.2f
                canvas.drawLine(b.x + 14f, b.y + 12f, b.centerX + 2f, b.centerY + 4f, strokePaint)
                canvas.drawLine(b.centerX + 2f, b.centerY + 4f, b.x + b.w - 16f, b.y + b.h - 16f, strokePaint)
            }
            if (hpRatio < 0.40f) {
                strokePaint.color = 0xFF0F0602.toInt()
                strokePaint.strokeWidth = 3.8f
                canvas.drawLine(b.x + b.w - 14f, b.y + 14f, b.centerX - 4f, b.centerY + 2f, strokePaint)
                canvas.drawLine(b.centerX - 4f, b.centerY + 2f, b.x + 12f, b.y + b.h - 12f, strokePaint)
                // Smoke embers on nearly broken blocks
                paint.color = 0x55FF4500
                canvas.drawRect(b.x + 4f, b.y + 4f, b.x + b.w - 4f, b.y + b.h - 4f, paint)
            }
        }
    }

    private fun drawMountedCannon(canvas: Canvas, isPlayer: Boolean) {
        val (cx, cy) = if (isPlayer) engine.getPlayerCannonOrigin() else engine.getEnemyCannonOrigin()
        val recoil = if (isPlayer) engine.playerCannonRecoil else engine.enemyCannonRecoil
        val angleDeg = if (isPlayer) engine.playerCannonAngleDeg else -engine.enemyCannonAngleDeg
        val cannonBmp = if (isPlayer) assets.cannonRight else assets.cannonLeft

        canvas.save()
        val kickX = (if (isPlayer) -1f else 1f) * recoil * 14f
        canvas.translate(cx + kickX, cy)
        val rot = (angleDeg + (if (isPlayer) 26f else -26f)).coerceIn(-38f, 38f)
        canvas.rotate(rot * 0.55f)

        val cw = 94f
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
            val bob = sin(h.animPhase) * 3.0f
            val cx = h.x
            val cy = h.y + bob

            // Selection spotlight & bouncing golden pointer above active player hero
            if (h.id == activePlayerId) {
                val pulse = 1f + 0.12f * sin(engine.elapsedTime * 6.5f)
                paint.color = 0x44FFD166
                canvas.drawOval(cx - 40f * pulse, cy + 26f, cx + 40f * pulse, cy + 44f, paint)
                strokePaint.color = 0xFFFFE066.toInt()
                strokePaint.strokeWidth = 3.8f
                canvas.drawOval(cx - 40f * pulse, cy + 26f, cx + 40f * pulse, cy + 44f, strokePaint)

                // Golden chevron arrow overhead
                val ay = cy - 66f + sin(engine.elapsedTime * 7.5f) * 5f
                paint.color = 0xFFFFE066.toInt()
                path.reset()
                path.moveTo(cx - 13f, ay - 12f)
                path.lineTo(cx + 13f, ay - 12f)
                path.lineTo(cx, ay + 4f)
                path.close()
                canvas.drawPath(path, paint)
                strokePaint.color = 0xFF7C2D12.toInt()
                strokePaint.strokeWidth = 2.5f
                canvas.drawPath(path, strokePaint)
            }

            // Draw hand-painted stylized Arabian Hero sprite with squash/stretch recoil!
            val bmp = assets.getHero(h.type, facingRight = h.isPlayer)
            val p = if (h.flashTimer > 0f) flashBmpPaint else bmpPaint

            val recoilScaleX = 1f + h.recoilTimer * 0.45f
            val recoilScaleY = 1f - h.recoilTimer * 0.30f
            val spriteH = 92f * recoilScaleY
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
            val barW = 66f
            val barH = 9f
            val bx = cx - barW * 0.5f
            val by = cy - 52f
            paint.color = 0xDD0F172A.toInt()
            rectF.set(bx - 2f, by - 2f, bx + barW + 2f, by + barH + 2f)
            canvas.drawRoundRect(rectF, 5f, 5f, paint)

            val hpFrac = (h.hp / h.maxHp).coerceIn(0f, 1f)
            paint.color = when {
                h.isPlayer && hpFrac > 0.45f -> 0xFF22C55E.toInt()
                !h.isPlayer && hpFrac > 0.45f -> 0xFFEF4444.toInt()
                hpFrac > 0.22f -> 0xFFF59E0B.toInt()
                else -> 0xFFDC2626.toInt()
            }
            rectF.set(bx, by, bx + barW * hpFrac, by + barH)
            canvas.drawRoundRect(rectF, 4f, 4f, paint)
        }
    }

    private fun drawAimTrajectoryAndReticle(canvas: Canvas) {
        if (!engine.isDraggingAim || engine.phase != TurnPhase.PLAYER_AIM) return
        val shooter = engine.getActivePlayerHero() ?: return
        val (pts, impact) = engine.getAimTrajectoryPreview()
        if (pts.isEmpty()) return

        // Tactile drag ring indicator
        strokePaint.color = 0x99FFFBEB.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(engine.aimStartX, engine.aimStartY, 26f, strokePaint)
        canvas.drawLine(engine.aimStartX, engine.aimStartY, engine.aimCurrentX, engine.aimCurrentY, strokePaint)
        paint.color = 0xFFFFD166.toInt()
        canvas.drawCircle(engine.aimCurrentX, engine.aimCurrentY, 12f, paint)

        // Bright, unmistakable luminous golden trajectory arc across the sky!
        val total = pts.size
        for (i in 0 until total) {
            val (px, py) = pts[i]
            val frac = 1f - (i.toFloat() / total.toFloat()) * 0.55f
            val rad = 5.5f + frac * 5.0f
            // Dark outline so dots stay super crisp over bright skies
            paint.color = Color.argb((frac * 200).toInt(), 30, 15, 5)
            canvas.drawCircle(px, py, rad + 2.5f, paint)
            paint.color = Color.argb((frac * 255).toInt(), 255, 224, 96)
            canvas.drawCircle(px, py, rad, paint)
        }

        // Pulsing Target Reticle at predicted impact point!
        if (impact != null) {
            val (ix, iy) = impact
            val pulse = 1f + 0.16f * sin(engine.elapsedTime * 10f)
            val rr = 28f * pulse
            paint.color = 0x44EF4444
            canvas.drawCircle(ix, iy, rr, paint)
            strokePaint.color = 0xFFFFE066.toInt()
            strokePaint.strokeWidth = 4.2f
            canvas.drawCircle(ix, iy, rr, strokePaint)
            strokePaint.color = 0xFFEF4444.toInt()
            strokePaint.strokeWidth = 3.2f
            canvas.drawLine(ix - rr - 10f, iy, ix + rr + 10f, iy, strokePaint)
            canvas.drawLine(ix, iy - rr - 10f, ix, iy + rr + 10f, strokePaint)
        }

        // Bold Power % Badge above shooter
        val powerTxt = "${engine.aimPowerPct}%"
        textOutlinePaint.textSize = 34f
        textPaint.textSize = 34f
        textPaint.color = 0xFFFFE066.toInt()
        canvas.drawText(powerTxt, shooter.x, shooter.y - 84f, textOutlinePaint)
        canvas.drawText(powerTxt, shooter.x, shooter.y - 84f, textPaint)
    }

    private fun drawProjectiles(canvas: Canvas) {
        for (p in engine.projectiles) {
            if (!p.active) continue

            // Rich fiery contrail
            val n = p.trail.size
            for (i in 0 until n) {
                val (tx, ty) = p.trail[i]
                val frac = (i + 1).toFloat() / (n + 1).toFloat()
                paint.color = Color.argb((frac * 180).toInt(), 255, 165, 40)
                canvas.drawCircle(tx, ty, p.radius * frac * 0.95f, paint)
            }

            // Bright outer glow halo so player NEVER loses sight of their shot!
            paint.color = 0x66FFD166
            canvas.drawCircle(p.x, p.y, p.radius * 1.65f, paint)

            when (p.heroType) {
                HeroType.SNIPER -> {
                    val angle = atan2(p.vy, p.vx)
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    canvas.rotate(Math.toDegrees(angle.toDouble()).toFloat())
                    paint.color = 0xFF10B981.toInt()
                    canvas.drawRect(-26f, -5f, 16f, 5f, paint)
                    paint.color = 0xFFFFF1B8.toInt()
                    path.reset()
                    path.moveTo(30f, 0f)
                    path.lineTo(12f, -10f)
                    path.lineTo(12f, 10f)
                    path.close()
                    canvas.drawPath(path, paint)
                    canvas.restore()
                }
                HeroType.TRIFIRE -> {
                    paint.color = 0xFF7C3AED.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius + 5f, paint)
                    paint.color = 0xFFFF6B00.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius, paint)
                    paint.color = 0xFFFFF8DC.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius * 0.55f, paint)
                }
                HeroType.CRUSHER -> {
                    paint.color = 0xFFFF6B00.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius + 4f, paint)
                    paint.color = 0xFF57534E.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius, paint)
                    strokePaint.color = 0xFFFFE066.toInt()
                    strokePaint.strokeWidth = 3.5f
                    canvas.drawCircle(p.x, p.y, p.radius - 2f, strokePaint)
                }
                HeroType.HEALER -> {
                    paint.color = 0xFF14B8A6.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius + 3f, paint)
                    paint.color = 0xFFA7F3D0.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius * 0.58f, paint)
                }
                HeroType.BOMBER -> {
                    paint.color = 0xFF1E293B.toInt()
                    canvas.drawCircle(p.x, p.y, p.radius, paint)
                    strokePaint.color = 0xFFFFB703.toInt()
                    strokePaint.strokeWidth = 3f
                    canvas.drawCircle(p.x, p.y, p.radius, strokePaint)
                    paint.color = 0xFFFF5722.toInt()
                    canvas.drawCircle(p.x - 5f, p.y - 8f, 7f, paint)
                    paint.color = 0xFFFFF1B8.toInt()
                    canvas.drawCircle(p.x - 5f, p.y - 8f, 3.8f, paint)
                }
            }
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
