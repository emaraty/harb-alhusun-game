package com.emaraty.harbalhusun

object Strings {
    var isArabic: Boolean = true

    fun t(ar: String, en: String): String = if (isArabic) ar else en

    val appTitle get() = t("حرب الحصون", "FORTRESS WARS")
    val appSubtitle get() = t("معركة القلاع العربية", "ARABIAN SIEGE DUEL")

    val play get() = t("ابدأ المعركة", "BATTLE")
    val myCastle get() = t("قلعتي والتطوير", "MY CASTLE")
    val stages get() = t("المراحل", "STAGES")
    val settings get() = t("الإعدادات", "SETTINGS")
    val back get() = t("رجوع", "BACK")
    val close get() = t("إغلاق", "CLOSE")

    val gold get() = t("ذهب", "GOLD")
    val trophies get() = t("كؤوس", "TROPHIES")
    val stage get() = t("المرحلة", "STAGE")
    val levelShort get() = t("م.", "LV.")

    val yourTurn get() = t("دورك! اسحب للتصويب أو اضغط على قلعة الخصم", "YOUR TURN! DRAG TO AIM OR TAP ENEMY")
    val tapToSplit get() = t("المس الشاشة لانقسام الشهاب!", "TAP MID-AIR TO SPLIT!")
    val enemyTurn get() = t("دور الخصم...", "ENEMY TURN...")
    val windLabel get() = t("الرياح", "WIND")
    val calmWind get() = t("هادئة", "CALM")

    val pauseTitle get() = t("إيقاف مؤقت", "PAUSED")
    val resume get() = t("استئناف اللعب", "RESUME")
    val restart get() = t("إعادة المعركة", "RESTART")
    val exitToMenu get() = t("الخروج للقائمة", "MAIN MENU")
    val exitApp get() = t("إغلاق اللعبة", "EXIT GAME")

    val victory get() = t("نصر ساحق!", "VICTORY!")
    val defeat get() = t("انهارت قلعتك!", "DEFEAT!")
    val nextStage get() = t("المرحلة التالية", "NEXT STAGE")
    val retry get() = t("حاول مجدداً", "RETRY")
    val rewardGold get() = t("المكافأة", "REWARD")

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
    val unlocked get() = t("مفتوحة", "UNLOCKED")
    val locked get() = t("مغلقة", "LOCKED")
    val healCast get() = t("إصلاح!", "HEAL!")
    val critHit get() = t("ضربة حرجة!", "CRIT!")
    val splitText get() = t("انقسام ×3!", "SPLIT x3!")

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
        HeroType.HEALER -> t("يصلح جدرانك ويعالج أبطالك", "Repairs walls & heals allies")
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

    fun stageName(stageNum: Int): String = when (stageNum) {
        1 -> t("بوابة الواحة", "Oasis Gate")
        2 -> t("كثبان الذهب", "Golden Dunes")
        3 -> t("قافلة الصحراء", "Desert Caravan")
        4 -> t("حصن الهلال", "Crescent Fort")
        5 -> t("ليلة السراب", "Mirage Night")
        6 -> t("أبراج القلزم", "Qulzum Towers")
        7 -> t("وادي الرياح", "Wind Valley")
        8 -> t("معقل الفولاذ", "Steel Citadel")
        9 -> t("قلعة السلطان", "Sultan's Keep")
        else -> t("عاصمة الرمال", "Sand Empire")
    }
}
