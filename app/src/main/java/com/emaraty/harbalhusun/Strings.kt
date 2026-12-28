package com.emaraty.harbalhusun

object Strings {
    var isArabic: Boolean = true

    fun t(ar: String, en: String): String = if (isArabic) ar else en

    val appTitle get() = t("حرب الحصون", "FORTRESS WARS")
    val appSubtitle get() = t("حملة القلاع العربية (50 مستوى)", "ARABIAN SIEGE CAMPAIGN (50 LEVELS)")

    val play get() = t("ابدأ المعركة", "BATTLE")
    val myCastle get() = t("قلعتي والتطوير", "MY CASTLE")
    val stages get() = t("المستويات (50)", "LEVELS (50)")
    val settings get() = t("الإعدادات", "SETTINGS")
    val back get() = t("رجوع", "BACK")
    val close get() = t("إغلاق", "CLOSE")

    val gold get() = t("ذهب", "GOLD")
    val trophies get() = t("كؤوس", "TROPHIES")
    val stage get() = t("المستوى", "LEVEL")
    val matchLabel get() = t("المباراة", "MATCH")
    val bossMatch get() = t("معركة الزعيم!", "BOSS BATTLE!")
    val levelShort get() = t("م.", "LV.")

    val yourTurn get() = t("دورك! اسحب للتصويب أو اضغط على قلعة الخصم", "YOUR TURN! DRAG TO AIM OR TAP ENEMY")
    val tapToSplit get() = t("المس الشاشة لانقسام الشهاب!", "TAP MID-AIR TO SPLIT!")
    val enemyTurn get() = t("دور الخصم...", "ENEMY TURN...")
    val windLabel get() = t("الرياح", "WIND")
    val calmWind get() = t("هادئة", "CALM")

    val pauseTitle get() = t("إيقاف مؤقت", "PAUSED")
    val resume get() = t("استئناف اللعب", "RESUME")
    val restart get() = t("إعادة المباراة", "RESTART")
    val exitToMenu get() = t("القائمة الرئيسية", "MAIN MENU")
    val exitApp get() = t("إغلاق اللعبة", "EXIT GAME")

    val victory get() = t("نصر ساحق!", "VICTORY!")
    val levelComplete get() = t("أتممت المستوى!", "LEVEL COMPLETE!")
    val campaignComplete get() = t("ملك الصحراء! أتممت الـ 50 مستوى!", "EMPEROR! ALL 50 LEVELS CLEARED!")
    val defeat get() = t("انهارت قلعتك!", "DEFEAT!")
    val nextMatch get() = t("المباراة التالية", "NEXT MATCH")
    val nextLevel get() = t("المستوى التالي", "NEXT LEVEL")
    val retry get() = t("حاول مجدداً", "RETRY")
    val rewardGold get() = t("المكافأة", "REWARD")

    val music get() = t("الموسيقى الحربية", "War Music")
    val sound get() = t("المؤثرات الصوتية", "Sound Effects")
    val vibration get() = t("الاهتزاز", "Haptic Vibration")
    val language get() = t("اللغة / Language", "Language / اللغة")
    val langButton get() = if (isArabic) "العربية (تبديل إلى English)" else "English (Switch to العربية)"
    val resetProgress get() = t("إعادة ضبط التقدم", "Reset Progress")
    val resetDone get() = t("تمت إعادة الضبط", "Progress Reset")
    val on get() = t("مفعّل", "ON")
    val off get() = t("متوقف", "OFF")

    val castleStyle get() = t("تصميم القلعة", "FORTRESS DESIGN")
    val wallArmor get() = t("درع الجدران", "WALL ARMOR")
    val squadTitle get() = t("الأبطال (اختر 3 للمعركة)", "HEROES (PICK 3 FOR BATTLE)")
    val upgrade get() = t("تطوير", "UPGRADE")
    val maxLevel get() = t("أقصى مستوى", "MAX")
    val equipped get() = t("في الفريق", "IN SQUAD")
    val select get() = t("اختيار", "SELECT")
    val notEnoughGold get() = t("الذهب غير كافٍ!", "Not enough gold!")
    val healCast get() = t("إصلاح!", "HEAL!")
    val healAndSummon get() = t("إصلاح + استدعاء حليف (1×)", "HEAL + SUMMON ALLY (1x)")
    val allySummoned get() = t("وصل حليف للمساعدة!", "ALLY JOINED!")
    val critHit get() = t("ضربة حرجة!", "CRIT!")
    val splitText get() = t("انقسام ×3!", "SPLIT x3!")

    // Illustrated Comic Story Splash & Loading Screen strings
    val storyPanel1 get() = t("1. زحفت قلاع الغزاة نحو واحات الصحراء!", "1. Enemy fortresses marched on the oasis!")
    val storyPanel2 get() = t("2. تجمّع الأبطال الخمسة للدفاع عن الحصن!", "2. Five Arabian heroes rallied to defend!")
    val storyPanel3 get() = t("3. صوّب مدافعك وحطّم الأعداء عبر 50 مستوى!", "3. Aim your cannons across 50 levels!")
    val loadingStep1 get() = t("جاري تجهيز القلاع المتحركة...", "Preparing rolling fortresses...")
    val loadingStep2 get() = t("استدعاء أبطال الصحراء الخمسة...", "Summoning the five desert heroes...")
    val loadingStep3 get() = t("شحن المدافع النحاسية والموسيقى الحربية...", "Loading brass cannons & war drums...")
    val loadingReady get() = t("القلاع جاهزة للمعركة!", "Fortresses ready for battle!")
    val enterGame get() = t("دخول اللعبة", "ENTER GAME")

    fun heroName(type: HeroType): String = when (type) {
        HeroType.BOMBER -> t("المدفعجي", "Bomber")
        HeroType.SNIPER -> t("القنّاص", "Sniper")
        HeroType.TRIFIRE -> t("الشهاب", "Tri-Fire")
        HeroType.CRUSHER -> t("الهدّام", "Crusher")
        HeroType.HEALER -> t("الحكيم", "Engineer")
    }

    fun heroDesc(type: HeroType): String = when (type) {
        HeroType.BOMBER -> t("قذيفة متفجرة بمدى واسع", "Explosive splash cannonball")
        HeroType.SNIPER -> t("سهم سريع يصيب الأبطال بدقة", "Fast piercing sniper arrow")
        HeroType.TRIFIRE -> t("المس بالهواء لينقسم 3 كرات نار", "Tap mid-air to split into 3")
        HeroType.CRUSHER -> t("صخرة تحطم الحجر والفولاذ ×2", "Heavy boulder 2x vs Stone/Steel")
        HeroType.HEALER -> t("يصلح قلعتك ويستدعي حليفاً لمرة واحدة!", "Heals walls & summons an ally once!")
    }

    fun materialName(mat: BlockMaterial): String = when (mat) {
        BlockMaterial.WOOD -> t("خشب النخيل", "Palm Wood")
        BlockMaterial.STONE -> t("حجر رملي", "Sandstone")
        BlockMaterial.STEEL -> t("فولاذ دمشقي", "Damascus Steel")
    }

    fun blueprintName(idx: Int): String = when (idx) {
        0 -> t("الحصن المتوازن", "Balanced Keep")
        1 -> t("البرج العالي", "High Minaret")
        else -> t("القلعة العريضة", "Wide Bastion")
    }

    private val levelNamesAr = arrayOf(
        "بوابة الواحة", "ساحل اللؤلؤ", "كثبان الذهب", "عاصفة الرمال", "ليلة الهلال",
        "ميناء الخليج", "وادي النخيل", "الرمال الحمراء", "سراب القمر", "حصن الساحل",
        "معبر القوافل", "بحر المرجان", "جبال الشمس", "زوبعة الشرق", "نجوم الصحراء",
        "قلعة القلزم", "خليج الشراع", "صخور العنبر", "عاصفة القيظ", "فوانيس الليل",
        "بوابة تدمر", "رصيف الفرسان", "وادي العقيق", "رياح السموم", "سكون الهلال",
        "حصن الزمرد", "مرفأ القلاع", "مرتفعات الذهب", "إعصار الكثبان", "أبراج الدجى",
        "طريق الحرير", "ساحل الصقور", "مضيق الرمال", "لهيب الصحراء", "ليلة السلطان",
        "قصر الواحة", "خليج الملوك", "جبل الشموخ", "عاصفة الفولاذ", "فجر القلاع",
        "بوابة الإمبراطور", "ساحل النصر", "صحراء المجد", "جحيم الكثبان", "معقل الليل",
        "عرش الرمال", "ميناء السلاطين", "ذروة الذهب", "عاصفة الملوك", "عاصمة الحصون"
    )

    private val levelNamesEn = arrayOf(
        "Oasis Gate", "Pearl Coast", "Golden Dunes", "Red Sandstorm", "Crescent Night",
        "Gulf Harbor", "Palm Valley", "Crimson Sands", "Moon Mirage", "Coastal Fort",
        "Caravan Pass", "Coral Sea", "Sun Peaks", "Eastern Gale", "Desert Stars",
        "Qulzum Keep", "Dhow Bay", "Amber Cliffs", "Blazing Storm", "Lantern Night",
        "Palmyra Gate", "Knights Pier", "Agate Canyon", "Simoom Winds", "Crescent Still",
        "Emerald Fort", "Citadel Dock", "Gold Heights", "Dune Cyclone", "Midnight Towers",
        "Silk Road", "Falcon Shore", "Sand Gorge", "Desert Blaze", "Sultan's Night",
        "Oasis Palace", "Kings Bay", "Pride Peak", "Steel Storm", "Citadel Dawn",
        "Emperor Gate", "Victory Coast", "Glory Desert", "Dune Inferno", "Night Bastion",
        "Sand Throne", "Sultans Port", "Golden Apex", "Royal Tempest", "Imperial Capital"
    )

    fun levelName(level: Int): String {
        val idx = (level - 1).coerceIn(0, levelNamesAr.lastIndex)
        return if (isArabic) levelNamesAr[idx] else levelNamesEn[idx]
    }
}
