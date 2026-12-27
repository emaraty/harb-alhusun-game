package com.emaraty.harbalhusun

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class MainActivity : Activity(), BattleListener {

    private enum class ScreenMode {
        HOME,
        BATTLE,
        CASTLE,
        STAGES,
        SETTINGS,
        PAUSE,
        RESULT
    }

    private lateinit var storage: GameStorage
    private lateinit var sound: SoundEngine
    private lateinit var assets: GameAssets
    private lateinit var engine: BattleEngine
    private lateinit var canvasView: GameCanvasView

    private lateinit var rootLayout: FrameLayout
    private lateinit var overlayLayer: FrameLayout
    private lateinit var battleHudLayer: FrameLayout

    private var currentScreen: ScreenMode = ScreenMode.HOME
    private var previousScreenBeforeSettings: ScreenMode = ScreenMode.HOME

    private var lastResultVictory: Boolean = false
    private var lastResultStage: StageDef = StageCatalog.getStage(1)
    private var lastResultGold: Int = 0
    private var lastResultTrophies: Int = 0

    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0

    // Dynamic Battle HUD references
    private var hudTurnBanner: TextView? = null
    private var hudStageWindBadge: TextView? = null
    private var hudPlayerHpFill: View? = null
    private var hudEnemyHpFill: View? = null
    private var hudHeroBar: LinearLayout? = null
    private var hudHealBtn: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            storage = GameStorage(this)
            Strings.isArabic = storage.isArabic
            sound = SoundEngine(this, storage)
            assets = GameAssets(this)
            engine = BattleEngine(storage, sound).also { it.listener = this }

            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            rootLayout = FrameLayout(this).apply {
                setBackgroundColor(0xFF140D22.toInt())
            }

            canvasView = GameCanvasView(this, engine, assets)
            rootLayout.addView(
                canvasView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            battleHudLayer = FrameLayout(this)
            rootLayout.addView(
                battleHudLayer,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            overlayLayer = FrameLayout(this)
            rootLayout.addView(
                overlayLayer,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            rootLayout.setOnApplyWindowInsetsListener { _, insets ->
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val cutout = insets.displayCutout
                        insetLeft = cutout?.safeInsetLeft ?: 0
                        insetTop = cutout?.safeInsetTop ?: 0
                        insetRight = cutout?.safeInsetRight ?: 0
                        insetBottom = cutout?.safeInsetBottom ?: 0
                    }
                    applySafeMargins()
                } catch (_: Throwable) {
                }
                insets
            }

            setContentView(rootLayout)

            engine.startDemoBackdrop()
            showScreen(ScreenMode.HOME)

            rootLayout.post {
                applyImmersiveFullscreen()
            }
        } catch (t: Throwable) {
            val errTv = TextView(this).apply {
                text = "Startup Error:\n${t.javaClass.simpleName}: ${t.message}\n${t.stackTraceToString().take(800)}"
                setTextColor(Color.WHITE)
                setBackgroundColor(0xFF1F1228.toInt())
                setPadding(32, 32, 32, 32)
            }
            setContentView(errTv)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveFullscreen()
    }

    override fun onResume() {
        super.onResume()
        if (::rootLayout.isInitialized) rootLayout.post { applyImmersiveFullscreen() }
        if (::canvasView.isInitialized) canvasView.resumeLoop()
    }

    override fun onPause() {
        super.onPause()
        if (::engine.isInitialized && currentScreen == ScreenMode.BATTLE && !engine.demoMode && !engine.paused) {
            engine.paused = true
            showScreen(ScreenMode.PAUSE)
        }
        if (::canvasView.isInitialized) canvasView.pauseLoop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::canvasView.isInitialized) canvasView.requestLayout()
        if (::rootLayout.isInitialized) {
            rootLayout.post {
                applyImmersiveFullscreen()
                renderCurrentScreen()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (currentScreen) {
            ScreenMode.BATTLE -> {
                sound.playClick()
                engine.paused = true
                showScreen(ScreenMode.PAUSE)
            }
            ScreenMode.PAUSE -> {
                sound.playClick()
                engine.paused = false
                showScreen(ScreenMode.BATTLE)
            }
            ScreenMode.SETTINGS -> {
                sound.playClick()
                showScreen(previousScreenBeforeSettings)
            }
            ScreenMode.CASTLE, ScreenMode.STAGES, ScreenMode.RESULT -> {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.HOME)
            }
            ScreenMode.HOME -> finish()
        }
    }

    override fun onHudChanged() {
        runOnUiThread {
            if (currentScreen == ScreenMode.BATTLE) updateBattleHudValues()
        }
    }

    override fun onBattleFinished(victory: Boolean, stage: StageDef, goldEarned: Int, trophiesEarned: Int) {
        runOnUiThread {
            lastResultVictory = victory
            lastResultStage = stage
            lastResultGold = goldEarned
            lastResultTrophies = trophiesEarned
            showScreen(ScreenMode.RESULT)
        }
    }

    private fun applyImmersiveFullscreen() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = lp
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    )
            }
        } catch (_: Throwable) {
        }
    }

    private fun applySafeMargins() {
        val padL = maxOf(insetLeft, dp(10))
        val padT = maxOf(insetTop, dp(8))
        val padR = maxOf(insetRight, dp(10))
        val padB = maxOf(insetBottom, dp(8))
        battleHudLayer.setPadding(padL, padT, padR, padB)
        overlayLayer.setPadding(padL, padT, padR, padB)
    }

    private fun showScreen(mode: ScreenMode) {
        currentScreen = mode
        renderCurrentScreen()
    }

    private fun renderCurrentScreen() {
        applySafeMargins()
        val dir = if (Strings.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        rootLayout.layoutDirection = dir

        overlayLayer.removeAllViews()
        if (currentScreen == ScreenMode.BATTLE) {
            overlayLayer.visibility = View.GONE
            battleHudLayer.visibility = View.VISIBLE
            buildBattleHud()
            updateBattleHudValues()
            return
        }

        battleHudLayer.visibility = if (currentScreen == ScreenMode.PAUSE) {
            View.VISIBLE
        } else {
            View.GONE
        }
        overlayLayer.visibility = View.VISIBLE

        when (currentScreen) {
            ScreenMode.HOME -> buildHomeOverlay()
            ScreenMode.CASTLE -> buildCastleOverlay()
            ScreenMode.STAGES -> buildStagesOverlay()
            ScreenMode.SETTINGS -> buildSettingsOverlay()
            ScreenMode.PAUSE -> buildPauseOverlay()
            ScreenMode.RESULT -> buildResultOverlay()
            ScreenMode.BATTLE -> {}
        }
    }

    // -------------------------------------------------------------------------
    // HOME OVERLAY (GLOSSY MOBILE GAME MENU OVER LIVE PAINTED CASTLES)
    // -------------------------------------------------------------------------
    private fun buildHomeOverlay() {
        val container = FrameLayout(this)

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        topBar.addView(makeStatPill("🪙 ${storage.gold}", 0xDD3A220A.toInt(), 0xFFFFD166.toInt()))
        topBar.addView(makeSpacer(dp(7)))
        topBar.addView(makeStatPill("🏆 ${storage.trophies}", 0xDD1A2B4C.toInt(), 0xFF60A5FA.toInt()))
        topBar.addView(makeSpacer(dp(7)))
        topBar.addView(makeStatPill("${Strings.stage} ${storage.currentStage}/10", 0xDD133A2E.toInt(), 0xFF34D399.toInt()))

        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        topBar.addView(
            makeGlossyButton(
                if (Strings.isArabic) "EN" else "عربي",
                0xFF5B21B6.toInt(), 0xFF3B0764.toInt(), 0xFFFDE047.toInt(),
                textSizeSp = 13f, padH = dp(14), padV = dp(7)
            ) {
                sound.playClick()
                storage.isArabic = !storage.isArabic
                renderCurrentScreen()
            }
        )
        topBar.addView(makeSpacer(dp(8)))
        topBar.addView(
            makeGlossyButton(
                "⚙ ${Strings.settings}",
                0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(),
                textSizeSp = 13f, padH = dp(14), padV = dp(7)
            ) {
                sound.playClick()
                previousScreenBeforeSettings = ScreenMode.HOME
                showScreen(ScreenMode.SETTINGS)
            }
        )

        container.addView(
            topBar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )

        // Center Royal Crest + Battle Panel
        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(12), dp(24), dp(14))
            background = makeGlossyPanel(0xCC241338.toInt(), 0xCC12091E.toInt(), 0xFFFFD166.toInt(), dp(22), dp(2))
        }

        // Painted Royal Emblem Crest beside Title
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val crestImg = ImageView(this).apply {
            setImageBitmap(assets.uiLogoCrest)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        headerRow.addView(crestImg, LinearLayout.LayoutParams(dp(74), dp(58)))
        headerRow.addView(makeSpacer(dp(10)))

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val title = TextView(this).apply {
            text = Strings.appTitle
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(8f, 0f, 4f, 0xEE000000.toInt())
        }
        val subtitle = TextView(this).apply {
            text = "${Strings.appSubtitle} • ${Strings.stage} ${storage.currentStage}: ${Strings.stageName(storage.currentStage)}"
            setTextColor(0xFFF8FAFC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
        }
        titleCol.addView(title)
        titleCol.addView(subtitle)
        headerRow.addView(titleCol)

        centerCol.addView(headerRow)
        centerCol.addView(makeSpacer(dp(11)))

        // Primary Emerald-Gold Glossy BATTLE Button
        val playBtn = makeGlossyButton(
            "🔥  ${Strings.play}  —  ${Strings.stage} ${storage.currentStage}",
            0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFFFFF1A8.toInt(),
            textSizeSp = 18f, padH = dp(32), padV = dp(11)
        ) {
            sound.playClick()
            engine.startBattle(storage.currentStage)
            showScreen(ScreenMode.BATTLE)
        }
        centerCol.addView(playBtn)
        centerCol.addView(makeSpacer(dp(10)))

        val rowBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowBtns.addView(
            makeGlossyButton(
                "🏰 ${Strings.myCastle}",
                0xFFD97706.toInt(), 0xFF92400E.toInt(), 0xFFFDE68A.toInt(),
                textSizeSp = 14f, padH = dp(16), padV = dp(9)
            ) {
                sound.playClick()
                showScreen(ScreenMode.CASTLE)
            }
        )
        rowBtns.addView(makeSpacer(dp(8)))
        rowBtns.addView(
            makeGlossyButton(
                "🗺 ${Strings.stages}",
                0xFF2563EB.toInt(), 0xFF1E3A8A.toInt(), 0xFF93C5FD.toInt(),
                textSizeSp = 14f, padH = dp(16), padV = dp(9)
            ) {
                sound.playClick()
                showScreen(ScreenMode.STAGES)
            }
        )
        rowBtns.addView(makeSpacer(dp(8)))
        rowBtns.addView(
            makeGlossyButton(
                "🚪 ${Strings.exitApp}",
                0xFFDC2626.toInt(), 0xFF7F1D1D.toInt(), 0xFFFCA5A5.toInt(),
                textSizeSp = 13f, padH = dp(14), padV = dp(9)
            ) {
                sound.playClick()
                finish()
            }
        )
        centerCol.addView(rowBtns)

        container.addView(
            centerCol,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )

        overlayLayer.addView(
            container,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    // -------------------------------------------------------------------------
    // IN-BATTLE HUD (CASTLE VS CASTLE HP BARS + ILLUSTRATED HERO CARDS)
    // -------------------------------------------------------------------------
    private fun buildBattleHud() {
        battleHudLayer.removeAllViews()

        val topStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        // Row 1: Player Castle HP Bar | Stage & Wind Emblem | Enemy Castle HP Bar | Pause
        val barsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR // Always keep Player left, Enemy right matching battlefield!
        }

        val (pWrap, pFill) = makeCastleHpBar(isPlayer = true)
        hudPlayerHpFill = pFill
        barsRow.addView(pWrap, LinearLayout.LayoutParams(0, dp(22), 1f))
        barsRow.addView(makeSpacer(dp(8)))

        hudStageWindBadge = TextView(this).apply {
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = makeGlossyPanel(0xDD2B1840.toInt(), 0xDD150C24.toInt(), 0xFFFFD166.toInt(), dp(12), dp(1))
        }
        barsRow.addView(hudStageWindBadge)
        barsRow.addView(makeSpacer(dp(8)))

        val (eWrap, eFill) = makeCastleHpBar(isPlayer = false)
        hudEnemyHpFill = eFill
        barsRow.addView(eWrap, LinearLayout.LayoutParams(0, dp(22), 1f))
        barsRow.addView(makeSpacer(dp(8)))

        val pauseBtn = makeGlossyButton(
            "⏸", 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFFFD166.toInt(),
            textSizeSp = 15f, padH = dp(13), padV = dp(5)
        ) {
            sound.playClick()
            engine.paused = true
            showScreen(ScreenMode.PAUSE)
        }
        barsRow.addView(pauseBtn)

        topStack.addView(barsRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        topStack.addView(makeSpacer(dp(5)))

        // Row 2: Live Turn / Action Hint Pill
        hudTurnBanner = TextView(this).apply {
            setTextColor(0xFFFFFBEB.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(4), dp(16), dp(4))
            background = makeGlossyPanel(0xCC3B1E08.toInt(), 0xCC1E0E04.toInt(), 0xFFFBBF24.toInt(), dp(14), dp(1))
        }
        topStack.addView(hudTurnBanner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        battleHudLayer.addView(
            topStack,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )

        // Bottom Illustrated 3-Hero Selector Bar + Quick Heal button
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        hudHeroBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottomRow.addView(hudHeroBar)

        hudHealBtn = makeGlossyButton(
            "✨ ${Strings.healCast}",
            0xFF14B8A6.toInt(), 0xFF0F766E.toInt(), 0xFF99F6E4.toInt(),
            textSizeSp = 13.5f, padH = dp(16), padV = dp(10)
        ) {
            engine.castHealerQuickSelf()
        }.apply { visibility = View.GONE }

        bottomRow.addView(makeSpacer(dp(8)))
        bottomRow.addView(hudHealBtn)

        battleHudLayer.addView(
            bottomRow,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        )
    }

    private fun makeCastleHpBar(isPlayer: Boolean): Pair<FrameLayout, View> {
        val wrap = FrameLayout(this).apply {
            background = makeGlossyPanel(0xDD1A1426.toInt(), 0xDD0B0812.toInt(), 0xFFFFD166.toInt(), dp(11), dp(2))
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val fill = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (isPlayer) intArrayOf(0xFF4ADE80.toInt(), 0xFF15803D.toInt())
                else intArrayOf(0xFFF87171.toInt(), 0xFFB91C1C.toInt())
            ).apply { cornerRadius = dp(8).toFloat() }
        }
        val fillLp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        wrap.addView(fill, fillLp)

        val lbl = TextView(this).apply {
            text = if (isPlayer) Strings.t("🏰 قلعتك", "🏰 YOUR CASTLE") else Strings.t("🔥 قلعة الخصم", "🔥 ENEMY")
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, 0xDD000000.toInt())
        }
        wrap.addView(lbl, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return wrap to fill
    }

    private fun updateBattleHudValues() {
        val st = engine.currentStage
        val w = st.wind.toInt()
        val windTxt = when {
            abs(w) < 6 -> Strings.calmWind
            w > 0 -> "→ $w"
            else -> "← ${abs(w)}"
        }
        hudStageWindBadge?.text = "⚔ ${Strings.stage} ${st.number}  •  💨 $windTxt"

        // Update Castle HP Fill Bars smoothly
        hudPlayerHpFill?.let { fill ->
            val parentW = (fill.parent as? View)?.width ?: 0
            if (parentW > 0) {
                val frac = engine.getPlayerCastleHpFraction()
                fill.layoutParams = fill.layoutParams.apply {
                    width = ((parentW - dp(6)) * frac).toInt().coerceAtLeast(0)
                }
                fill.requestLayout()
            }
        }
        hudEnemyHpFill?.let { fill ->
            val parentW = (fill.parent as? View)?.width ?: 0
            if (parentW > 0) {
                val frac = engine.getEnemyCastleHpFraction()
                fill.layoutParams = fill.layoutParams.apply {
                    width = ((parentW - dp(6)) * frac).toInt().coerceAtLeast(0)
                }
                fill.requestLayout()
            }
        }

        val bannerText = when {
            engine.hasSplittableTriFireInFlight() -> "⚡ ${Strings.tapToSplit}"
            engine.phase == TurnPhase.PLAYER_AIM -> "🎯 ${Strings.yourTurn}"
            engine.phase == TurnPhase.AI_THINK || engine.phase == TurnPhase.PROJECTILE_FLIGHT || engine.phase == TurnPhase.SETTLING ->
                "🛡 ${Strings.enemyTurn}"
            else -> ""
        }
        hudTurnBanner?.text = bannerText
        hudTurnBanner?.visibility = if (bannerText.isEmpty()) View.INVISIBLE else View.VISIBLE

        // Rebuild Illustrated Hero Selector Cards
        val bar = hudHeroBar ?: return
        bar.removeAllViews()
        val activeHero = engine.getActivePlayerHero()

        for (h in engine.playerHeroes) {
            val isSelected = (activeHero?.id == h.id && h.alive)
            val topCol = when {
                !h.alive -> 0xBB27272A.toInt()
                isSelected -> 0xEE78350F.toInt()
                else -> 0xCC1E293B.toInt()
            }
            val botCol = when {
                !h.alive -> 0xBB18181B.toInt()
                isSelected -> 0xEE451A03.toInt()
                else -> 0xCC0F172A.toInt()
            }
            val borderCol = when {
                !h.alive -> 0xFF52525B.toInt()
                isSelected -> 0xFFFFE066.toInt()
                else -> h.type.primaryColor
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(4), dp(10), dp(4))
                background = makeGlossyPanel(topCol, botCol, borderCol, dp(14), if (isSelected) dp(2) else dp(1))
                alpha = if (h.alive) 1f else 0.42f
                isClickable = h.alive
                setOnClickListener { engine.selectPlayerHeroById(h.id) }
            }

            // Real painted Hero Portrait thumbnail!
            val avatar = ImageView(this).apply {
                setImageBitmap(assets.getHero(h.type, facingRight = true))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            card.addView(avatar, LinearLayout.LayoutParams(dp(34), dp(34)))
            card.addView(makeSpacer(dp(6)))

            val infoCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val nameTv = TextView(this).apply {
                text = "${Strings.heroName(h.type)} ${Strings.levelShort}${h.level}"
                setTextColor(if (isSelected) 0xFFFFE57F.toInt() else Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val hpTv = TextView(this).apply {
                text = if (h.alive) "❤ ${h.hp.toInt()}/${h.maxHp.toInt()}" else "✖"
                setTextColor(if (h.alive) 0xFF86EFAC.toInt() else 0xFFFCA5A5.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            }
            infoCol.addView(nameTv)
            infoCol.addView(hpTv)
            card.addView(infoCol)

            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            bar.addView(card, lp)
        }

        val showHeal = (engine.phase == TurnPhase.PLAYER_AIM && activeHero?.type == HeroType.HEALER && activeHero.alive)
        hudHealBtn?.visibility = if (showHeal) View.VISIBLE else View.GONE
    }

    // -------------------------------------------------------------------------
    // MY CASTLE & UPGRADES OVERLAY (WITH PAINTED HERO & BLOCK PORTRAITS)
    // -------------------------------------------------------------------------
    private fun buildCastleOverlay() {
        val dim = FrameLayout(this).apply { setBackgroundColor(0xB8090714.toInt()) }

        val modal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = makeGlossyPanel(0xF2241638.toInt(), 0xF2120B1F.toInt(), 0xFFFFD166.toInt(), dp(20), dp(2))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "🏰  ${Strings.myCastle}"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        header.addView(title)
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(makeStatPill("🪙 ${storage.gold}", 0xDD3A220A.toInt(), 0xFFFFD166.toInt()))
        header.addView(makeSpacer(dp(8)))
        header.addView(
            makeGlossyButton(Strings.back, 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(14), dp(6)) {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.HOME)
            }
        )
        modal.addView(header)
        modal.addView(makeSpacer(dp(8)))

        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val topGrid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Blueprint selector box
        val bpBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = makeGlossyPanel(0xFF281C40.toInt(), 0xFF1A122B.toInt(), 0xFF64748B.toInt(), dp(14), dp(1))
        }
        bpBox.addView(makeSectionLabel(Strings.castleStyle))
        val bpRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in 0..2) {
            val active = (storage.castleBlueprint == i)
            val b = makeGlossyButton(
                Strings.blueprintName(i),
                if (active) 0xFF22C55E.toInt() else 0xFF334155.toInt(),
                if (active) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (active) 0xFFFFE57F.toInt() else 0xFF64748B.toInt(),
                textSizeSp = 11.5f, padH = dp(8), padV = dp(7)
            ) {
                sound.playClick()
                storage.castleBlueprint = i
                engine.startDemoBackdrop()
                renderCurrentScreen()
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), dp(4), dp(3), 0)
            }
            bpRow.addView(b, lp)
        }
        bpBox.addView(bpRow)
        topGrid.addView(bpBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f))
        topGrid.addView(makeSpacer(dp(8)))

        // Wall Armor Upgrade box with real painted Block preview!
        val wallBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = makeGlossyPanel(0xFF281C40.toInt(), 0xFF1A122B.toInt(), 0xFF64748B.toInt(), dp(14), dp(1))
        }
        val curMat = BlockMaterial.fromTier(storage.wallTier)
        val blockIcon = ImageView(this).apply {
            setImageBitmap(assets.getBlock(curMat))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        wallBox.addView(blockIcon, LinearLayout.LayoutParams(dp(44), dp(44)))
        wallBox.addView(makeSpacer(dp(8)))

        val wallCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wallCol.addView(makeSectionLabel("${Strings.wallArmor}: ${Strings.materialName(curMat)}"))
        val wallCost = storage.getWallUpgradeCost()
        val wallBtnText = if (wallCost > 0) {
            val nextMat = BlockMaterial.fromTier(storage.wallTier + 1)
            "⬆ ${Strings.materialName(nextMat)} (🪙 $wallCost)"
        } else {
            "★ ${Strings.maxLevel}"
        }
        val wallBtn = makeGlossyButton(
            wallBtnText,
            if (wallCost > 0) 0xFFD97706.toInt() else 0xFF475569.toInt(),
            if (wallCost > 0) 0xFF92400E.toInt() else 0xFF1E293B.toInt(),
            if (wallCost > 0) 0xFFFDE68A.toInt() else 0xFF94A3B8.toInt(),
            textSizeSp = 11.5f, padH = dp(10), padV = dp(6)
        ) {
            if (wallCost <= 0) return@makeGlossyButton
            if (storage.gold >= wallCost) {
                storage.gold -= wallCost
                storage.wallTier += 1
                sound.playHeal()
                engine.startDemoBackdrop()
                renderCurrentScreen()
            } else {
                Toast.makeText(this, Strings.notEnoughGold, Toast.LENGTH_SHORT).show()
            }
        }
        wallCol.addView(wallBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        wallBox.addView(wallCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topGrid.addView(wallBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.05f))

        body.addView(topGrid)
        body.addView(makeSpacer(dp(10)))
        body.addView(makeSectionLabel(Strings.squadTitle))
        body.addView(makeSpacer(dp(6)))

        // All 5 Illustrated Hero Cards
        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val heroesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val squad = storage.getSelectedSquad().toMutableList()

        for (type in HeroType.values()) {
            val inSquad = squad.contains(type)
            val lvl = storage.getHeroLevel(type)
            val cost = storage.getHeroUpgradeCost(type)

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = makeGlossyPanel(
                    if (inSquad) 0xFF2E204D.toInt() else 0xFF1C1D30.toInt(),
                    if (inSquad) 0xFF1A112E.toInt() else 0xFF11121F.toInt(),
                    if (inSquad) 0xFFFFE066.toInt() else type.primaryColor,
                    dp(16),
                    if (inSquad) dp(2) else dp(1)
                )
            }

            // Real painted Hero Portrait!
            val portrait = ImageView(this).apply {
                setImageBitmap(assets.getHero(type, facingRight = true))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            card.addView(portrait, LinearLayout.LayoutParams(dp(64), dp(64)))

            val badge = TextView(this).apply {
                text = "${Strings.heroName(type)} (${Strings.levelShort}$lvl)"
                setTextColor(type.accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            val desc = TextView(this).apply {
                text = Strings.heroDesc(type)
                setTextColor(0xFFCBD5E1.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                gravity = Gravity.CENTER
                minLines = 2
            }
            val stats = TextView(this).apply {
                val hp = (type.baseHp * (1f + (lvl - 1) * 0.15f)).toInt()
                val dmg = (type.baseDamage * (1f + (lvl - 1) * 0.16f)).toInt()
                text = "❤ $hp   ⚔ $dmg"
                setTextColor(0xFFFDE68A.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                gravity = Gravity.CENTER
            }

            val equipBtn = makeGlossyButton(
                if (inSquad) "✓ ${Strings.equipped}" else "+ ${Strings.select}",
                if (inSquad) 0xFF22C55E.toInt() else 0xFF334155.toInt(),
                if (inSquad) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (inSquad) 0xFF86EFAC.toInt() else 0xFF94A3B8.toInt(),
                textSizeSp = 11.5f, padH = dp(8), padV = dp(5)
            ) {
                if (!inSquad) {
                    sound.playClick()
                    val nextSquad = squad.toMutableList()
                    if (nextSquad.size >= 3) nextSquad.removeAt(0)
                    nextSquad.add(type)
                    storage.setSelectedSquad(nextSquad)
                    engine.startDemoBackdrop()
                    renderCurrentScreen()
                }
            }

            val upgBtn = makeGlossyButton(
                if (lvl < 5) "⬆ ${Strings.upgrade} 🪙$cost" else "★ ${Strings.maxLevel}",
                if (lvl < 5) 0xFFD97706.toInt() else 0xFF475569.toInt(),
                if (lvl < 5) 0xFF92400E.toInt() else 0xFF1E293B.toInt(),
                if (lvl < 5) 0xFFFFE57F.toInt() else 0xFF94A3B8.toInt(),
                textSizeSp = 11.5f, padH = dp(8), padV = dp(5)
            ) {
                if (lvl >= 5) return@makeGlossyButton
                if (storage.gold >= cost) {
                    storage.gold -= cost
                    storage.setHeroLevel(type, lvl + 1)
                    sound.playHeal()
                    engine.startDemoBackdrop()
                    renderCurrentScreen()
                } else {
                    Toast.makeText(this, Strings.notEnoughGold, Toast.LENGTH_SHORT).show()
                }
            }

            card.addView(badge)
            card.addView(desc)
            card.addView(stats)
            card.addView(makeSpacer(dp(5)))
            card.addView(equipBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(makeSpacer(dp(4)))
            card.addView(upgBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            val cardLp = LinearLayout.LayoutParams(dp(160), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            heroesRow.addView(card, cardLp)
        }
        hScroll.addView(heroesRow)
        body.addView(hScroll)

        scroll.addView(body)
        modal.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val modalLp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(12), dp(6), dp(12), dp(6))
        }
        dim.addView(modal, modalLp)
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // STAGE SELECT OVERLAY
    // -------------------------------------------------------------------------
    private fun buildStagesOverlay() {
        val dim = FrameLayout(this).apply { setBackgroundColor(0xB8090714.toInt()) }
        val modal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = makeGlossyPanel(0xF2241638.toInt(), 0xF2120B1F.toInt(), 0xFF60A5FA.toInt(), dp(20), dp(2))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "🗺  ${Strings.stages} (1 - 10)"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        header.addView(title)
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(
            makeGlossyButton(Strings.back, 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(14), dp(6)) {
                sound.playClick()
                showScreen(ScreenMode.HOME)
            }
        )
        modal.addView(header)
        modal.addView(makeSpacer(dp(10)))

        val scroll = ScrollView(this)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val unlockedMax = storage.unlockedStage

        for (rowIdx in 0..1) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            for (c in 0..4) {
                val stNum = rowIdx * 5 + c + 1
                val st = StageCatalog.getStage(stNum)
                val isUnlocked = stNum <= unlockedMax
                val icon = when (st.theme) {
                    ArenaTheme.SUNSET_OASIS -> "🌅"
                    ArenaTheme.ARABIAN_NIGHT -> "🌙"
                    ArenaTheme.GOLDEN_NOON -> "☀️"
                }

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    background = makeGlossyPanel(
                        if (isUnlocked) 0xFF2D214A.toInt() else 0xFF181928.toInt(),
                        if (isUnlocked) 0xFF1B1430.toInt() else 0xFF10111C.toInt(),
                        if (stNum == storage.currentStage) 0xFFFFE066.toInt()
                        else if (isUnlocked) 0xFF38BDF8.toInt() else 0xFF334155.toInt(),
                        dp(14),
                        if (stNum == storage.currentStage) dp(2) else dp(1)
                    )
                    alpha = if (isUnlocked) 1f else 0.48f
                    isClickable = isUnlocked
                    setOnClickListener {
                        if (isUnlocked) {
                            sound.playClick()
                            engine.startBattle(stNum)
                            showScreen(ScreenMode.BATTLE)
                        }
                    }
                }

                card.addView(TextView(this).apply {
                    text = if (isUnlocked) "$icon ${Strings.stage} $stNum" else "🔒 $stNum"
                    setTextColor(if (isUnlocked) 0xFFFFE57F.toInt() else 0xFF94A3B8.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                })
                card.addView(TextView(this).apply {
                    text = Strings.stageName(stNum)
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    gravity = Gravity.CENTER
                })
                card.addView(TextView(this).apply {
                    text = "🪙 ${st.rewardGold}"
                    setTextColor(0xFF86EFAC.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    gravity = Gravity.CENTER
                })

                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                row.addView(card, lp)
            }
            grid.addView(row)
        }

        scroll.addView(grid)
        modal.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val modalLp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(14), dp(8), dp(14), dp(8))
        }
        dim.addView(modal, modalLp)
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // SETTINGS / PAUSE / RESULT OVERLAYS
    // -------------------------------------------------------------------------
    private fun buildSettingsOverlay() {
        val dim = FrameLayout(this).apply { setBackgroundColor(0xC0090714.toInt()) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(16), dp(24), dp(16))
            background = makeGlossyPanel(0xF5241638.toInt(), 0xF5120B1F.toInt(), 0xFFFFD166.toInt(), dp(20), dp(2))
        }

        card.addView(TextView(this).apply {
            text = "⚙  ${Strings.settings}"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        card.addView(makeSpacer(dp(12)))

        card.addView(
            makeGlossyButton("🌐  ${Strings.langButton}", 0xFF2563EB.toInt(), 0xFF1E3A8A.toInt(), 0xFF93C5FD.toInt(), 13.5f, dp(18), dp(9)) {
                sound.playClick()
                storage.isArabic = !storage.isArabic
                renderCurrentScreen()
            },
            LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(makeSpacer(dp(8)))

        card.addView(
            makeGlossyButton(
                "🔊  ${Strings.sound}: ${if (storage.soundEnabled) Strings.on else Strings.off}",
                if (storage.soundEnabled) 0xFF22C55E.toInt() else 0xFF475569.toInt(),
                if (storage.soundEnabled) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (storage.soundEnabled) 0xFF86EFAC.toInt() else 0xFF94A3B8.toInt(),
                13.5f, dp(18), dp(9)
            ) {
                storage.soundEnabled = !storage.soundEnabled
                sound.playClick()
                renderCurrentScreen()
            },
            LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(makeSpacer(dp(8)))

        card.addView(
            makeGlossyButton(
                "📳  ${Strings.vibration}: ${if (storage.vibrationEnabled) Strings.on else Strings.off}",
                if (storage.vibrationEnabled) 0xFF22C55E.toInt() else 0xFF475569.toInt(),
                if (storage.vibrationEnabled) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (storage.vibrationEnabled) 0xFF86EFAC.toInt() else 0xFF94A3B8.toInt(),
                13.5f, dp(18), dp(9)
            ) {
                storage.vibrationEnabled = !storage.vibrationEnabled
                sound.vibrate(30, 140)
                renderCurrentScreen()
            },
            LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(makeSpacer(dp(10)))

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottomRow.addView(
            makeGlossyButton("🗑 ${Strings.resetProgress}", 0xFFDC2626.toInt(), 0xFF7F1D1D.toInt(), 0xFFFCA5A5.toInt(), 12.5f, dp(14), dp(8)) {
                sound.playClick()
                storage.resetAllProgress()
                engine.startDemoBackdrop()
                Toast.makeText(this, Strings.resetDone, Toast.LENGTH_SHORT).show()
                showScreen(ScreenMode.HOME)
            }
        )
        bottomRow.addView(makeSpacer(dp(10)))
        bottomRow.addView(
            makeGlossyButton(Strings.close, 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFE2E8F0.toInt(), 13.5f, dp(22), dp(8)) {
                sound.playClick()
                showScreen(previousScreenBeforeSettings)
            }
        )
        card.addView(bottomRow)

        dim.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun buildPauseOverlay() {
        val dim = FrameLayout(this).apply { setBackgroundColor(0xC0090714.toInt()) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(18), dp(26), dp(18))
            background = makeGlossyPanel(0xF5241638.toInt(), 0xF5120B1F.toInt(), 0xFFFFD166.toInt(), dp(20), dp(2))
        }

        card.addView(TextView(this).apply {
            text = "⏸  ${Strings.pauseTitle}"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        card.addView(makeSpacer(dp(12)))

        val wLp = { LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) } }
        card.addView(makeGlossyButton("▶  ${Strings.resume}", 0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFF86EFAC.toInt(), 14.5f, dp(16), dp(9)) {
            sound.playClick()
            engine.paused = false
            showScreen(ScreenMode.BATTLE)
        }, wLp())
        card.addView(makeGlossyButton("🔄  ${Strings.restart}", 0xFFD97706.toInt(), 0xFF92400E.toInt(), 0xFFFDE68A.toInt(), 14f, dp(16), dp(9)) {
            sound.playClick()
            engine.startBattle(engine.currentStage.number)
            showScreen(ScreenMode.BATTLE)
        }, wLp())
        card.addView(makeGlossyButton("⚙  ${Strings.settings}", 0xFF2563EB.toInt(), 0xFF1E3A8A.toInt(), 0xFF93C5FD.toInt(), 14f, dp(16), dp(9)) {
            sound.playClick()
            previousScreenBeforeSettings = ScreenMode.PAUSE
            showScreen(ScreenMode.SETTINGS)
        }, wLp())
        card.addView(makeGlossyButton("🏠  ${Strings.exitToMenu}", 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(), 13.5f, dp(16), dp(8)) {
            sound.playClick()
            engine.startDemoBackdrop()
            showScreen(ScreenMode.HOME)
        }, wLp())
        card.addView(makeGlossyButton("🚪  ${Strings.exitApp}", 0xFFDC2626.toInt(), 0xFF7F1D1D.toInt(), 0xFFFCA5A5.toInt(), 13.5f, dp(16), dp(8)) {
            sound.playClick()
            finish()
        }, LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT))

        dim.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun buildResultOverlay() {
        val dim = FrameLayout(this).apply {
            setBackgroundColor(0xD4070512.toInt())
            isClickable = true
        }

        val borderCol = if (lastResultVictory) 0xFFFFE066.toInt() else 0xFFEF4444.toInt()
        val topBg = if (lastResultVictory) 0xFA261640.toInt() else 0xFA2D121D.toInt()
        val botBg = 0xFA11091D.toInt()

        val screenW = resources.displayMetrics.widthPixels
        val cardW = minOf((screenW * 0.86f).toInt(), dp(540))

        // Spacious 2-column landscape modal (Emblem + Stars on one side, Title + Rewards + 2-row Buttons on the other)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = makeGlossyPanel(topBg, botBg, borderCol, dp(22), dp(3))
            elevation = dp(10).toFloat()
        }

        // Column 1: Big Painted Victory Trophy / Defeat Shield + Stars
        val emblemCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(4), 0)
        }
        val crestImg = ImageView(this).apply {
            setImageBitmap(if (lastResultVictory) assets.uiVictoryCrest else assets.uiDefeatCrest)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        emblemCol.addView(crestImg, LinearLayout.LayoutParams(dp(118), dp(118)))
        emblemCol.addView(makeSpacer(dp(6)))

        if (lastResultVictory) {
            val stars = engine.getPlayerVictoryStars()
            val starStr = (1..3).joinToString(" ") { idx -> if (idx <= stars) "⭐" else "☆" }
            emblemCol.addView(TextView(this).apply {
                text = starStr
                setTextColor(0xFFFFE57F.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                gravity = Gravity.CENTER
            })
        } else {
            emblemCol.addView(TextView(this).apply {
                text = "⚔  ${Strings.stage} ${lastResultStage.number}"
                setTextColor(0xFFFCA5A5.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
            })
        }
        card.addView(emblemCol, LinearLayout.LayoutParams(dp(130), ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(makeSpacer(dp(16)))

        // Column 2: Clear Title, Stage Subtitle, Reward Pills, and Spacious 2-Row Buttons
        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        infoCol.addView(TextView(this).apply {
            text = if (lastResultVictory) Strings.victory else Strings.defeat
            setTextColor(if (lastResultVictory) 0xFFFFE57F.toInt() else 0xFFFCA5A5.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 3f, 0xEE000000.toInt())
        })
        infoCol.addView(TextView(this).apply {
            text = "${Strings.stage} ${lastResultStage.number} — ${Strings.stageName(lastResultStage.number)}"
            setTextColor(0xFFE2E8F0.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            gravity = Gravity.CENTER
        })
        infoCol.addView(makeSpacer(dp(10)))

        // Distinct High-Contrast Reward Pills Row
        val rewardRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rewardRow.addView(makeStatPill("+🪙 $lastResultGold", 0xFF3F260B.toInt(), 0xFFFFD166.toInt()))
        if (lastResultVictory && lastResultTrophies > 0) {
            rewardRow.addView(makeSpacer(dp(10)))
            rewardRow.addView(makeStatPill("+🏆 $lastResultTrophies", 0xFF1A2B4C.toInt(), 0xFF60A5FA.toInt()))
        }
        infoCol.addView(rewardRow)
        infoCol.addView(makeSpacer(dp(14)))

        // Row 1: Big Full-Width Primary CTA Button (Next Stage / Retry)
        val primaryBtn = if (lastResultVictory && lastResultStage.number < 10) {
            makeGlossyButton("⚔  ${Strings.nextStage}", 0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFFFFF1A8.toInt(), 16f, dp(16), dp(11)) {
                sound.playClick()
                engine.startBattle(lastResultStage.number + 1)
                showScreen(ScreenMode.BATTLE)
            }
        } else {
            makeGlossyButton("🔄  ${Strings.retry}", 0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFFFFF1A8.toInt(), 16f, dp(16), dp(11)) {
                sound.playClick()
                engine.startBattle(lastResultStage.number)
                showScreen(ScreenMode.BATTLE)
            }
        }
        infoCol.addView(primaryBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        infoCol.addView(makeSpacer(dp(9)))

        // Row 2: Two Equal-Width Secondary Buttons (My Castle | Main Menu) — NEVER squished!
        val secondaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        secondaryRow.addView(
            makeGlossyButton("🏰 ${Strings.myCastle}", 0xFFD97706.toInt(), 0xFF92400E.toInt(), 0xFFFDE68A.toInt(), 13f, dp(8), dp(9)) {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.CASTLE)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        secondaryRow.addView(makeSpacer(dp(8)))
        secondaryRow.addView(
            makeGlossyButton("🏠 ${Strings.exitToMenu}", 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(8), dp(9)) {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.HOME)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        infoCol.addView(secondaryRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        card.addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Wrap in ScrollView so even ultra-short screens never clip a single pixel
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(
                card,
                FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            )
        }
        dim.addView(scroll, FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // GLOSSY GAME UI HELPERS
    // -------------------------------------------------------------------------
    private fun makeStatPill(text: String, bgCol: Int, borderCol: Int): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = makeGlossyPanel(bgCol, 0xEE0D0A14.toInt(), borderCol, dp(14), dp(1))
    }

    private fun makeSectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(0xFFFFE57F.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun makeGlossyButton(
        label: String,
        topColor: Int,
        bottomColor: Int,
        borderColor: Int,
        textSizeSp: Float = 14f,
        padH: Int = dp(16),
        padV: Int = dp(8),
        onClick: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(padH, padV, padH, padV)
        setShadowLayer(4f, 0f, 2f, 0xCC000000.toInt())
        background = makeGlossyPanel(topColor, bottomColor, borderColor, dp(14), dp(2))
        elevation = dp(4).toFloat()
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun makeGlossyPanel(topCol: Int, botCol: Int, strokeCol: Int, radiusPx: Int, strokePx: Int): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(topCol, botCol)).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setStroke(strokePx, strokeCol)
        }

    private fun makeSpacer(sizePx: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
