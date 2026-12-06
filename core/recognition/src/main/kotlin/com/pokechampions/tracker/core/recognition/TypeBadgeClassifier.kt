package com.pokechampions.tracker.core.recognition

import kotlin.math.sqrt

/**
 * 포켓몬 챔피언스 팀 프리뷰 타입 배지(18종) RGB 색상 분류기.
 * Phase 0 실기기 샘플(Galaxy S21+ 2400×1080) 실측값 + SV/HOME 공식 타입 컬러 팔레트 기반.
 */
object TypeBadgeClassifier {

    private data class TypeColor(val type: String, val r: Int, val g: Int, val b: Int)

    private val palette = listOf(
        TypeColor("NORMAL", 162, 162, 162),
        TypeColor("FIRE", 212, 72, 58),
        TypeColor("WATER", 72, 130, 216),
        TypeColor("ELECTRIC", 234, 180, 53),
        TypeColor("GRASS", 98, 160, 78),
        TypeColor("ICE", 116, 196, 218),
        TypeColor("FIGHTING", 217, 144, 88),
        TypeColor("POISON", 150, 76, 194),
        TypeColor("GROUND", 156, 99, 58),
        TypeColor("FLYING", 144, 181, 227),
        TypeColor("PSYCHIC", 228, 110, 140),
        TypeColor("BUG", 164, 160, 88),
        TypeColor("ROCK", 189, 170, 148),
        TypeColor("GHOST", 132, 90, 128),
        TypeColor("DRAGON", 108, 115, 219),
        TypeColor("DARK", 99, 83, 83),
        TypeColor("STEEL", 128, 170, 190),
        TypeColor("FAIRY", 224, 131, 212),
    )

    private const val MIN_COVERAGE = 0.22f
    private const val MAX_COLOR_DISTANCE = 95.0

    fun classify(image: RgbImage, badgeRect: PixelRect, isLeftCard: Boolean = false): String? {
        val (avgR, avgG, avgB) = measureAverageColor(image, badgeRect, isLeftCard) ?: return null
        val best = palette.minByOrNull { colorDistance(avgR, avgG, avgB, it.r, it.g, it.b) } ?: return null
        val dist = colorDistance(avgR, avgG, avgB, best.r, best.g, best.b)
        return if (dist <= MAX_COLOR_DISTANCE) best.type else null
    }

    internal fun measureAverageColor(
        image: RgbImage,
        badgeRect: PixelRect,
        isLeftCard: Boolean = false,
    ): Triple<Int, Int, Int>? {
        if (badgeRect.width <= 1 || badgeRect.height <= 1) return null

        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var count = 0
        var total = 0

        val stepX = (badgeRect.width / 10).coerceAtLeast(1)
        val stepY = (badgeRect.height / 10).coerceAtLeast(1)

        var y = badgeRect.top
        while (y < badgeRect.bottom) {
            var x = badgeRect.left
            while (x < badgeRect.right) {
                val rgb = image.getRgb(x, y)
                val r = rgbRed(rgb)
                val g = rgbGreen(rgb)
                val b = rgbBlue(rgb)
                total++

                if (!isWhiteSymbol(r, g, b) && !isCardBackground(r, g, b, isLeftCard)) {
                    sumR += r
                    sumG += g
                    sumB += b
                    count++
                }
                x += stepX
            }
            y += stepY
        }

        if (total == 0 || count.toFloat() / total < MIN_COVERAGE) return null
        return Triple((sumR / count).toInt(), (sumG / count).toInt(), (sumB / count).toInt())
    }

    private fun isWhiteSymbol(r: Int, g: Int, b: Int): Boolean =
        r > 215 && g > 215 && b > 215

    private fun isCardBackground(r: Int, g: Int, b: Int, isLeftCard: Boolean): Boolean =
        if (isLeftCard) {
            val isBlueCard = b in 100..195 && r in 25..95 && g in 25..95
            val isGreenSelected = g in 165..235 && r in 100..185 && b <= 75
            isBlueCard || isGreenSelected
        } else {
            r in 35..185 && g <= 48 && b in 8..105
        }

    private fun colorDistance(r1: Int, g1: Int, b1: Int, r2: Int, g2: Int, b2: Int): Double {
        val dr = (r1 - r2).toDouble()
        val dg = (g1 - g2).toDouble()
        val db = (b1 - b2).toDouble()
        return sqrt(dr * dr + dg * dg + db * db)
    }
}
