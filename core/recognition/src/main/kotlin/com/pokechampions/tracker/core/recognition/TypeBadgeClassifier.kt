package com.pokechampions.tracker.core.recognition

import kotlin.math.sqrt

/**
 * 포켓몬 챔피언스 팀 프리뷰 타입 배지(18종) RGB 색상 분류기.
 * Phase 0 실기기 샘플(Galaxy S21+ 2400×1080) 실측값 + SV/HOME 공식 타입 컬러 팔레트 기반.
 */
object TypeBadgeClassifier {

    private data class TypeColor(val type: String, val r: Int, val g: Int, val b: Int)

    private val palette = listOf(
        TypeColor("NORMAL", 166, 166, 166),
        TypeColor("FIRE", 230, 80, 45),
        TypeColor("WATER", 56, 134, 237),
        TypeColor("ELECTRIC", 238, 198, 45),
        TypeColor("GRASS", 80, 178, 72),
        TypeColor("ICE", 95, 205, 228),
        TypeColor("FIGHTING", 215, 118, 38),
        TypeColor("POISON", 150, 73, 200),
        TypeColor("GROUND", 156, 99, 58),
        TypeColor("FLYING", 136, 185, 237),
        TypeColor("PSYCHIC", 232, 82, 132),
        TypeColor("BUG", 148, 175, 42),
        TypeColor("ROCK", 178, 166, 120),
        TypeColor("GHOST", 129, 86, 128),
        TypeColor("DRAGON", 108, 115, 219),
        TypeColor("DARK", 99, 83, 83),
        TypeColor("STEEL", 117, 168, 189),
        TypeColor("FAIRY", 235, 130, 220),
    )

    private const val MIN_COVERAGE = 0.22f
    private const val MAX_COLOR_DISTANCE = 95.0

    fun classify(image: RgbImage, badgeRect: PixelRect, isLeftCard: Boolean = false): String? {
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

        val avgR = (sumR / count).toInt()
        val avgG = (sumG / count).toInt()
        val avgB = (sumB / count).toInt()

        val best = palette.minByOrNull { colorDistance(avgR, avgG, avgB, it.r, it.g, it.b) } ?: return null
        val dist = colorDistance(avgR, avgG, avgB, best.r, best.g, best.b)
        return if (dist <= MAX_COLOR_DISTANCE) best.type else null
    }

    private fun isWhiteSymbol(r: Int, g: Int, b: Int): Boolean =
        r > 215 && g > 215 && b > 215

    private fun isCardBackground(r: Int, g: Int, b: Int, isLeftCard: Boolean): Boolean =
        if (isLeftCard) {
            val isBlueCard = b in 100..195 && r in 25..95 && g in 25..95
            val isGreenSelected = g in 165..235 && r in 100..185 && b <= 75
            isBlueCard || isGreenSelected
        } else {
            r in 55..140 && g <= 38 && b in 18..80
        }

    private fun colorDistance(r1: Int, g1: Int, b1: Int, r2: Int, g2: Int, b2: Int): Double {
        val dr = (r1 - r2).toDouble()
        val dg = (g1 - g2).toDouble()
        val db = (b1 - b2).toDouble()
        return sqrt(dr * dr + dg * dg + db * db)
    }
}
