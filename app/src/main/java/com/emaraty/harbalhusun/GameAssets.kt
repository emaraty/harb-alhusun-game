package com.emaraty.harbalhusun

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix

/**
 * Loads and caches all hand-painted WebP game sprites (5 panoramic Arabian arenas + mirrored variants,
 * rolling wagon, blocks, dome, cannon, 5 heroes, painted projectiles, cartoon explosion bursts, and UI crests).
 */
class GameAssets(context: Context) {
    private val res = context.resources

    private val bgMap: Map<ArenaTheme, Bitmap> = mapOf(
        ArenaTheme.SUNSET_OASIS to decode(R.drawable.bg_sunset_oasis),
        ArenaTheme.ARABIAN_NIGHT to decode(R.drawable.bg_arabian_night),
        ArenaTheme.GOLDEN_NOON to decode(R.drawable.bg_golden_noon),
        ArenaTheme.RED_SANDSTORM to decode(R.drawable.bg_red_sandstorm),
        ArenaTheme.COASTAL_FORT to decode(R.drawable.bg_coastal_fort)
    )
    private val bgMirroredCache = mutableMapOf<ArenaTheme, Bitmap>()

    val wagonRight: Bitmap = decode(R.drawable.siege_wagon)
    val wagonLeft: Bitmap = flipH(wagonRight)

    val cannonRight: Bitmap = decode(R.drawable.siege_cannon)
    val cannonLeft: Bitmap = flipH(cannonRight)

    val blockWood: Bitmap = decode(R.drawable.block_wood)
    val blockStone: Bitmap = decode(R.drawable.block_stone)
    val blockSteel: Bitmap = decode(R.drawable.block_steel)
    val roofDome: Bitmap = decode(R.drawable.roof_dome)

    val fxExplosion: Bitmap = decode(R.drawable.fx_explosion)
    val projBomb: Bitmap = decode(R.drawable.proj_bomb)
    val projBoulder: Bitmap = decode(R.drawable.proj_boulder)
    val projFireball: Bitmap = decode(R.drawable.proj_fireball)

    val uiLogoCrest: Bitmap = decode(R.drawable.ui_logo_crest)
    val uiVictoryCrest: Bitmap = decode(R.drawable.ui_victory_crest)
    val uiDefeatCrest: Bitmap = decode(R.drawable.ui_defeat_crest)
    val splashStoryComic: Bitmap = decode(R.drawable.splash_story_comic)

    val heroesRight: Map<HeroType, Bitmap> = mapOf(
        HeroType.BOMBER to decode(R.drawable.hero_bomber),
        HeroType.SNIPER to decode(R.drawable.hero_sniper),
        HeroType.TRIFIRE to decode(R.drawable.hero_trifire),
        HeroType.CRUSHER to decode(R.drawable.hero_crusher),
        HeroType.HEALER to decode(R.drawable.hero_healer)
    )

    val heroesLeft: Map<HeroType, Bitmap> = heroesRight.mapValues { (_, bmp) -> flipH(bmp) }

    fun getBackground(theme: ArenaTheme, mirror: Boolean = false): Bitmap {
        val base = bgMap[theme] ?: bgMap.values.first()
        if (!mirror) return base
        return bgMirroredCache.getOrPut(theme) { flipH(base) }
    }

    fun getBlock(mat: BlockMaterial): Bitmap = when (mat) {
        BlockMaterial.WOOD -> blockWood
        BlockMaterial.STONE -> blockStone
        BlockMaterial.STEEL -> blockSteel
    }

    fun getHero(type: HeroType, facingRight: Boolean): Bitmap =
        (if (facingRight) heroesRight[type] else heroesLeft[type]) ?: heroesRight.values.first()

    private fun decode(resId: Int): Bitmap {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeResource(res, resId, opts)
    }

    private fun flipH(src: Bitmap): Bitmap {
        val m = Matrix().apply { preScale(-1f, 1f) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }
}
