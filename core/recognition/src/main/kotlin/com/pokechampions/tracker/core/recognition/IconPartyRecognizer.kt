package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.OpponentPokemon
import com.pokechampions.tracker.core.model.PokemonSpecies
import kotlin.math.max
import kotlin.math.min

data class SlotIconMatch(
    val slot: Int,
    val species: PokemonSpecies,
    val confidence: Float,
)

/**
 * 선출 창 좌측(내 파티) / 우측(상대 파티) 6슬롯의
 * `포켓몬 아이콘 + 타입 배지(1~2개)` 기반 통합 포켓몬 인식기.
 *
 * 닉네임이나 배틀 중 조기 항복의 영향을 받지 않습니다.
 */
object IconPartyRecognizer {

    private const val HIST_BINS = 15
    private const val HIST_WEIGHT = 0.72f
    private const val DHASH_WEIGHT = 0.28f
    private const val MIN_SLOT_CONFIDENCE = 0.45f

    private val wideLeftCardProbe = NormalizedRoi(0.14f, 0.20f, 0.175f, 0.78f)

    /**
     * 팀 프리뷰가 '준비단계'(좌측 넓은 이름 카드)인지 '준비완료'(좌측 좁은 아이콘+타입 카드)인지 판별합니다.
     */
    fun isReadyPreviewLayout(image: RgbImage, bounds: PixelRect): Boolean {
        val ratios = ScreenClassifier.measureColorRatios(image, wideLeftCardProbe.toPixelRect(bounds))
        return ratios.blueRatio < 0.35f
    }

    fun identifyOpponentParty(
        image: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        candidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
    ): List<OpponentPokemon> {
        val slots = if (isReadyPreviewLayout(image, bounds)) {
            profile.readyOpponentSlotRois
        } else {
            profile.opponentSlotRois
        }
        return slots.mapIndexedNotNull { slot, slotRoi ->
            val t1 = TypeBadgeClassifier.classify(image, slotRoi.type1.toPixelRect(bounds))
            val t2 = TypeBadgeClassifier.classify(image, slotRoi.type2.toPixelRect(bounds))
            val detectedTypes = listOfNotNull(t1, t2)

            val match = matchIconSlot(
                image = image,
                iconRect = slotRoi.icon.toPixelRect(bounds),
                detectedTypes = detectedTypes,
                candidates = candidates,
                signatures = signatures,
                isLeftBlueCard = false,
            ) ?: return@mapIndexedNotNull null

            OpponentPokemon(
                slot = slot,
                speciesId = match.species.speciesId,
                formId = match.species.formId,
                confidence = match.confidence,
            )
        }
    }

    fun identifyMyPartyByIcons(
        image: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        candidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
    ): List<SlotIconMatch> {
        if (isReadyPreviewLayout(image, bounds)) {
            return profile.readyMyPartySlotRois.mapIndexedNotNull { slot, slotRoi ->
                val t1 = TypeBadgeClassifier.classify(image, slotRoi.type1.toPixelRect(bounds))
                val t2 = TypeBadgeClassifier.classify(image, slotRoi.type2.toPixelRect(bounds))
                val match = matchIconSlot(
                    image = image,
                    iconRect = slotRoi.icon.toPixelRect(bounds),
                    detectedTypes = listOfNotNull(t1, t2),
                    candidates = candidates,
                    signatures = signatures,
                    isLeftBlueCard = true,
                ) ?: return@mapIndexedNotNull null
                SlotIconMatch(slot = slot, species = match.species, confidence = match.confidence)
            }
        }
        return profile.myPartyIconSlots.mapIndexedNotNull { slot, iconRoi ->
            val match = matchIconSlot(
                image = image,
                iconRect = iconRoi.toPixelRect(bounds),
                detectedTypes = emptyList(),
                candidates = candidates,
                signatures = signatures,
                isLeftBlueCard = true,
            ) ?: return@mapIndexedNotNull null
            SlotIconMatch(slot = slot, species = match.species, confidence = match.confidence)
        }
    }

    internal fun matchIconSlot(
        image: RgbImage,
        iconRect: PixelRect,
        detectedTypes: List<String>,
        candidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
        isLeftBlueCard: Boolean,
    ): SlotIconMatch? {
        val (obsHash, obsHist) = extractForegroundSignature(image, iconRect, isLeftBlueCard)
        if (obsHist.sum() == 0) return null

        val filtered = filterByTypes(candidates, detectedTypes)
        var bestSpecies: PokemonSpecies? = null
        var bestScore = 0f

        for (species in filtered) {
            val sig = signatures[species.speciesId to species.formId] ?: continue
            val histSim = histogramIntersection(obsHist, sig.hist15)
            val hashSim = PerceptualHash.similarity(obsHash, sig.dhash)
            val visualScore = histSim * HIST_WEIGHT + hashSim * DHASH_WEIGHT
            val typeBonus = if (detectedTypes.isNotEmpty()) 0.12f else 0f
            val totalScore = (visualScore + typeBonus).coerceAtMost(0.98f)
            if (totalScore > bestScore) {
                bestScore = totalScore
                bestSpecies = species
            }
        }

        val winner = bestSpecies ?: return null
        return if (bestScore >= MIN_SLOT_CONFIDENCE) {
            SlotIconMatch(slot = 0, species = winner, confidence = bestScore)
        } else {
            null
        }
    }

    private fun filterByTypes(
        candidates: List<PokemonSpecies>,
        detectedTypes: List<String>,
    ): List<PokemonSpecies> {
        // 선출 창에는 메가진화 폼이 등장하지 않으므로 기본/리전 폼 후보만 우선 사용
        val nonMega = candidates.filterNot { it.formId > 0 && it.nameEn.contains("Mega", ignoreCase = true) }
            .ifEmpty { candidates }
        if (detectedTypes.isEmpty()) return nonMega
        val expectedSet = detectedTypes.toSet()
        val exact = nonMega.filter { species ->
            val spSet = setOfNotNull(species.type1, species.type2)
            spSet == expectedSet
        }
        if (exact.isNotEmpty()) return exact

        val partial = nonMega.filter { species ->
            val spSet = setOfNotNull(species.type1, species.type2)
            spSet.intersect(expectedSet).isNotEmpty()
        }
        return partial.ifEmpty { nonMega }
    }

    internal fun extractForegroundSignature(
        image: RgbImage,
        rect: PixelRect,
        isLeftBlueCard: Boolean,
    ): Pair<Long, IntArray> {
        if (rect.width <= 2 || rect.height <= 2) return 0L to IntArray(HIST_BINS)

        val bins = IntArray(HIST_BINS)
        var fgCount = 0
        var minX = rect.right
        var maxX = rect.left
        var minY = rect.bottom
        var maxY = rect.top

        val stepX = (rect.width / 24).coerceAtLeast(1)
        val stepY = (rect.height / 24).coerceAtLeast(1)

        var y = rect.top
        while (y < rect.bottom) {
            var x = rect.left
            while (x < rect.right) {
                val rgb = image.getRgb(x, y)
                val r = rgbRed(rgb)
                val g = rgbGreen(rgb)
                val b = rgbBlue(rgb)
                if (!isSlotBackground(r, g, b, isLeftBlueCard)) {
                    minX = min(minX, x)
                    maxX = max(maxX, x)
                    minY = min(minY, y)
                    maxY = max(maxY, y)
                    bins[classifyColorBin(r, g, b)]++
                    fgCount++
                }
                x += stepX
            }
            y += stepY
        }

        if (fgCount == 0 || maxX <= minX || maxY <= minY) return 0L to IntArray(HIST_BINS)

        val normBins = IntArray(HIST_BINS) { (bins[it] * 1000) / fgCount }
        val fgRect = PixelRect(minX, minY, maxX + 1, maxY + 1)
        val dhash = PerceptualHash.computeDHash(image, fgRect)
        return dhash to normBins
    }

    private fun isSlotBackground(r: Int, g: Int, b: Int, isLeftBlueCard: Boolean): Boolean =
        if (isLeftBlueCard) {
            val isBlueCard = b in 105..230 && r in 30..130 && g in 30..135
            val isGreenSelected = g in 165..235 && r in 100..185 && b <= 75
            val isWhiteBorder = r > 230 && g > 230 && b > 230
            isBlueCard || isGreenSelected || isWhiteBorder
        } else {
            r in 55..155 && g <= 42 && b in 15..90
        }

    private fun classifyColorBin(r: Int, g: Int, b: Int): Int {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val maxC = max(rf, max(gf, bf))
        val minC = min(rf, min(gf, bf))
        val delta = maxC - minC
        val sat = if (maxC == 0f) 0f else delta / maxC

        if (sat < 0.18f || maxC < 0.16f) {
            return when {
                maxC < 0.30f -> 12
                maxC < 0.72f -> 13
                else -> 14
            }
        }
        val hue = when {
            delta == 0f -> 0f
            maxC == rf -> ((gf - bf) / delta) % 6f
            maxC == gf -> ((bf - rf) / delta) + 2f
            else -> ((rf - gf) / delta) + 4f
        } / 6f
        val normalizedHue = if (hue < 0f) hue + 1f else hue
        return ((normalizedHue * 12f).toInt() % 12).coerceIn(0, 11)
    }

    private fun histogramIntersection(a: IntArray, b: IntArray): Float {
        var sum = 0
        for (i in 0 until HIST_BINS) {
            sum += min(a[i], b[i])
        }
        return (sum / 1000f).coerceIn(0f, 1f)
    }
}
