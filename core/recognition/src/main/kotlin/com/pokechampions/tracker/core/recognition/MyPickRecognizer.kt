package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.MatchPick
import com.pokechampions.tracker.core.model.PickSide

/**
 * 팀 프리뷰 '준비완료' 화면 좌측 6슬롯에서 내가 선출한 포켓몬(싱글 3마리 / 더블 4마리)을 감지합니다.
 *
 * - 선출 슬롯: 밝은 흰색/연두색 배경 (brightRatio >= 0.40)
 * - 미선출 슬롯: 어두운 파란색 배경 (brightRatio ≈ 0.00)
 */
object MyPickRecognizer {

    private const val SELECTED_BRIGHT_MIN = 0.40f
    private const val MAX_PICKS = 4
    private const val SLOT_COUNT = 6
    private const val GRID_SIZE = 14
    private const val DARK_INK_MAX_LUMA = 150
    private const val MIN_TEMPLATE_SCORE = 0.42f

    // 실제 포켓몬 챔피언스 준비완료 화면(2400x1080)에서 추출한 14x14 이탤릭 외곽선 숫자 템플릿
    private val digitTemplates: Map<Int, BooleanArray> = mapOf(
        1 to parseTemplate(
            "..............",
            "..............",
            ".......####...",
            "......#..##...",
            "....##...##...",
            "....#....##...",
            "....##..##....",
            ".....#..##....",
            ".....#..#.....",
            "....#..##.....",
            "....#..##.....",
            "....####......",
            "..............",
            "..............",
        ),
        2 to parseTemplate(
            "..............",
            "..............",
            "......######..",
            ".....#.....#..",
            "....#..#...#..",
            "....####..##..",
            ".....##..###..",
            "....#...###...",
            "...#..####....",
            "..#......##...",
            "..#.....###...",
            "..########....",
            "..............",
            "..............",
        ),
        3 to parseTemplate(
            "..............",
            "..............",
            "......##.###..",
            "....#.....##..",
            "....#.##..##..",
            "....###...##..",
            "....##...##...",
            "....###..##...",
            "..#.###..##...",
            "..#.....###...",
            "..##..####....",
            "...######.....",
            "..............",
            "..............",
        ),
        4 to parseTemplate(
            "..............",
            "..............",
            ".......###....",
            "......####....",
            ".....##.##....",
            "....##..##....",
            "...##...##....",
            "..##....##....",
            "..##########..",
            "..##########..",
            "........##....",
            "........##....",
            "..............",
            "..............",
        ),
    )

    fun detectSelectedSlots(image: RgbImage, bounds: PixelRect): List<Int> =
        (0 until SLOT_COUNT).filter { slot ->
            val rect = selectedProbeRoi(slot)
                .scaleHorizontalFrom20x9(bounds.aspectRatio(), anchorX = 0.25f)
                .toPixelRect(bounds)
            measureBrightRatio(image, rect) >= SELECTED_BRIGHT_MIN
        }.take(MAX_PICKS)

    fun orderDigitRect(slot: Int, bounds: PixelRect): PixelRect =
        NormalizedRoi(
            left = 0.194f,
            top = 0.208f + slot * 0.116f,
            right = 0.216f,
            bottom = 0.262f + slot * 0.116f,
        ).scaleHorizontalFrom20x9(bounds.aspectRatio(), anchorX = 0.25f).toPixelRect(bounds)

    /**
     * 준비완료 화면의 흰색-초록색 배경 위 이탤릭 외곽선 순번 숫자(1~4)를
     * 게임 고정 폰트 14x14 템플릿 매칭으로 판별합니다.
     */
    fun detectOrderDigit(image: RgbImage, slot: Int, bounds: PixelRect): Int? {
        val rect = orderDigitRect(slot, bounds)
        if (rect.width <= 4 || rect.height <= 4) return null

        val mask = BooleanArray(GRID_SIZE * GRID_SIZE)
        var inkCount = 0
        for (sy in 0 until GRID_SIZE) {
            val y = rect.top + (sy * rect.height) / GRID_SIZE
            for (sx in 0 until GRID_SIZE) {
                val x = rect.left + (sx * rect.width) / GRID_SIZE
                val rgb = image.getRgb(x, y)
                val luma = (rgbRed(rgb) + rgbGreen(rgb) + rgbBlue(rgb)) / 3
                val isInk = luma < DARK_INK_MAX_LUMA
                mask[sy * GRID_SIZE + sx] = isInk
                if (isInk) inkCount++
            }
        }
        if (inkCount < 8) return null

        var bestDigit: Int? = null
        var bestScore = 0f
        for ((digit, template) in digitTemplates) {
            val score = diceSimilarity(mask, template)
            if (score > bestScore) {
                bestScore = score
                bestDigit = digit
            }
        }
        return if (bestScore >= MIN_TEMPLATE_SCORE) bestDigit else null
    }

    fun buildMyPicks(
        selectedSlots: List<Int>,
        speciesBySlot: Map<Int, Int>,
        orderBySlot: Map<Int, Int> = emptyMap(),
    ): List<MatchPick> {
        val validSlots = selectedSlots.filter { speciesBySlot[it] != null }
        val resolvedOrders = resolveOrders(validSlots, orderBySlot)

        return validSlots
            .mapNotNull { slot ->
                val speciesId = speciesBySlot[slot] ?: return@mapNotNull null
                val order = resolvedOrders[slot] ?: return@mapNotNull null
                Triple(slot, speciesId, order)
            }
            .sortedBy { it.third }
            .mapIndexed { finalOrder, (_, speciesId, _) ->
                MatchPick(
                    side = PickSide.MINE,
                    speciesId = speciesId,
                    order = finalOrder + 1,
                )
            }
    }

    private fun resolveOrders(
        validSlots: List<Int>,
        orderBySlot: Map<Int, Int>,
    ): Map<Int, Int> {
        val maxOrder = validSlots.size.coerceAtMost(MAX_PICKS)
        val assigned = mutableMapOf<Int, Int>()
        val usedOrders = mutableSetOf<Int>()

        for (slot in validSlots) {
            val detected = orderBySlot[slot]
            if (detected != null && detected in 1..maxOrder && usedOrders.add(detected)) {
                assigned[slot] = detected
            }
        }
        val remainingOrders = (1..maxOrder).filter { it !in usedOrders }.iterator()
        for (slot in validSlots) {
            if (slot !in assigned && remainingOrders.hasNext()) {
                assigned[slot] = remainingOrders.next()
            }
        }
        return assigned
    }

    private fun parseTemplate(vararg rows: String): BooleanArray {
        val out = BooleanArray(GRID_SIZE * GRID_SIZE)
        for (y in 0 until GRID_SIZE) {
            val row = rows[y]
            for (x in 0 until GRID_SIZE) {
                out[y * GRID_SIZE + x] = row[x] == '#'
            }
        }
        return out
    }

    private fun diceSimilarity(a: BooleanArray, b: BooleanArray): Float {
        var best = 0f
        for (dy in -1..1) {
            for (dx in -1..1) {
                val score = shiftedDice(a, b, dx, dy)
                if (score > best) best = score
            }
        }
        return best
    }

    private fun shiftedDice(a: BooleanArray, b: BooleanArray, dx: Int, dy: Int): Float {
        var inter = 0
        var sumA = 0
        var sumB = 0
        for (y in 0 until GRID_SIZE) {
            val ty = y + dy
            for (x in 0 until GRID_SIZE) {
                val tx = x + dx
                val va = a[y * GRID_SIZE + x]
                val vb = ty in 0 until GRID_SIZE && tx in 0 until GRID_SIZE && b[ty * GRID_SIZE + tx]
                if (va) sumA++
                if (vb) sumB++
                if (va && vb) inter++
            }
        }
        val denom = sumA + sumB
        return if (denom == 0) 0f else (2f * inter) / denom
    }

    private fun selectedProbeRoi(slot: Int): NormalizedRoi = NormalizedRoi(
        left = 0.190f,
        top = 0.185f + slot * 0.116f,
        right = 0.220f,
        bottom = 0.265f + slot * 0.116f,
    )

    private fun measureBrightRatio(image: RgbImage, rect: PixelRect): Float {
        if (rect.width <= 1 || rect.height <= 1) return 0f
        var bright = 0
        var total = 0
        val stepX = (rect.width / 10).coerceAtLeast(1)
        val stepY = (rect.height / 10).coerceAtLeast(1)

        var y = rect.top
        while (y < rect.bottom) {
            var x = rect.left
            while (x < rect.right) {
                val rgb = image.getRgb(x, y)
                val r = rgbRed(rgb)
                val g = rgbGreen(rgb)
                val b = rgbBlue(rgb)
                val isWhite = r > 200 && g > 200 && b > 200
                val isGreenSelected = g > 165 && r > 100 && b < 85
                if (isWhite || isGreenSelected) bright++
                total++
                x += stepX
            }
            y += stepY
        }
        return if (total == 0) 0f else bright.toFloat() / total
    }
}
