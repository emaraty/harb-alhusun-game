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
    private lateinit var engine: BattleEngine
    private lateinit var canvasView: GameCanvasView

    private lateinit var rootLayout: FrameLayout
    private lateinit var overlayLayer: FrameLayout
    private lateinit var battleHudLayer: FrameLayout

    private var currentScreen: ScreenMode = ScreenMode.HOME
    private var previousScreenBeforeSettings: ScreenMode = ScreenMode.HOME

    // Cached last result
    private var lastResultVictory: Boolean = false
    private var lastResultStage: StageDef = StageCatalog.getStage(1)
    private var lastResultGold: Int = 0
    private var lastResultTrophies: Int = 0

    // Safe display cutout insets
    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0

    // Dynamic Battle HUD references
    private var hudTurnBanner: TextView? = null
    private var hudWindBadge: TextView? = null
    private var hudStageBadge: TextView? = null
    private var hudHeroBar: LinearLayout? = null
    private var hudHealBtn: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            storage = GameStorage(this)
            Strings.isArabic = storage.isArabic
            sound = SoundEngine(this, storage)
            engine = BattleEngine(storage, sound).also { it.listener = this }

            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            rootLayout = FrameLayout(this).apply {
                setBackgroundColor(0xFF140D22.toInt())
            }

            canvasView = GameCanvasView(this, engine)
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
        if (hasFocus) {
            applyImmersiveFullscreen()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::rootLayout.isInitialized) {
            rootLayout.post { applyImmersiveFullscreen() }
        }
        if (::canvasView.isInitialized) {
            canvasView.resumeLoop()
        }
    }

    override fun onPause() {
        super.onPause()
        // Auto-pause cleanly when user switches apps or locks screen during battle
        if (::engine.isInitialized && currentScreen == ScreenMode.BATTLE && !engine.demoMode && !engine.paused) {
            engine.paused = true
            showScreen(ScreenMode.PAUSE)
        }
        if (::canvasView.isInitialized) {
            canvasView.pauseLoop()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Smooth foldable fold/unfold transition (Samsung Z Fold) without restarting battle!
        if (::canvasView.isInitialized) {
            canvasView.requestLayout()
        }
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
            ScreenMode.CASTLE, ScreenMode.STAGES -> {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.HOME)
            }
            ScreenMode.RESULT -> {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.HOME)
            }
            ScreenMode.HOME -> {
                finish()
            }
        }
    }

    override fun onHudChanged() {
        runOnUiThread {
            if (currentScreen == ScreenMode.BATTLE) {
                updateBattleHudValues()
            }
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

        if (currentScreen == ScreenMode.PAUSE || currentScreen == ScreenMode.RESULT) {
            battleHudLayer.visibility = View.VISIBLE
        } else {
            battleHudLayer.visibility = View.GONE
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
    // HOME OVERLAY
    // -------------------------------------------------------------------------
    private fun buildHomeOverlay() {
        val container = FrameLayout(this)

        // Top stats & quick toggles row
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        topBar.addView(makeStatPill("🪙 ${storage.gold}", 0xFF2A1C12.toInt(), 0xFFF5C542.toInt()))
        topBar.addView(makeSpacer(dp(8)))
        topBar.addView(makeStatPill("🏆 ${storage.trophies}", 0xFF1D243B.toInt(), 0xFF60A5FA.toInt()))
        topBar.addView(makeSpacer(dp(8)))
        topBar.addView(
            makeStatPill(
                "${Strings.stage} ${storage.currentStage}/10",
                0xFF18312B.toInt(),
                0xFF34D399.toInt()
            )
        )

        val flex = View(this)
        topBar.addView(flex, LinearLayout.LayoutParams(0, 1, 1f))

        // Quick Arabic / English toggle right on Home screen
        val langBtn = makeButton(
            if (Strings.isArabic) "EN" else "عربي",
            0xFF2B2242.toInt(),
            0xFFEAB308.toInt(),
            textSizeSp = 13f,
            padH = dp(14),
            padV = dp(7)
        ) {
            sound.playClick()
            storage.isArabic = !storage.isArabic
            renderCurrentScreen()
        }
        topBar.addView(langBtn)
        topBar.addView(makeSpacer(dp(8)))

        val setBtn = makeButton(
            "⚙ ${Strings.settings}",
            0xFF23283D.toInt(),
            0xFF94A3B8.toInt(),
            textSizeSp = 13f,
            padH = dp(14),
            padV = dp(7)
        ) {
            sound.playClick()
            previousScreenBeforeSettings = ScreenMode.HOME
            showScreen(ScreenMode.SETTINGS)
        }
        topBar.addView(setBtn)

        container.addView(
            topBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        // Center Arabian Emblem + Action Panel
        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(14), dp(24), dp(16))
            background = makeRoundedBg(0xB8140E21.toInt(), 0xFFEAB308.toInt(), dp(20), dp(2))
        }

        val title = TextView(this).apply {
            text = "⚔  ${Strings.appTitle}  ⚔"
            setTextColor(0xFFFFE066.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 3f, 0xCC000000.toInt())
        }
        val subtitle = TextView(this).apply {
            text = "${Strings.appSubtitle}  •  ${Strings.stage} ${storage.currentStage}: ${Strings.stageName(storage.currentStage)}"
            setTextColor(0xFFE2E8F0.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        centerCol.addView(title)
        centerCol.addView(subtitle)
        centerCol.addView(makeSpacer(dp(14)))

        // Primary BATTLE CTA
        val playBtn = makeButton(
            "🔥  ${Strings.play}  (${Strings.stage} ${storage.currentStage})",
            0xFF15803D.toInt(),
            0xFFFFD166.toInt(),
            textSizeSp = 17f,
            padH = dp(30),
            padV = dp(11)
        ) {
            sound.playClick()
            engine.startBattle(storage.currentStage)
            showScreen(ScreenMode.BATTLE)
        }
        centerCol.addView(playBtn)
        centerCol.addView(makeSpacer(dp(10)))

        // Secondary Row: My Castle | Stages | Exit
        val rowBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowBtns.addView(
            makeButton(
                "🏰 ${Strings.myCastle}",
                0xFF92400E.toInt(),
                0xFFFBBF24.toInt(),
                textSizeSp = 14f,
                padH = dp(16),
                padV = dp(9)
            ) {
                sound.playClick()
                showScreen(ScreenMode.CASTLE)
            }
        )
        rowBtns.addView(makeSpacer(dp(8)))
        rowBtns.addView(
            makeButton(
                "🗺 ${Strings.stages}",
                0xFF1E3A8A.toInt(),
                0xFF60A5FA.toInt(),
                textSizeSp = 14f,
                padH = dp(16),
                padV = dp(9)
            ) {
                sound.playClick()
                showScreen(ScreenMode.STAGES)
            }
        )
        rowBtns.addView(makeSpacer(dp(8)))
        rowBtns.addView(
            makeButton(
                "🚪 ${Strings.exitApp}",
                0xFF7F1D1D.toInt(),
                0xFFF87171.toInt(),
                textSizeSp = 13f,
                padH = dp(14),
                padV = dp(9)
            ) {
                sound.playClick()
                finish()
            }
        )
        centerCol.addView(rowBtns)

        container.addView(
            centerCol,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        overlayLayer.addView(
            container,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    // -------------------------------------------------------------------------
    // IN-BATTLE HUD
    // -------------------------------------------------------------------------
    private fun buildBattleHud() {
        battleHudLayer.removeAllViews()

        // Top bar: Stage + Wind | Center Turn Banner | Pause Button
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        hudStageBadge = makeStatPill("", 0xCC1B142C.toInt(), 0xFFF5C542.toInt())
        topBar.addView(hudStageBadge)
        topBar.addView(makeSpacer(dp(6)))

        hudWindBadge = makeStatPill("", 0xCC12283A.toInt(), 0xFF38BDF8.toInt())
        topBar.addView(hudWindBadge)

        val turnWrap = FrameLayout(this)
        hudTurnBanner = TextView(this).apply {
            setTextColor(0xFFFFF8DC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            background = makeRoundedBg(0xCC1F1430.toInt(), 0xFFEAB308.toInt(), dp(14), dp(1))
        }
        turnWrap.addView(
            hudTurnBanner,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        topBar.addView(turnWrap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val pauseBtn = makeButton(
            "⏸",
            0xCC271B3A.toInt(),
            0xFFEAB308.toInt(),
            textSizeSp = 15f,
            padH = dp(14),
            padV = dp(6)
        ) {
            sound.playClick()
            engine.paused = true
            showScreen(ScreenMode.PAUSE)
        }
        topBar.addView(pauseBtn)

        battleHudLayer.addView(
            topBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        // Bottom Hero Selector Bar + Optional Healer Quick Cast Button
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        hudHeroBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottomRow.addView(hudHeroBar)

        hudHealBtn = makeButton(
            "✨ ${Strings.healCast}",
            0xFF0F766E.toInt(),
            0xFF5EEAD4.toInt(),
            textSizeSp = 13f,
            padH = dp(14),
            padV = dp(8)
        ) {
            engine.castHealerQuickSelf()
        }.apply {
            visibility = View.GONE
        }
        bottomRow.addView(makeSpacer(dp(8)))
        bottomRow.addView(hudHealBtn)

        battleHudLayer.addView(
            bottomRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )
    }

    private fun updateBattleHudValues() {
        val st = engine.currentStage
        hudStageBadge?.text = "${Strings.stage} ${st.number}"

        val w = st.wind.toInt()
        val windTxt = when {
            abs(w) < 6 -> "${Strings.windLabel}: ${Strings.calmWind}"
            w > 0 -> "${Strings.windLabel}: → $w"
            else -> "${Strings.windLabel}: ← ${abs(w)}"
        }
        hudWindBadge?.text = windTxt

        val bannerText = when {
            engine.hasSplittableTriFireInFlight() -> "⚡ ${Strings.tapToSplit}"
            engine.phase == TurnPhase.PLAYER_AIM -> "🎯 ${Strings.yourTurn}"
            engine.phase == TurnPhase.AI_THINK || engine.phase == TurnPhase.PROJECTILE_FLIGHT || engine.phase == TurnPhase.SETTLING ->
                "🛡 ${Strings.enemyTurn}"
            else -> ""
        }
        hudTurnBanner?.text = bannerText
        hudTurnBanner?.visibility = if (bannerText.isEmpty()) View.INVISIBLE else View.VISIBLE

        // Rebuild 3-hero selector pills
        val bar = hudHeroBar ?: return
        bar.removeAllViews()
        val activeHero = engine.getActivePlayerHero()

        for (h in engine.playerHeroes) {
            val isSelected = (activeHero?.id == h.id && h.alive)
            val bgCol = when {
                !h.alive -> 0x99262626.toInt()
                isSelected -> 0xEE35200B.toInt()
                else -> 0xCC161B2E.toInt()
            }
            val borderCol = when {
                !h.alive -> 0xFF525252.toInt()
                isSelected -> 0xFFFFD166.toInt()
                else -> h.type.primaryColor
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(5), dp(12), dp(5))
                background = makeRoundedBg(bgCol, borderCol, dp(12), if (isSelected) dp(2) else dp(1))
                alpha = if (h.alive) 1f else 0.45f
                isClickable = h.alive
                setOnClickListener {
                    engine.selectPlayerHeroById(h.id)
                }
            }

            val nameTv = TextView(this).apply {
                text = "${Strings.heroName(h.type)} ${Strings.levelShort}${h.level}"
                setTextColor(if (isSelected) 0xFFFFE066.toInt() else Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val hpTv = TextView(this).apply {
                text = if (h.alive) "❤ ${h.hp.toInt()}/${h.maxHp.toInt()}" else "✖"
                setTextColor(if (h.alive) 0xFF86EFAC.toInt() else 0xFFFCA5A5.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            card.addView(nameTv)
            card.addView(hpTv)

            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            bar.addView(card, lp)
        }

        // Show Quick Heal button when active player hero is HEALER during player's turn
        val showHeal = (engine.phase == TurnPhase.PLAYER_AIM && activeHero?.type == HeroType.HEALER && activeHero.alive)
        hudHealBtn?.visibility = if (showHeal) View.VISIBLE else View.GONE
    }

    // -------------------------------------------------------------------------
    // MY CASTLE & UPGRADES OVERLAY
    // -------------------------------------------------------------------------
    private fun buildCastleOverlay() {
        val dim = FrameLayout(this).apply {
            setBackgroundColor(0xBA090714.toInt())
        }

        val modal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = makeRoundedBg(0xF0181226.toInt(), 0xFFEAB308.toInt(), dp(18), dp(2))
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "🏰  ${Strings.myCastle}"
            setTextColor(0xFFFFE066.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        header.addView(title)
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(makeStatPill("🪙 ${storage.gold}", 0xFF2A1C12.toInt(), 0xFFF5C542.toInt()))
        header.addView(makeSpacer(dp(8)))
        header.addView(
            makeButton(Strings.back, 0xFF334155.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(14), dp(6)) {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.HOME)
            }
        )
        modal.addView(header)
        modal.addView(makeSpacer(dp(8)))

        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Section 1: Fortress Design (3 blueprints) + Wall Armor side-by-side
        val topGrid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Blueprints box
        val bpBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = makeRoundedBg(0xFF221A36.toInt(), 0xFF475569.toInt(), dp(12), dp(1))
        }
        bpBox.addView(makeSectionLabel(Strings.castleStyle))
        val bpRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in 0..2) {
            val active = (storage.castleBlueprint == i)
            val b = makeButton(
                Strings.blueprintName(i),
                if (active) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (active) 0xFFFFD166.toInt() else 0xFF64748B.toInt(),
                textSizeSp = 12f,
                padH = dp(10),
                padV = dp(7)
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

        // Wall Armor Upgrade box
        val wallBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = makeRoundedBg(0xFF221A36.toInt(), 0xFF475569.toInt(), dp(12), dp(1))
        }
        val curMat = BlockMaterial.fromTier(storage.wallTier)
        wallBox.addView(makeSectionLabel("${Strings.wallArmor}: ${Strings.materialName(curMat)}"))
        val wallCost = storage.getWallUpgradeCost()
        val wallBtnText = if (wallCost > 0) {
            val nextMat = BlockMaterial.fromTier(storage.wallTier + 1)
            "⬆ ${Strings.materialName(nextMat)} (🪙 $wallCost)"
        } else {
            "★ ${Strings.maxLevel}"
        }
        val wallBtn = makeButton(
            wallBtnText,
            if (wallCost > 0) 0xFFB45309.toInt() else 0xFF334155.toInt(),
            if (wallCost > 0) 0xFFFDE68A.toInt() else 0xFF94A3B8.toInt(),
            textSizeSp = 12f,
            padH = dp(10),
            padV = dp(7)
        ) {
            if (wallCost <= 0) return@makeButton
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
        wallBox.addView(wallBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        topGrid.addView(wallBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        body.addView(topGrid)
        body.addView(makeSpacer(dp(10)))

        // Section 2: All 5 Heroes (Horizontal Scroll Cards so it works smoothly on both narrow & wide foldables)
        body.addView(makeSectionLabel(Strings.squadTitle))
        body.addView(makeSpacer(dp(6)))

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
                background = makeRoundedBg(
                    if (inSquad) 0xFF241B3A.toInt() else 0xFF171829.toInt(),
                    if (inSquad) 0xFFFFD166.toInt() else type.primaryColor,
                    dp(14),
                    if (inSquad) dp(2) else dp(1)
                )
            }

            val badge = TextView(this).apply {
                text = "${Strings.heroName(type)}  (${Strings.levelShort}$lvl)"
                setTextColor(type.accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            val desc = TextView(this).apply {
                text = Strings.heroDesc(type)
                setTextColor(0xFFCBD5E1.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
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

            val equipBtn = makeButton(
                if (inSquad) "✓ ${Strings.equipped}" else "+ ${Strings.select}",
                if (inSquad) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (inSquad) 0xFF86EFAC.toInt() else 0xFF94A3B8.toInt(),
                textSizeSp = 11.5f,
                padH = dp(10),
                padV = dp(5)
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

            val upgBtn = makeButton(
                if (lvl < 5) "⬆ ${Strings.upgrade} 🪙$cost" else "★ ${Strings.maxLevel}",
                if (lvl < 5) 0xFFB45309.toInt() else 0xFF334155.toInt(),
                if (lvl < 5) 0xFFFFD166.toInt() else 0xFF94A3B8.toInt(),
                textSizeSp = 11.5f,
                padH = dp(10),
                padV = dp(5)
            ) {
                if (lvl >= 5) return@makeButton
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
            card.addView(makeSpacer(dp(6)))
            card.addView(equipBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(makeSpacer(dp(5)))
            card.addView(upgBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            val cardLp = LinearLayout.LayoutParams(dp(156), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            heroesRow.addView(card, cardLp)
        }
        hScroll.addView(heroesRow)
        body.addView(hScroll)

        scroll.addView(body)
        modal.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val modalLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ).apply {
            setMargins(dp(12), dp(6), dp(12), dp(6))
        }
        dim.addView(modal, modalLp)
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // STAGE SELECT OVERLAY (10 STAGES)
    // -------------------------------------------------------------------------
    private fun buildStagesOverlay() {
        val dim = FrameLayout(this).apply {
            setBackgroundColor(0xBA090714.toInt())
        }

        val modal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = makeRoundedBg(0xF0181226.toInt(), 0xFF60A5FA.toInt(), dp(18), dp(2))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "🗺  ${Strings.stages} (1 - 10)"
            setTextColor(0xFFFFE066.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        header.addView(title)
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(
            makeButton(Strings.back, 0xFF334155.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(14), dp(6)) {
                sound.playClick()
                showScreen(ScreenMode.HOME)
            }
        )
        modal.addView(header)
        modal.addView(makeSpacer(dp(10)))

        val scroll = ScrollView(this)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // 2 rows of 5 stages (compact, crisp on landscape & Z Fold)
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
                    background = makeRoundedBg(
                        if (isUnlocked) 0xFF231B3A.toInt() else 0xFF141522.toInt(),
                        if (stNum == storage.currentStage) 0xFFFFD166.toInt()
                        else if (isUnlocked) 0xFF38BDF8.toInt() else 0xFF334155.toInt(),
                        dp(12),
                        if (stNum == storage.currentStage) dp(2) else dp(1)
                    )
                    alpha = if (isUnlocked) 1f else 0.50f
                    isClickable = isUnlocked
                    setOnClickListener {
                        if (isUnlocked) {
                            sound.playClick()
                            engine.startBattle(stNum)
                            showScreen(ScreenMode.BATTLE)
                        }
                    }
                }

                val numTv = TextView(this).apply {
                    text = if (isUnlocked) "$icon ${Strings.stage} $stNum" else "🔒 $stNum"
                    setTextColor(if (isUnlocked) 0xFFFFE066.toInt() else 0xFF94A3B8.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                }
                val nameTv = TextView(this).apply {
                    text = Strings.stageName(stNum)
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    gravity = Gravity.CENTER
                }
                val rewTv = TextView(this).apply {
                    text = "🪙 ${st.rewardGold}"
                    setTextColor(0xFF86EFAC.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    gravity = Gravity.CENTER
                }

                card.addView(numTv)
                card.addView(nameTv)
                card.addView(rewTv)

                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                row.addView(card, lp)
            }
            grid.addView(row)
        }

        scroll.addView(grid)
        modal.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val modalLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ).apply {
            setMargins(dp(14), dp(8), dp(14), dp(8))
        }
        dim.addView(modal, modalLp)
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // SETTINGS OVERLAY
    // -------------------------------------------------------------------------
    private fun buildSettingsOverlay() {
        val dim = FrameLayout(this).apply {
            setBackgroundColor(0xC0090714.toInt())
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(16), dp(24), dp(16))
            background = makeRoundedBg(0xF51A142B.toInt(), 0xFFEAB308.toInt(), dp(18), dp(2))
        }

        val title = TextView(this).apply {
            text = "⚙  ${Strings.settings}"
            setTextColor(0xFFFFE066.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        card.addView(title)
        card.addView(makeSpacer(dp(12)))

        card.addView(
            makeButton(
                "🌐  ${Strings.langButton}",
                0xFF1E3A8A.toInt(),
                0xFF60A5FA.toInt(),
                13.5f, dp(18), dp(9)
            ) {
                sound.playClick()
                storage.isArabic = !storage.isArabic
                renderCurrentScreen()
            },
            LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(makeSpacer(dp(8)))

        card.addView(
            makeButton(
                "🔊  ${Strings.sound}: ${if (storage.soundEnabled) Strings.on else Strings.off}",
                if (storage.soundEnabled) 0xFF15803D.toInt() else 0xFF334155.toInt(),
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
            makeButton(
                "📳  ${Strings.vibration}: ${if (storage.vibrationEnabled) Strings.on else Strings.off}",
                if (storage.vibrationEnabled) 0xFF15803D.toInt() else 0xFF334155.toInt(),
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
            makeButton(
                "🗑 ${Strings.resetProgress}",
                0xFF7F1D1D.toInt(),
                0xFFF87171.toInt(),
                12.5f, dp(14), dp(8)
            ) {
                sound.playClick()
                storage.resetAllProgress()
                engine.startDemoBackdrop()
                Toast.makeText(this, Strings.resetDone, Toast.LENGTH_SHORT).show()
                showScreen(ScreenMode.HOME)
            }
        )
        bottomRow.addView(makeSpacer(dp(10)))
        bottomRow.addView(
            makeButton(
                Strings.close,
                0xFF334155.toInt(),
                0xFFE2E8F0.toInt(),
                13.5f, dp(22), dp(8)
            ) {
                sound.playClick()
                showScreen(previousScreenBeforeSettings)
            }
        )
        card.addView(bottomRow)

        dim.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // PAUSE OVERLAY
    // -------------------------------------------------------------------------
    private fun buildPauseOverlay() {
        val dim = FrameLayout(this).apply {
            setBackgroundColor(0xC0090714.toInt())
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(18), dp(26), dp(18))
            background = makeRoundedBg(0xF51A142B.toInt(), 0xFFEAB308.toInt(), dp(18), dp(2))
        }

        val title = TextView(this).apply {
            text = "⏸  ${Strings.pauseTitle}"
            setTextColor(0xFFFFE066.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        card.addView(title)
        card.addView(makeSpacer(dp(12)))

        val wLp = { LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) } }

        card.addView(
            makeButton("▶  ${Strings.resume}", 0xFF15803D.toInt(), 0xFF86EFAC.toInt(), 14.5f, dp(16), dp(9)) {
                sound.playClick()
                engine.paused = false
                showScreen(ScreenMode.BATTLE)
            },
            wLp()
        )
        card.addView(
            makeButton("🔄  ${Strings.restart}", 0xFFB45309.toInt(), 0xFFFDE68A.toInt(), 14f, dp(16), dp(9)) {
                sound.playClick()
                engine.startBattle(engine.currentStage.number)
                showScreen(ScreenMode.BATTLE)
            },
            wLp()
        )
        card.addView(
            makeButton("⚙  ${Strings.settings}", 0xFF1E3A8A.toInt(), 0xFF60A5FA.toInt(), 14f, dp(16), dp(9)) {
                sound.playClick()
                previousScreenBeforeSettings = ScreenMode.PAUSE
                showScreen(ScreenMode.SETTINGS)
            },
            wLp()
        )
        card.addView(
            makeButton("🏠  ${Strings.exitToMenu}", 0xFF334155.toInt(), 0xFFCBD5E1.toInt(), 13.5f, dp(16), dp(8)) {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.HOME)
            },
            wLp()
        )
        card.addView(
            makeButton("🚪  ${Strings.exitApp}", 0xFF7F1D1D.toInt(), 0xFFF87171.toInt(), 13.5f, dp(16), dp(8)) {
                sound.playClick()
                finish()
            },
            LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        dim.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // VICTORY / DEFEAT OVERLAY
    // -------------------------------------------------------------------------
    private fun buildResultOverlay() {
        val dim = FrameLayout(this).apply {
            setBackgroundColor(0xC8090714.toInt())
        }

        val borderCol = if (lastResultVictory) 0xFFFFD166.toInt() else 0xFFEF4444.toInt()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(18), dp(28), dp(18))
            background = makeRoundedBg(0xF51A142B.toInt(), borderCol, dp(20), dp(2))
        }

        val title = TextView(this).apply {
            text = if (lastResultVictory) "👑  ${Strings.victory}" else "💥  ${Strings.defeat}"
            setTextColor(if (lastResultVictory) 0xFFFFE066.toInt() else 0xFFFCA5A5.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        val sub = TextView(this).apply {
            text = "${Strings.stage} ${lastResultStage.number} — ${Strings.stageName(lastResultStage.number)}"
            setTextColor(0xFFE2E8F0.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
        }
        val rew = TextView(this).apply {
            text = if (lastResultVictory) {
                "${Strings.rewardGold}:  +🪙 $lastResultGold   •   +🏆 $lastResultTrophies"
            } else {
                "${Strings.rewardGold}:  +🪙 $lastResultGold"
            }
            setTextColor(0xFF86EFAC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
        }

        card.addView(title)
        card.addView(sub)
        card.addView(makeSpacer(dp(10)))
        card.addView(rew)
        card.addView(makeSpacer(dp(16)))

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        if (lastResultVictory && lastResultStage.number < 10) {
            btnRow.addView(
                makeButton("⚔ ${Strings.nextStage}", 0xFF15803D.toInt(), 0xFFFFD166.toInt(), 14.5f, dp(18), dp(10)) {
                    sound.playClick()
                    engine.startBattle(lastResultStage.number + 1)
                    showScreen(ScreenMode.BATTLE)
                }
            )
        } else {
            btnRow.addView(
                makeButton("🔄 ${Strings.retry}", 0xFF15803D.toInt(), 0xFFFFD166.toInt(), 14.5f, dp(18), dp(10)) {
                    sound.playClick()
                    engine.startBattle(lastResultStage.number)
                    showScreen(ScreenMode.BATTLE)
                }
            )
        }
        btnRow.addView(makeSpacer(dp(8)))
        btnRow.addView(
            makeButton("🏰 ${Strings.myCastle}", 0xFF92400E.toInt(), 0xFFFBBF24.toInt(), 13.5f, dp(14), dp(10)) {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.CASTLE)
            }
        )
        btnRow.addView(makeSpacer(dp(8)))
        btnRow.addView(
            makeButton("🏠 ${Strings.exitToMenu}", 0xFF334155.toInt(), 0xFFCBD5E1.toInt(), 13.5f, dp(14), dp(10)) {
                sound.playClick()
                engine.startDemoBackdrop()
                showScreen(ScreenMode.HOME)
            }
        )

        card.addView(btnRow)

        dim.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // UI HELPERS
    // -------------------------------------------------------------------------
    private fun makeStatPill(text: String, bgCol: Int, borderCol: Int): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = makeRoundedBg(bgCol, borderCol, dp(14), dp(1))
    }

    private fun makeSectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(0xFFFFE066.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun makeButton(
        label: String,
        bgColor: Int,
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
        background = makeRoundedBg(bgColor, borderColor, dp(12), dp(2))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun makeRoundedBg(fillCol: Int, strokeCol: Int, radiusPx: Int, strokePx: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(fillCol)
            setStroke(strokePx, strokeCol)
        }

    private fun makeSpacer(sizePx: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
