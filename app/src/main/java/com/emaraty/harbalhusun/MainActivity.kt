package com.emaraty.harbalhusun

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
        SPLASH,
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
    private lateinit var music: WarMusicEngine
    private lateinit var assets: GameAssets
    private lateinit var engine: BattleEngine
    private lateinit var canvasView: GameCanvasView

    private lateinit var rootLayout: FrameLayout
    private lateinit var overlayLayer: FrameLayout
    private lateinit var battleHudLayer: FrameLayout

    private val uiHandler = Handler(Looper.getMainLooper())
    private var splashProgress: Int = 0
    private var splashReady: Boolean = false
    private var splashProgressFill: View? = null
    private var splashStatusTv: TextView? = null
    private var splashEnterBtn: TextView? = null
    private var splashBarWrap: FrameLayout? = null

    private var currentScreen: ScreenMode = ScreenMode.SPLASH
    private var previousScreenBeforeSettings: ScreenMode = ScreenMode.HOME
    private var inspectedLevelInMap: Int = 1

    private var lastResultVictory: Boolean = false
    private var lastResultStage: StageDef = StageCatalog.getBattle(1, 1)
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
            music = WarMusicEngine(storage)
            assets = GameAssets(this)
            engine = BattleEngine(storage, sound).also { it.listener = this }
            inspectedLevelInMap = storage.currentLevel

            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            rootLayout = FrameLayout(this).apply {
                setBackgroundColor(0xFF140D22.toInt())
            }

            canvasView = GameCanvasView(this, engine, assets)
            rootLayout.addView(
                canvasView,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            battleHudLayer = FrameLayout(this)
            rootLayout.addView(
                battleHudLayer,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            overlayLayer = FrameLayout(this)
            rootLayout.addView(
                overlayLayer,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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
            splashProgress = 0
            splashReady = false
            showScreen(ScreenMode.SPLASH)
            startSplashLoadingSequence()

            rootLayout.post { applyImmersiveFullscreen() }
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
        if (::music.isInitialized && currentScreen != ScreenMode.SPLASH) music.resume()
    }

    override fun onPause() {
        super.onPause()
        if (::engine.isInitialized && currentScreen == ScreenMode.BATTLE && !engine.demoMode && !engine.paused) {
            engine.paused = true
            showScreen(ScreenMode.PAUSE)
        }
        if (::canvasView.isInitialized) canvasView.pauseLoop()
        if (::music.isInitialized) music.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacksAndMessages(null)
        if (::music.isInitialized) music.stop()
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

    private fun launchBattle(level: Int, match: Int) {
        engine.startBattle(level, match)
        music.setTrack(engine.currentStage.musicTrackId, engine.currentStage.isBoss)
        showScreen(ScreenMode.BATTLE)
    }

    private fun returnToMenu() {
        engine.startDemoBackdrop()
        music.setTrack(0, false)
        showScreen(ScreenMode.HOME)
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
                returnToMenu()
            }
            ScreenMode.SPLASH, ScreenMode.HOME -> finish()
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

        battleHudLayer.visibility = if (currentScreen == ScreenMode.PAUSE) View.VISIBLE else View.GONE
        overlayLayer.visibility = View.VISIBLE

        when (currentScreen) {
            ScreenMode.SPLASH -> buildSplashOverlay()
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
    // ILLUSTRATED COMIC STORY LOADING & ENTER GAME SPLASH SCREEN
    // -------------------------------------------------------------------------
    private fun startSplashLoadingSequence() {
        uiHandler.removeCallbacksAndMessages(null)
        val tick = object : Runnable {
            override fun run() {
                if (currentScreen != ScreenMode.SPLASH) return
                splashProgress = (splashProgress + 4).coerceAtMost(100)
                updateSplashProgressUi()
                if (splashProgress < 100) {
                    uiHandler.postDelayed(this, 75L)
                } else {
                    splashReady = true
                    updateSplashProgressUi()
                }
            }
        }
        uiHandler.postDelayed(tick, 120L)
    }

    private fun updateSplashProgressUi() {
        val statusText = when {
            splashProgress < 35 -> "${Strings.loadingStep1}  $splashProgress%"
            splashProgress < 70 -> "${Strings.loadingStep2}  $splashProgress%"
            splashProgress < 100 -> "${Strings.loadingStep3}  $splashProgress%"
            else -> "✨ ${Strings.loadingReady}  100%"
        }
        splashStatusTv?.text = statusText

        splashProgressFill?.let { fill ->
            val wrapW = splashBarWrap?.width ?: 0
            if (wrapW > 0) {
                val targetW = ((wrapW - dp(6)) * (splashProgress / 100f)).toInt().coerceAtLeast(dp(8))
                fill.layoutParams = fill.layoutParams.apply { width = targetW }
                fill.requestLayout()
            }
        }

        splashEnterBtn?.let { btn ->
            if (splashReady) {
                btn.alpha = 1f
                btn.isEnabled = true
                btn.visibility = View.VISIBLE
            } else {
                btn.alpha = 0.45f
                btn.isEnabled = false
            }
        }
    }

    private fun buildSplashOverlay() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(0xF6120B20.toInt())
            setPadding(dp(14), dp(8), dp(14), dp(10))
            isClickable = true
        }

        // Top Bar: Crest + Title + Language Switch
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logoMini = ImageView(this).apply {
            setImageBitmap(assets.uiLogoCrest)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        topBar.addView(logoMini, LinearLayout.LayoutParams(dp(44), dp(34)))
        topBar.addView(makeSpacer(dp(8)))
        topBar.addView(TextView(this).apply {
            text = "${Strings.appTitle}  —  ${Strings.appSubtitle}"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(4f, 0f, 2f, 0xCC000000.toInt())
        })
        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        topBar.addView(
            makeGlossyButton(
                if (Strings.isArabic) "EN" else "عربي",
                0xFF5B21B6.toInt(), 0xFF3B0764.toInt(), 0xFFFDE047.toInt(),
                textSizeSp = 12.5f, padH = dp(12), padV = dp(5)
            ) {
                sound.playClick()
                storage.isArabic = !storage.isArabic
                renderCurrentScreen()
            }
        )
        root.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(makeSpacer(dp(6)))

        // Centerpiece: Hand-Painted 3-Panel Arabian Comic Story Triptych!
        val comicFrame = FrameLayout(this).apply {
            background = makeGlossyPanel(0xFF2B1908.toInt(), 0xFF140A03.toInt(), 0xFFFFD166.toInt(), dp(14), dp(2))
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val comicImg = ImageView(this).apply {
            setImageBitmap(assets.splashStoryComic)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        comicFrame.addView(comicImg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(comicFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(makeSpacer(dp(6)))

        // 3 Story Caption Pills aligned directly beneath the Left, Center, Right comic panels!
        val captionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR // Always align Panel 1 Left, Panel 2 Center, Panel 3 Right!
        }
        val captions = arrayOf(Strings.storyPanel1, Strings.storyPanel2, Strings.storyPanel3)
        for (i in 0..2) {
            val cap = TextView(this).apply {
                text = captions[i]
                setTextColor(0xFFFFF8DC.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(5), dp(8), dp(5))
                background = makeGlossyPanel(0xDD271740.toInt(), 0xDD140B24.toInt(), 0xFFD4AF37.toInt(), dp(10), dp(1))
            }
            captionsRow.addView(cap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }
        root.addView(captionsRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(makeSpacer(dp(7)))

        // Bottom Loading Bar + Enter Game Button Row
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val barCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        splashStatusTv = TextView(this).apply {
            setTextColor(0xFFFDE68A.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        barCol.addView(splashStatusTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        barCol.addView(makeSpacer(dp(4)))

        val barWrap = FrameLayout(this).apply {
            background = makeGlossyPanel(0xFF1F1633.toInt(), 0xFF0E0A18.toInt(), 0xFFFFD166.toInt(), dp(10), dp(2))
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        splashBarWrap = barWrap
        val barFill = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFFF59E0B.toInt(), 0xFF22C55E.toInt())
            ).apply { cornerRadius = dp(7).toFloat() }
        }
        splashProgressFill = barFill
        barWrap.addView(barFill, FrameLayout.LayoutParams(dp(12), ViewGroup.LayoutParams.MATCH_PARENT))
        barCol.addView(barWrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20)))

        bottomRow.addView(barCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f))
        bottomRow.addView(makeSpacer(dp(12)))

        // Big Glowing "دخول اللعبة / ENTER GAME" Button!
        val enterBtn = makeGlossyButton(
            "⚔  ${Strings.enterGame}",
            0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFFFFF1A8.toInt(),
            textSizeSp = 16.5f, padH = dp(24), padV = dp(11)
        ) {
            if (!splashReady) return@makeGlossyButton
            sound.playClick()
            music.start(trackId = 0, boss = false)
            showScreen(ScreenMode.HOME)
        }
        splashEnterBtn = enterBtn
        bottomRow.addView(enterBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(bottomRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        overlayLayer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        root.post { updateSplashProgressUi() }
    }

    // -------------------------------------------------------------------------
    // HOME OVERLAY
    // -------------------------------------------------------------------------
    private fun buildHomeOverlay() {
        val container = FrameLayout(this)

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        topBar.addView(makeStatPill("🪙 ${storage.gold}", 0xDD3A220A.toInt(), 0xFFFFD166.toInt()))
        topBar.addView(makeSpacer(dp(6)))
        topBar.addView(makeStatPill("🏆 ${storage.trophies}", 0xDD1A2B4C.toInt(), 0xFF60A5FA.toInt()))
        topBar.addView(makeSpacer(dp(6)))
        topBar.addView(
            makeStatPill(
                "${Strings.stage} ${storage.currentLevel}/50 • ${storage.currentMatch}/5",
                0xDD133A2E.toInt(), 0xFF34D399.toInt()
            )
        )

        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        // Quick War Music toggle icon right on Home bar
        topBar.addView(
            makeGlossyButton(
                if (storage.musicEnabled) "🎵" else "🔇",
                if (storage.musicEnabled) 0xFF15803D.toInt() else 0xFF475569.toInt(),
                if (storage.musicEnabled) 0xFF14532D.toInt() else 0xFF1E293B.toInt(),
                0xFFFFD166.toInt(),
                textSizeSp = 14f, padH = dp(11), padV = dp(6)
            ) {
                storage.musicEnabled = !storage.musicEnabled
                music.onMusicSettingChanged()
                sound.playClick()
                renderCurrentScreen()
            }
        )
        topBar.addView(makeSpacer(dp(6)))

        topBar.addView(
            makeGlossyButton(
                if (Strings.isArabic) "EN" else "عربي",
                0xFF5B21B6.toInt(), 0xFF3B0764.toInt(), 0xFFFDE047.toInt(),
                textSizeSp = 13f, padH = dp(13), padV = dp(6)
            ) {
                sound.playClick()
                storage.isArabic = !storage.isArabic
                renderCurrentScreen()
            }
        )
        topBar.addView(makeSpacer(dp(6)))
        topBar.addView(
            makeGlossyButton(
                "⚙",
                0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(),
                textSizeSp = 14f, padH = dp(12), padV = dp(6)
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

        // Center Royal Crest + Campaign Battle Panel (explicit responsive width so Android LinearLayout NEVER collapses!)
        val screenW = resources.displayMetrics.widthPixels
        val cardW = minOf((screenW * 0.72f).toInt(), dp(470)).coerceAtLeast(dp(300))

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(14), dp(22), dp(16))
            background = makeGlossyPanel(0xDC241338.toInt(), 0xDC12091E.toInt(), 0xFFFFD166.toInt(), dp(22), dp(2))
            elevation = dp(8).toFloat()
        }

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
        titleCol.addView(TextView(this).apply {
            text = Strings.appTitle
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(8f, 0f, 4f, 0xEE000000.toInt())
        })
        titleCol.addView(TextView(this).apply {
            text = "${Strings.stage} ${storage.currentLevel}: ${Strings.levelName(storage.currentLevel)}  •  ${Strings.matchLabel} ${storage.currentMatch}/5"
            setTextColor(0xFFF8FAFC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
        })
        headerRow.addView(titleCol, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        centerCol.addView(headerRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        centerCol.addView(makeSpacer(dp(12)))

        val bossIcon = if (storage.currentMatch == 5) "👑 " else "🔥 "
        val playBtn = makeGlossyButton(
            "$bossIcon${Strings.play}  (${Strings.stage} ${storage.currentLevel} - ${storage.currentMatch}/5)",
            0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFFFFF1A8.toInt(),
            textSizeSp = 17f, padH = dp(20), padV = dp(11)
        ) {
            sound.playClick()
            launchBattle(storage.currentLevel, storage.currentMatch)
        }
        centerCol.addView(playBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        centerCol.addView(makeSpacer(dp(10)))

        val rowBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowBtns.addView(
            makeGlossyButton("🏰 ${Strings.myCastle}", 0xFFD97706.toInt(), 0xFF92400E.toInt(), 0xFFFDE68A.toInt(), 13f, dp(8), dp(9)) {
                sound.playClick()
                showScreen(ScreenMode.CASTLE)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f)
        )
        rowBtns.addView(makeSpacer(dp(7)))
        rowBtns.addView(
            makeGlossyButton("🗺 ${Strings.stages}", 0xFF2563EB.toInt(), 0xFF1E3A8A.toInt(), 0xFF93C5FD.toInt(), 13f, dp(8), dp(9)) {
                sound.playClick()
                inspectedLevelInMap = storage.currentLevel
                showScreen(ScreenMode.STAGES)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f)
        )
        rowBtns.addView(makeSpacer(dp(7)))
        rowBtns.addView(
            makeGlossyButton("🚪 ${Strings.exitApp}", 0xFFDC2626.toInt(), 0xFF7F1D1D.toInt(), 0xFFFCA5A5.toInt(), 12.5f, dp(8), dp(9)) {
                sound.playClick()
                finish()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f)
        )
        centerCol.addView(rowBtns, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        container.addView(
            centerCol,
            FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )

        overlayLayer.addView(
            container,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    // -------------------------------------------------------------------------
    // IN-BATTLE HUD
    // -------------------------------------------------------------------------
    private fun buildBattleHud() {
        battleHudLayer.removeAllViews()

        val topStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val barsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }

        val (pWrap, pFill) = makeCastleHpBar(isPlayer = true)
        hudPlayerHpFill = pFill
        barsRow.addView(pWrap, LinearLayout.LayoutParams(0, dp(22), 1f))
        barsRow.addView(makeSpacer(dp(7)))

        hudStageWindBadge = TextView(this).apply {
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(11), dp(5), dp(11), dp(5))
            background = makeGlossyPanel(0xDD2B1840.toInt(), 0xDD150C24.toInt(), 0xFFFFD166.toInt(), dp(12), dp(1))
        }
        barsRow.addView(hudStageWindBadge)
        barsRow.addView(makeSpacer(dp(7)))

        val (eWrap, eFill) = makeCastleHpBar(isPlayer = false)
        hudEnemyHpFill = eFill
        barsRow.addView(eWrap, LinearLayout.LayoutParams(0, dp(22), 1f))
        barsRow.addView(makeSpacer(dp(7)))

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
        wrap.addView(fill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val lbl = TextView(this).apply {
            text = if (isPlayer) Strings.t("🏰 قلعتك", "🏰 YOUR CASTLE")
            else if (engine.currentStage.isBoss) Strings.t("👑 الزعيم", "👑 BOSS")
            else Strings.t("🔥 الخصم", "🔥 ENEMY")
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
        val tag = if (st.isBoss) "👑 ${Strings.stage} ${st.level} (${st.match}/5)" else "⚔ ${Strings.stage} ${st.level} (${st.match}/5)"
        hudStageWindBadge?.text = "$tag  •  💨 $windTxt"

        hudPlayerHpFill?.let { fill ->
            val parentW = (fill.parent as? View)?.width ?: 0
            if (parentW > 0) {
                val frac = engine.getPlayerCastleHpFraction()
                fill.layoutParams = fill.layoutParams.apply { width = ((parentW - dp(6)) * frac).toInt().coerceAtLeast(0) }
                fill.requestLayout()
            }
        }
        hudEnemyHpFill?.let { fill ->
            val parentW = (fill.parent as? View)?.width ?: 0
            if (parentW > 0) {
                val frac = engine.getEnemyCastleHpFraction()
                fill.layoutParams = fill.layoutParams.apply { width = ((parentW - dp(6)) * frac).toInt().coerceAtLeast(0) }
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
                setPadding(dp(7), dp(4), dp(9), dp(4))
                background = makeGlossyPanel(topCol, botCol, borderCol, dp(14), if (isSelected) dp(2) else dp(1))
                alpha = if (h.alive) 1f else 0.42f
                isClickable = h.alive
                setOnClickListener {
                    if (isSelected && h.type == HeroType.HEALER && engine.phase == TurnPhase.PLAYER_AIM) {
                        engine.castHealerQuickSelf()
                    } else {
                        engine.selectPlayerHeroById(h.id)
                    }
                }
            }

            val avatar = ImageView(this).apply {
                setImageBitmap(assets.getHero(h.type, facingRight = true))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            card.addView(avatar, LinearLayout.LayoutParams(dp(32), dp(32)))
            card.addView(makeSpacer(dp(5)))

            val infoCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val prefix = if (h.isReinforcement) "★ " else ""
            infoCol.addView(TextView(this).apply {
                text = "$prefix${Strings.heroName(h.type)} ${Strings.levelShort}${h.level}"
                setTextColor(if (isSelected) 0xFFFFE57F.toInt() else if (h.isReinforcement) 0xFF99F6E4.toInt() else Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            })
            infoCol.addView(TextView(this).apply {
                text = if (h.alive) "❤ ${h.hp.toInt()}/${h.maxHp.toInt()}" else "✖"
                setTextColor(if (h.alive) 0xFF86EFAC.toInt() else 0xFFFCA5A5.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            })
            card.addView(infoCol)

            bar.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }

        val showHeal = (engine.phase == TurnPhase.PLAYER_AIM && activeHero?.type == HeroType.HEALER && activeHero.alive)
        hudHealBtn?.let { btn ->
            btn.visibility = if (showHeal) View.VISIBLE else View.GONE
            if (showHeal) {
                btn.text = if (!engine.playerReinforcementUsed) {
                    "✨ ${Strings.healAndSummon}"
                } else {
                    "✨ ${Strings.healCast}"
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // MY CASTLE & UPGRADES OVERLAY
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
        header.addView(TextView(this).apply {
            text = "🏰  ${Strings.myCastle}"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(makeStatPill("🪙 ${storage.gold}", 0xDD3A220A.toInt(), 0xFFFFD166.toInt()))
        header.addView(makeSpacer(dp(8)))
        header.addView(
            makeGlossyButton(Strings.back, 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(14), dp(6)) {
                sound.playClick()
                returnToMenu()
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
            bpRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), dp(4), dp(3), 0) })
        }
        bpBox.addView(bpRow)
        topGrid.addView(bpBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f))
        topGrid.addView(makeSpacer(dp(8)))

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
        wallCol.addView(wallBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        wallBox.addView(wallCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topGrid.addView(wallBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.05f))

        body.addView(topGrid)
        body.addView(makeSpacer(dp(10)))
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
                background = makeGlossyPanel(
                    if (inSquad) 0xFF2E204D.toInt() else 0xFF1C1D30.toInt(),
                    if (inSquad) 0xFF1A112E.toInt() else 0xFF11121F.toInt(),
                    if (inSquad) 0xFFFFE066.toInt() else type.primaryColor,
                    dp(16),
                    if (inSquad) dp(2) else dp(1)
                )
            }

            val portrait = ImageView(this).apply {
                setImageBitmap(assets.getHero(type, facingRight = true))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            card.addView(portrait, LinearLayout.LayoutParams(dp(62), dp(62)))

            card.addView(TextView(this).apply {
                text = "${Strings.heroName(type)} (${Strings.levelShort}$lvl/${GameStorage.MAX_HERO_LEVEL})"
                setTextColor(type.accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
            })
            card.addView(TextView(this).apply {
                text = Strings.heroDesc(type)
                setTextColor(0xFFCBD5E1.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                gravity = Gravity.CENTER
                minLines = 2
            })
            card.addView(TextView(this).apply {
                val hp = (type.baseHp * (1f + (lvl - 1) * 0.14f)).toInt()
                val dmg = (type.baseDamage * (1f + (lvl - 1) * 0.14f)).toInt()
                text = "❤ $hp   ⚔ $dmg"
                setTextColor(0xFFFDE68A.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                gravity = Gravity.CENTER
            })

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

            val canUpgrade = lvl < GameStorage.MAX_HERO_LEVEL
            val upgBtn = makeGlossyButton(
                if (canUpgrade) "⬆ ${Strings.upgrade} 🪙$cost" else "★ ${Strings.maxLevel}",
                if (canUpgrade) 0xFFD97706.toInt() else 0xFF475569.toInt(),
                if (canUpgrade) 0xFF92400E.toInt() else 0xFF1E293B.toInt(),
                if (canUpgrade) 0xFFFFE57F.toInt() else 0xFF94A3B8.toInt(),
                textSizeSp = 11.5f, padH = dp(8), padV = dp(5)
            ) {
                if (!canUpgrade) return@makeGlossyButton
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

            card.addView(makeSpacer(dp(5)))
            card.addView(equipBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(makeSpacer(dp(4)))
            card.addView(upgBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            heroesRow.addView(card, LinearLayout.LayoutParams(dp(162), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        hScroll.addView(heroesRow)
        body.addView(hScroll)

        scroll.addView(body)
        modal.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        dim.addView(modal, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(12), dp(6), dp(12), dp(6))
        })
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // 50-LEVEL x 5-MATCH CAMPAIGN MAP OVERLAY
    // -------------------------------------------------------------------------
    private fun buildStagesOverlay() {
        val dim = FrameLayout(this).apply { setBackgroundColor(0xBC090714.toInt()) }
        val modal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = makeGlossyPanel(0xF4241638.toInt(), 0xF4120B1F.toInt(), 0xFF60A5FA.toInt(), dp(20), dp(2))
        }

        val unlockedMaxLevel = storage.unlockedLevel
        if (inspectedLevelInMap > unlockedMaxLevel) inspectedLevelInMap = unlockedMaxLevel

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "🗺  ${Strings.stages}  •  (${storage.completedMatchesCount}/250)"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(
            makeGlossyButton(Strings.back, 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(14), dp(6)) {
                sound.playClick()
                showScreen(ScreenMode.HOME)
            }
        )
        modal.addView(header)
        modal.addView(makeSpacer(dp(7)))

        // Interactive 5-Match Strip for the currently selected Level!
        val selLvl = inspectedLevelInMap
        val maxMatchInLvl = storage.getMaxUnlockedMatchInLevel(selLvl)
        val doneInLvl = storage.getCompletedMatchesInLevel(selLvl)

        val matchBarPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = makeGlossyPanel(0xFF332054.toInt(), 0xFF1C1230.toInt(), 0xFFFFD166.toInt(), dp(14), dp(2))
        }
        val lvlTitleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lvlTitleCol.addView(TextView(this).apply {
            text = "${Strings.stage} $selLvl — ${Strings.levelName(selLvl)}"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        lvlTitleCol.addView(TextView(this).apply {
            text = "🎵 #${selLvl}  •  ${doneInLvl}/5"
            setTextColor(0xFF93C5FD.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        })
        matchBarPanel.addView(lvlTitleCol)
        matchBarPanel.addView(makeSpacer(dp(10)))

        for (m in 1..5) {
            val mUnlocked = m <= maxMatchInLvl
            val mBeaten = m <= doneInLvl
            val isBoss = (m == 5)
            val label = when {
                !mUnlocked -> "🔒 $m"
                isBoss -> "👑 5"
                mBeaten -> "✓ $m"
                else -> "⚔ $m"
            }
            val topC = when {
                !mUnlocked -> 0xFF27272A.toInt()
                isBoss -> 0xFFB91C1C.toInt()
                mBeaten -> 0xFF15803D.toInt()
                else -> 0xFFD97706.toInt()
            }
            val botC = when {
                !mUnlocked -> 0xFF18181B.toInt()
                isBoss -> 0xFF7F1D1D.toInt()
                mBeaten -> 0xFF14532D.toInt()
                else -> 0xFF92400E.toInt()
            }
            val b = makeGlossyButton(
                label, topC, botC,
                if (mUnlocked) 0xFFFFE57F.toInt() else 0xFF52525B.toInt(),
                textSizeSp = 12.5f, padH = dp(8), padV = dp(7)
            ) {
                if (mUnlocked) {
                    sound.playClick()
                    launchBattle(selLvl, m)
                }
            }.apply { alpha = if (mUnlocked) 1f else 0.45f }
            matchBarPanel.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }
        modal.addView(matchBarPanel)
        modal.addView(makeSpacer(dp(8)))

        // Scrollable 50-Level Grid (10 rows x 5 columns = all 50 levels!)
        val scroll = ScrollView(this)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        for (rowIdx in 0 until 10) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            for (c in 0 until 5) {
                val lvlNum = rowIdx * 5 + c + 1
                val previewDef = StageCatalog.getBattle(lvlNum, 1)
                val isUnlocked = lvlNum <= unlockedMaxLevel
                val isSelected = (lvlNum == inspectedLevelInMap)
                val doneCount = storage.getCompletedMatchesInLevel(lvlNum)
                val worldIcon = when (previewDef.theme) {
                    ArenaTheme.SUNSET_OASIS -> "🌅"
                    ArenaTheme.COASTAL_FORT -> "⛵"
                    ArenaTheme.GOLDEN_NOON -> "☀️"
                    ArenaTheme.RED_SANDSTORM -> "🌪"
                    ArenaTheme.ARABIAN_NIGHT -> "🌙"
                }

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(7), dp(6), dp(7))
                    background = makeGlossyPanel(
                        when {
                            isSelected -> 0xFF4C2882.toInt()
                            doneCount == 5 -> 0xFF183D2C.toInt()
                            isUnlocked -> 0xFF281E42.toInt()
                            else -> 0xFF171824.toInt()
                        },
                        when {
                            isSelected -> 0xFF2A144D.toInt()
                            doneCount == 5 -> 0xFF0E261B.toInt()
                            isUnlocked -> 0xFF171128.toInt()
                            else -> 0xFF0F101A.toInt()
                        },
                        when {
                            isSelected -> 0xFFFFE57F.toInt()
                            doneCount == 5 -> 0xFF34D399.toInt()
                            isUnlocked -> 0xFF38BDF8.toInt()
                            else -> 0xFF334155.toInt()
                        },
                        dp(12),
                        if (isSelected) dp(2) else dp(1)
                    )
                    alpha = if (isUnlocked) 1f else 0.46f
                    isClickable = isUnlocked
                    setOnClickListener {
                        if (isUnlocked) {
                            sound.playClick()
                            inspectedLevelInMap = lvlNum
                            // Preview that level's background & war soundtrack live!
                            storage.currentLevel = lvlNum
                            storage.currentMatch = storage.getMaxUnlockedMatchInLevel(lvlNum)
                            engine.startDemoBackdrop()
                            music.setTrack(lvlNum, false)
                            renderCurrentScreen()
                        }
                    }
                }

                card.addView(TextView(this).apply {
                    text = if (isUnlocked) "$worldIcon $lvlNum" else "🔒 $lvlNum"
                    setTextColor(if (isUnlocked) 0xFFFFE57F.toInt() else 0xFF94A3B8.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                })
                card.addView(TextView(this).apply {
                    text = Strings.levelName(lvlNum)
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    gravity = Gravity.CENTER
                    maxLines = 1
                })
                val dots = (1..5).joinToString("") { k -> if (k <= doneCount) "●" else "○" }
                card.addView(TextView(this).apply {
                    text = if (doneCount == 5) "★★★★★" else dots
                    setTextColor(if (doneCount == 5) 0xFFFFE066.toInt() else 0xFF86EFAC.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    gravity = Gravity.CENTER
                })

                row.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            grid.addView(row)
        }

        scroll.addView(grid)
        modal.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        dim.addView(modal, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(12), dp(6), dp(12), dp(6))
        })
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // SETTINGS OVERLAY (WITH WAR MUSIC + SFX + VIBRATION + LANGUAGE)
    // -------------------------------------------------------------------------
    private fun buildSettingsOverlay() {
        val dim = FrameLayout(this).apply { setBackgroundColor(0xC4090714.toInt()) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(14), dp(24), dp(14))
            background = makeGlossyPanel(0xF5241638.toInt(), 0xF5120B1F.toInt(), 0xFFFFD166.toInt(), dp(20), dp(2))
        }

        card.addView(TextView(this).apply {
            text = "⚙  ${Strings.settings}"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        card.addView(makeSpacer(dp(10)))

        val btnLp = { LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(7) } }

        card.addView(
            makeGlossyButton("🌐  ${Strings.langButton}", 0xFF2563EB.toInt(), 0xFF1E3A8A.toInt(), 0xFF93C5FD.toInt(), 13f, dp(16), dp(8)) {
                sound.playClick()
                storage.isArabic = !storage.isArabic
                renderCurrentScreen()
            },
            btnLp()
        )
        card.addView(
            makeGlossyButton(
                "🎵  ${Strings.music}: ${if (storage.musicEnabled) Strings.on else Strings.off}",
                if (storage.musicEnabled) 0xFF22C55E.toInt() else 0xFF475569.toInt(),
                if (storage.musicEnabled) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (storage.musicEnabled) 0xFF86EFAC.toInt() else 0xFF94A3B8.toInt(),
                13f, dp(16), dp(8)
            ) {
                storage.musicEnabled = !storage.musicEnabled
                music.onMusicSettingChanged()
                sound.playClick()
                renderCurrentScreen()
            },
            btnLp()
        )
        card.addView(
            makeGlossyButton(
                "🔊  ${Strings.sound}: ${if (storage.soundEnabled) Strings.on else Strings.off}",
                if (storage.soundEnabled) 0xFF22C55E.toInt() else 0xFF475569.toInt(),
                if (storage.soundEnabled) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (storage.soundEnabled) 0xFF86EFAC.toInt() else 0xFF94A3B8.toInt(),
                13f, dp(16), dp(8)
            ) {
                storage.soundEnabled = !storage.soundEnabled
                sound.playClick()
                renderCurrentScreen()
            },
            btnLp()
        )
        card.addView(
            makeGlossyButton(
                "📳  ${Strings.vibration}: ${if (storage.vibrationEnabled) Strings.on else Strings.off}",
                if (storage.vibrationEnabled) 0xFF22C55E.toInt() else 0xFF475569.toInt(),
                if (storage.vibrationEnabled) 0xFF15803D.toInt() else 0xFF1E293B.toInt(),
                if (storage.vibrationEnabled) 0xFF86EFAC.toInt() else 0xFF94A3B8.toInt(),
                13f, dp(16), dp(8)
            ) {
                storage.vibrationEnabled = !storage.vibrationEnabled
                sound.vibrate(30, 140)
                renderCurrentScreen()
            },
            btnLp()
        )

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottomRow.addView(
            makeGlossyButton("🗑 ${Strings.resetProgress}", 0xFFDC2626.toInt(), 0xFF7F1D1D.toInt(), 0xFFFCA5A5.toInt(), 12.5f, dp(14), dp(8)) {
                sound.playClick()
                storage.resetAllProgress()
                inspectedLevelInMap = 1
                Toast.makeText(this, Strings.resetDone, Toast.LENGTH_SHORT).show()
                returnToMenu()
            }
        )
        bottomRow.addView(makeSpacer(dp(10)))
        bottomRow.addView(
            makeGlossyButton(Strings.close, 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFE2E8F0.toInt(), 13f, dp(22), dp(8)) {
                sound.playClick()
                showScreen(previousScreenBeforeSettings)
            }
        )
        card.addView(bottomRow)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(card, FrameLayout.LayoutParams(dp(356), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        dim.addView(scroll, FrameLayout.LayoutParams(dp(356), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // PAUSE OVERLAY
    // -------------------------------------------------------------------------
    private fun buildPauseOverlay() {
        val dim = FrameLayout(this).apply { setBackgroundColor(0xC0090714.toInt()) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(16), dp(26), dp(16))
            background = makeGlossyPanel(0xF5241638.toInt(), 0xF5120B1F.toInt(), 0xFFFFD166.toInt(), dp(20), dp(2))
        }

        card.addView(TextView(this).apply {
            text = "⏸  ${Strings.pauseTitle}"
            setTextColor(0xFFFFE57F.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        card.addView(makeSpacer(dp(10)))

        val wLp = { LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(7) } }
        card.addView(makeGlossyButton("▶  ${Strings.resume}", 0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFF86EFAC.toInt(), 14f, dp(16), dp(8)) {
            sound.playClick()
            engine.paused = false
            showScreen(ScreenMode.BATTLE)
        }, wLp())
        card.addView(makeGlossyButton("🔄  ${Strings.restart}", 0xFFD97706.toInt(), 0xFF92400E.toInt(), 0xFFFDE68A.toInt(), 13.5f, dp(16), dp(8)) {
            sound.playClick()
            launchBattle(engine.currentStage.level, engine.currentStage.match)
        }, wLp())
        card.addView(makeGlossyButton("⚙  ${Strings.settings}", 0xFF2563EB.toInt(), 0xFF1E3A8A.toInt(), 0xFF93C5FD.toInt(), 13.5f, dp(16), dp(8)) {
            sound.playClick()
            previousScreenBeforeSettings = ScreenMode.PAUSE
            showScreen(ScreenMode.SETTINGS)
        }, wLp())
        card.addView(makeGlossyButton("🏠  ${Strings.exitToMenu}", 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(16), dp(8)) {
            sound.playClick()
            returnToMenu()
        }, wLp())
        card.addView(makeGlossyButton("🚪  ${Strings.exitApp}", 0xFFDC2626.toInt(), 0xFF7F1D1D.toInt(), 0xFFFCA5A5.toInt(), 13f, dp(16), dp(8)) {
            sound.playClick()
            finish()
        }, LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT))

        dim.addView(card, FrameLayout.LayoutParams(dp(296), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        overlayLayer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // -------------------------------------------------------------------------
    // SPACIOUS 2-COLUMN VICTORY / DEFEAT OVERLAY
    // -------------------------------------------------------------------------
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

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = makeGlossyPanel(topBg, botBg, borderCol, dp(22), dp(3))
            elevation = dp(10).toFloat()
        }

        // Column 1: Emblem + Stars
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
                text = "${Strings.stage} ${lastResultStage.level} (${lastResultStage.match}/5)"
                setTextColor(0xFFFCA5A5.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
            })
        }
        card.addView(emblemCol, LinearLayout.LayoutParams(dp(130), ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(makeSpacer(dp(16)))

        // Column 2: Title, Match/Level Status, Rewards, 2-Row Buttons
        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val isLevelCleared = lastResultVictory && lastResultStage.match == GameStorage.MATCHES_PER_LEVEL
        val isAllCleared = isLevelCleared && lastResultStage.level == GameStorage.TOTAL_LEVELS

        infoCol.addView(TextView(this).apply {
            text = when {
                isAllCleared -> Strings.campaignComplete
                isLevelCleared -> "👑 ${Strings.levelComplete}"
                lastResultVictory -> Strings.victory
                else -> Strings.defeat
            }
            setTextColor(if (lastResultVictory) 0xFFFFE57F.toInt() else 0xFFFCA5A5.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isAllCleared) 18f else 24f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 3f, 0xEE000000.toInt())
        })
        infoCol.addView(TextView(this).apply {
            text = "${Strings.stage} ${lastResultStage.level}: ${Strings.levelName(lastResultStage.level)}  •  ${Strings.matchLabel} ${lastResultStage.match}/5"
            setTextColor(0xFFE2E8F0.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        })
        infoCol.addView(makeSpacer(dp(10)))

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

        val primaryBtn = when {
            lastResultVictory && lastResultStage.match < GameStorage.MATCHES_PER_LEVEL -> {
                val nextM = lastResultStage.match + 1
                val lbl = if (nextM == 5) "👑  ${Strings.bossMatch} (5/5)" else "⚔  ${Strings.nextMatch} ($nextM/5)"
                makeGlossyButton(lbl, 0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFFFFF1A8.toInt(), 15.5f, dp(16), dp(11)) {
                    sound.playClick()
                    launchBattle(lastResultStage.level, nextM)
                }
            }
            lastResultVictory && lastResultStage.level < GameStorage.TOTAL_LEVELS -> {
                val nextL = lastResultStage.level + 1
                makeGlossyButton("⚔  ${Strings.nextLevel} ($nextL)", 0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFFFFF1A8.toInt(), 15.5f, dp(16), dp(11)) {
                    sound.playClick()
                    launchBattle(nextL, 1)
                }
            }
            else -> {
                makeGlossyButton("🔄  ${Strings.retry}", 0xFF22C55E.toInt(), 0xFF15803D.toInt(), 0xFFFFF1A8.toInt(), 15.5f, dp(16), dp(11)) {
                    sound.playClick()
                    launchBattle(lastResultStage.level, lastResultStage.match)
                }
            }
        }
        infoCol.addView(primaryBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        infoCol.addView(makeSpacer(dp(9)))

        val secondaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        secondaryRow.addView(
            makeGlossyButton("🏰 ${Strings.myCastle}", 0xFFD97706.toInt(), 0xFF92400E.toInt(), 0xFFFDE68A.toInt(), 13f, dp(8), dp(9)) {
                sound.playClick()
                engine.startDemoBackdrop()
                music.setTrack(0, false)
                showScreen(ScreenMode.CASTLE)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        secondaryRow.addView(makeSpacer(dp(8)))
        secondaryRow.addView(
            makeGlossyButton("🏠 ${Strings.exitToMenu}", 0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFFCBD5E1.toInt(), 13f, dp(8), dp(9)) {
                sound.playClick()
                returnToMenu()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        infoCol.addView(secondaryRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        card.addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(card, FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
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
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(11), dp(5), dp(11), dp(5))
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
