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
    internal const val HUE_BINS = 12
    internal const val HIST_WEIGHT = 0.72f
    internal const val DHASH_WEIGHT = 0.28f
    private const val SOFT_GRAY_WEIGHT = 0.80f
    private const val SOFT_GREEN_WEIGHT = 0.55f
    internal const val MISSING_HUE_SIG_MIN = 120
    internal const val MISSING_HUE_OBS_MAX = 15
    internal const val DOMINANT_HUE_SIG_MIN = 350
    internal const val DOMINANT_HUE_OBS_MAX = 100
    internal const val OBS_ACHROMATIC_DOMINANT_MIN = 400
    internal const val SIG_ACHROMATIC_ABSENT_MAX = 100
    internal const val MISSING_HUE_PENALTY = 0.14f
    internal const val OBS_DISTINCT_HUE_MIN = 55
    internal const val SIG_ACHROMATIC_CANDIDATE_MIN = 750
    internal const val SIG_HUE_ABSENT_MAX = 10
    internal const val ABSENT_OBS_HUE_PENALTY = 0.16f
    internal const val WIDE_OBS_ASPECT_MIN = 185
    internal const val COMPACT_SIG_ASPECT_MAX = 130
    internal const val WIDE_ASPECT_PENALTY = 0.35f
    internal const val WIDE_ASPECT_BONUS = 0.25f
    private const val CASTFORM_SPECIES_ID = 351
    private const val CRIMSON_BLEED_MAX_DELTA = 0.28f
    private const val CRIMSON_BLEED_MAX_SAT = 0.58f
    internal val CRIMSON_BLEED_BINS = setOf(0, 11)
    internal val BLUE_CARD_BLEED_BINS = setOf(7, 8)
    private const val MIN_SLOT_CONFIDENCE = 0.20f
    private const val MIN_OPP_CARD_BG_RATIO = 0.12f
    private const val MIN_VALID_OPP_CARD_SLOTS = 4
    internal const val LOW_HIST_THRESHOLD = 0.08f
    internal const val EXACT_TYPE_BONUS = 0.65f
    internal const val PARTIAL_TYPE_BONUS = 0.15f
    internal const val MISMATCH_TYPE_PENALTY = -0.15f
    private const val MAX_RAW_SCORE = 1.65f
    private const val TOP_K_PER_SLOT = 6

    // 우측 상대 카드의 외곽(x: 0.840..0.872)은 '준비단계'에서만 빨간 카드가 차지하고
    // '준비완료'에서는 카드가 좌측(0.810 이하)으로 이동해 어두운 배경(redRatio ≈ 0.0)이 드러납니다.
    private val selectRightCardEdgeProbe = NormalizedRoi(0.840f, 0.20f, 0.872f, 0.78f)

    /**
     * 팀 프리뷰가 '준비단계'(우측 카드가 0.872까지 확장)인지 '준비완료'(카드가 중앙쪽으로 이동)인지 판별합니다.
     */
    fun isReadyPreviewLayout(image: RgbImage, bounds: PixelRect): Boolean {
        val probe = selectRightCardEdgeProbe.scaleFrom20x9(bounds.aspectRatio()).toPixelRect(bounds)
        val ratios = ScreenClassifier.measureColorRatios(image, probe)
        return ratios.redRatio < 0.22f
    }

    fun identifyOpponentParty(
        image: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        candidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
        shinySignatures: Map<Pair<Int, Int>, IconSignature> = emptyMap(),
    ): List<OpponentPokemon> {
        val slots = if (isReadyPreviewLayout(image, bounds)) {
            profile.readyOpponentSlotRois
        } else {
            profile.opponentSlotRois
        }
        val validCardSlots = slots.count { slotRoi ->
            measureSlotBackgroundRatio(image, slotRoi.icon.toPixelRect(bounds), isLeftBlueCard = false) >=
                MIN_OPP_CARD_BG_RATIO
        }
        if (validCardSlots < MIN_VALID_OPP_CARD_SLOTS) return emptyList()

        val slotTopMatches = slots.mapIndexed { slot, slotRoi ->
            val t1 = TypeBadgeClassifier.classify(image, slotRoi.type1.toPixelRect(bounds), isLeftCard = false)
            val t2 = TypeBadgeClassifier.classify(image, slotRoi.type2.toPixelRect(bounds), isLeftCard = false)
            slot to rankIconSlot(
                image = image,
                iconRect = slotRoi.icon.toPixelRect(bounds),
                detectedTypes = listOfNotNull(t1, t2),
                candidates = candidates,
                signatures = signatures,
                shinySignatures = shinySignatures,
                isLeftBlueCard = false,
            )
        }
        return assignUniqueSlots(slotTopMatches).map { match ->
            OpponentPokemon(
                slot = match.slot,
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
        shinySignatures: Map<Pair<Int, Int>, IconSignature> = emptyMap(),
    ): List<SlotIconMatch> {
        if (isReadyPreviewLayout(image, bounds)) {
            val slotTopMatches = profile.readyMyPartySlotRois.mapIndexed { slot, slotRoi ->
                val t1 = TypeBadgeClassifier.classify(image, slotRoi.type1.toPixelRect(bounds), isLeftCard = true)
                val t2 = TypeBadgeClassifier.classify(image, slotRoi.type2.toPixelRect(bounds), isLeftCard = true)
                slot to rankIconSlot(
                    image = image,
                    iconRect = slotRoi.icon.toPixelRect(bounds),
                    detectedTypes = listOfNotNull(t1, t2),
                    candidates = candidates,
                    signatures = signatures,
                    shinySignatures = shinySignatures,
                    isLeftBlueCard = true,
                )
            }
            return assignUniqueSlots(slotTopMatches)
        }
        val slotTopMatches = profile.myPartyIconSlots.mapIndexed { slot, iconRoi ->
            slot to rankIconSlot(
                image = image,
                iconRect = iconRoi.toPixelRect(bounds),
                detectedTypes = emptyList(),
                candidates = candidates,
                signatures = signatures,
                shinySignatures = shinySignatures,
                isLeftBlueCard = true,
            )
        }
        return assignUniqueSlots(slotTopMatches)
    }

    internal fun matchIconSlot(
        image: RgbImage,
        iconRect: PixelRect,
        detectedTypes: List<String>,
        candidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
        isLeftBlueCard: Boolean,
        shinySignatures: Map<Pair<Int, Int>, IconSignature> = emptyMap(),
    ): SlotIconMatch? = rankIconSlot(
        image = image,
        iconRect = iconRect,
        detectedTypes = detectedTypes,
        candidates = candidates,
        signatures = signatures,
        shinySignatures = shinySignatures,
        isLeftBlueCard = isLeftBlueCard,
    ).firstOrNull()

    private fun rankIconSlot(
        image: RgbImage,
        iconRect: PixelRect,
        detectedTypes: List<String>,
        candidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
        shinySignatures: Map<Pair<Int, Int>, IconSignature>,
        isLeftBlueCard: Boolean,
    ): List<SlotIconMatch> {
        val (obsHash, obsHist, obsAspect100) = extractForegroundSignature(image, iconRect, isLeftBlueCard)
        if (obsHist.sum() == 0) return emptyList()

        val previewEligible = candidates
            .filterNot {
                it.formId > 0 && (
                    it.speciesId == CASTFORM_SPECIES_ID ||
                        it.nameEn.contains("Mega", ignoreCase = true) ||
                        it.nameEn.contains("Blade", ignoreCase = true) ||
                        it.nameEn.contains("Hero", ignoreCase = true)
                    )
            }
            .ifEmpty { candidates }
        val expectedSet = detectedTypes.toSet()

        return previewEligible.mapNotNull { species ->
            val key = species.speciesId to species.formId
            val sig = signatures[key] ?: return@mapNotNull null
            val normalResult = scoreSignatureDetailed(obsHash, obsHist, obsAspect100, sig, isLeftBlueCard)
            val shinySig = shinySignatures[key]
            val bestVisual = if (shinySig != null) {
                val shinyResult = scoreSignatureDetailed(obsHash, obsHist, obsAspect100, shinySig, isLeftBlueCard)
                if (shinyResult.first > normalResult.first) shinyResult else normalResult
            } else {
                normalResult
            }
            val visualScore = bestVisual.first
            val bestHistSim = bestVisual.second
            val typeBonus = computeTypeBonus(species, expectedSet, bestHistSim)
            val rawScore = visualScore + typeBonus
            if (rawScore >= MIN_SLOT_CONFIDENCE) {
                val normalizedConfidence = (rawScore / MAX_RAW_SCORE).coerceIn(0.05f, 0.99f)
                rawScore to SlotIconMatch(slot = 0, species = species, confidence = normalizedConfidence)
            } else {
                null
            }
        }.sortedByDescending { it.first }.take(TOP_K_PER_SLOT).map { it.second }
    }

    /**
     * 6슬롯 간 동일 도감 번호(speciesId) 중복 매칭(Species Clause: 예. 히트로토무 + 일반 로토무 동시 배정)을
     * 방지하기 위해 최고 신뢰도 슬롯부터 우선 배정하고, 중복 시 차선 후보를 사용합니다.
     */
    internal fun assignUniqueSlots(
        slotCandidates: List<Pair<Int, List<SlotIconMatch>>>,
    ): List<SlotIconMatch> {
        val assigned = mutableMapOf<Int, SlotIconMatch>()
        val usedSpeciesIds = mutableSetOf<Int>()
        val ordered = slotCandidates.sortedByDescending { it.second.firstOrNull()?.confidence ?: 0f }

        for ((slot, list) in ordered) {
            if (list.isEmpty()) continue
            val pick = list.firstOrNull { it.species.speciesId !in usedSpeciesIds }
                ?: list.first()
            usedSpeciesIds.add(pick.species.speciesId)
            assigned[slot] = pick.copy(slot = slot)
        }
        return assigned.values.sortedBy { it.slot }
    }

    internal fun extractForegroundSignature(
        image: RgbImage,
        rect: PixelRect,
        isLeftBlueCard: Boolean,
    ): Triple<Long, IntArray, Int> {
        if (rect.width <= 2 || rect.height <= 2) return Triple(0L, IntArray(HIST_BINS), 100)

        val bins = IntArray(HIST_BINS)
        var fgCount = 0
        var minX = rect.right
        var maxX = rect.left
        var minY = rect.bottom
        var maxY = rect.top
        val yPad = (rect.height / 14).coerceAtLeast(2)
        val rowCounts = IntArray(rect.height)
        val colCounts = IntArray(rect.width)

        val stepX = (rect.width / 24).coerceAtLeast(1)
        val stepY = (rect.height / 24).coerceAtLeast(1)

        var y = rect.top
        while (y < rect.bottom) {
            var x = rect.left
            val inInnerY = y >= rect.top + yPad && y < rect.bottom - yPad
            while (x < rect.right) {
                val rgb = image.getRgb(x, y)
                val r = rgbRed(rgb)
                val g = rgbGreen(rgb)
                val b = rgbBlue(rgb)
                if (isSlotBackground(r, g, b, isLeftBlueCard)) {
                    x += stepX
                    continue
                }
                minX = min(minX, x)
                maxX = max(maxX, x)
                minY = min(minY, y)
                maxY = max(maxY, y)
                if (inInnerY) {
                    rowCounts[y - rect.top]++
                    colCounts[x - rect.left]++
                }
                bins[classifyColorBin(r, g, b, isLeftBlueCard)]++
                fgCount++
                x += stepX
            }
            y += stepY
        }

        if (fgCount == 0 || maxX <= minX || maxY <= minY) return Triple(0L, IntArray(HIST_BINS), 100)

        val normBins = IntArray(HIST_BINS) { (bins[it] * 1000) / fgCount }
        val fgRect = PixelRect(minX, minY, maxX + 1, maxY + 1)
        val dhash = PerceptualHash.computeDHash(image, fgRect) { r, g, b ->
            isSlotBackground(r, g, b, isLeftBlueCard)
        }
        val aspect100 = computeRobustAspect100(rowCounts, colCounts)
        return Triple(dhash, normBins, aspect100)
    }

    private fun isSlotBackground(r: Int, g: Int, b: Int, isLeftBlueCard: Boolean): Boolean =
        if (isLeftBlueCard) {
            val isBlueCard = b in 105..230 && r in 30..130 && g in 30..135
            val isGreenSelected = g in 165..235 && r in 100..185 && b <= 75
            val isWhiteBorder = r > 246 && g > 246 && b > 246
            isBlueCard || isGreenSelected || isWhiteBorder
        } else {
            isOpponentCardBackground(r, g, b)
        }

    private fun classifyColorBin(r: Int, g: Int, b: Int, isLeftBlueCard: Boolean): Int {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val maxC = max(rf, max(gf, bf))
        val minC = min(rf, min(gf, bf))
        val delta = maxC - minC
        val sat = if (maxC == 0f) 0f else delta / maxC
        val achromaticBin = when {
            maxC < 0.30f -> 12
            maxC < 0.72f -> 13
            else -> 14
        }

        if (sat < 0.18f || maxC < 0.16f) return achromaticBin
        val rawHue = when (maxC) {
            rf -> ((gf - bf) / delta) % 6f
            gf -> ((bf - rf) / delta) + 2f
            else -> ((rf - gf) / delta) + 4f
        } / 6f
        val bin = ((((rawHue + 1f) % 1f) * 12f).toInt() % 12).coerceIn(0, 11)
        val isCrimsonBleed = !isLeftBlueCard &&
            bin in CRIMSON_BLEED_BINS &&
            delta < CRIMSON_BLEED_MAX_DELTA &&
            sat < CRIMSON_BLEED_MAX_SAT
        return if (isCrimsonBleed) achromaticBin else bin
    }

    internal fun histogramIntersection(obs: IntArray, sig: IntArray, isLeftBlueCard: Boolean): Float {
        var sum = 0f
        for (i in 0 until HIST_BINS) {
            sum += min(obs[i], sig[i])
        }
        val m4 = min(obs[4], sig[4])
        val m5 = min(obs[5], sig[5])
        val softGreen = min(obs[4] - m4, sig[5] - m5) + min(obs[5] - m5, sig[4] - m4)
        sum += softGreen * SOFT_GREEN_WEIGHT
        val m12 = min(obs[12], sig[12])
        val m13 = min(obs[13], sig[13])
        val softGray = min(obs[12] - m12, sig[13] - m13) + min(obs[13] - m13, sig[12] - m12)
        sum += softGray * SOFT_GRAY_WEIGHT
        val penalty = computeHueMismatchPenalty(obs, sig, isLeftBlueCard)
        return ((sum / 1000f).coerceIn(0f, 1f) - penalty).coerceAtLeast(0f)
    }
}

private fun computeHueMismatchPenalty(obs: IntArray, sig: IntArray, isLeftBlueCard: Boolean): Float {
    var penalty = 0f
    val hueBins = IconPartyRecognizer.HUE_BINS
    for (i in 0 until hueBins) {
        val prev = (i + hueBins - 1) % hueBins
        val next = (i + 1) % hueBins
        val obsNeighborSum = obs[i] + obs[prev] + obs[next]
        val isMissing = sig[i] >= IconPartyRecognizer.MISSING_HUE_SIG_MIN &&
            obsNeighborSum < IconPartyRecognizer.MISSING_HUE_OBS_MAX
        val isDominantMismatch = !isLeftBlueCard &&
            sig[i] >= IconPartyRecognizer.DOMINANT_HUE_SIG_MIN &&
            obsNeighborSum < IconPartyRecognizer.DOMINANT_HUE_OBS_MAX
        if (isMissing || isDominantMismatch) {
            penalty += IconPartyRecognizer.MISSING_HUE_PENALTY
        }
    }
    if (!isLeftBlueCard &&
        obs[12] + obs[13] >= IconPartyRecognizer.OBS_ACHROMATIC_DOMINANT_MIN &&
        sig[12] + sig[13] < IconPartyRecognizer.SIG_ACHROMATIC_ABSENT_MAX
    ) {
        penalty += IconPartyRecognizer.MISSING_HUE_PENALTY
    }
    return penalty + computeAbsentObservedHuePenalty(obs, sig, isLeftBlueCard)
}

private fun computeAbsentObservedHuePenalty(obs: IntArray, sig: IntArray, isLeftBlueCard: Boolean): Float {
    if (sig[12] + sig[13] + sig[14] < IconPartyRecognizer.SIG_ACHROMATIC_CANDIDATE_MIN) return 0f
    val hueBins = IconPartyRecognizer.HUE_BINS
    val bleedBins = if (isLeftBlueCard) {
        IconPartyRecognizer.BLUE_CARD_BLEED_BINS
    } else {
        IconPartyRecognizer.CRIMSON_BLEED_BINS
    }
    var penalty = 0f
    for (i in 0 until hueBins) {
        if (i in bleedBins || obs[i] < IconPartyRecognizer.OBS_DISTINCT_HUE_MIN) continue
        val prev = (i + hueBins - 1) % hueBins
        val next = (i + 1) % hueBins
        if (sig[i] + sig[prev] + sig[next] < IconPartyRecognizer.SIG_HUE_ABSENT_MAX) {
            penalty += IconPartyRecognizer.ABSENT_OBS_HUE_PENALTY
        }
    }
    return penalty
}

private fun scoreSignatureDetailed(
    obsHash: Long,
    obsHist: IntArray,
    obsAspect100: Int,
    sig: IconSignature,
    isLeftBlueCard: Boolean,
): Pair<Float, Float> {
    val histSim = IconPartyRecognizer.histogramIntersection(obsHist, sig.hist15, isLeftBlueCard)
    val hashSim = PerceptualHash.similarity(obsHash, sig.dhash)
    val aspectAdjustment = computeAspectAdjustment(
        obsAspect100 = obsAspect100,
        sigAspect100 = sig.aspect100,
        wideMin = IconPartyRecognizer.WIDE_OBS_ASPECT_MIN,
        compactMax = IconPartyRecognizer.COMPACT_SIG_ASPECT_MAX,
        penalty = IconPartyRecognizer.WIDE_ASPECT_PENALTY,
        bonus = IconPartyRecognizer.WIDE_ASPECT_BONUS,
    )
    val visualScore = histSim * IconPartyRecognizer.HIST_WEIGHT +
        hashSim * IconPartyRecognizer.DHASH_WEIGHT +
        aspectAdjustment
    return visualScore to histSim
}

private fun computeTypeBonus(
    species: PokemonSpecies,
    expectedSet: Set<String>,
    bestHistSim: Float,
): Float {
    if (expectedSet.isEmpty()) return 0f
    val spSet = setOfNotNull(species.type1, species.type2)
    return when {
        spSet == expectedSet -> if (bestHistSim <= IconPartyRecognizer.LOW_HIST_THRESHOLD) {
            IconPartyRecognizer.PARTIAL_TYPE_BONUS
        } else {
            IconPartyRecognizer.EXACT_TYPE_BONUS
        }
        spSet.intersect(expectedSet).isNotEmpty() -> IconPartyRecognizer.PARTIAL_TYPE_BONUS
        else -> IconPartyRecognizer.MISMATCH_TYPE_PENALTY
    }
}

private fun isOpponentCardBackground(r: Int, g: Int, b: Int): Boolean =
    r in 35..185 && g <= 52 && b in 8..110 && r >= g + 30 && r >= b + 15

private fun measureSlotBackgroundRatio(
    image: RgbImage,
    rect: PixelRect,
    isLeftBlueCard: Boolean,
): Float {
    if (rect.width <= 2 || rect.height <= 2 || isLeftBlueCard) return 1f
    val stepX = (rect.width / 16).coerceAtLeast(1)
    val stepY = (rect.height / 16).coerceAtLeast(1)
    var bgCount = 0
    var total = 0
    var y = rect.top
    while (y < rect.bottom) {
        var x = rect.left
        while (x < rect.right) {
            val rgb = image.getRgb(x, y)
            if (isOpponentCardBackground(rgbRed(rgb), rgbGreen(rgb), rgbBlue(rgb))) {
                bgCount++
            }
            total++
            x += stepX
        }
        y += stepY
    }
    return if (total == 0) 0f else bgCount.toFloat() / total
}

private fun computeAspectAdjustment(
    obsAspect100: Int,
    sigAspect100: Int,
    wideMin: Int,
    compactMax: Int,
    penalty: Float,
    bonus: Float,
): Float = when {
    obsAspect100 >= wideMin && sigAspect100 < compactMax -> -penalty
    obsAspect100 >= wideMin && sigAspect100 >= wideMin -> bonus
    else -> 0f
}

private fun computeRobustAspect100(rowCounts: IntArray, colCounts: IntArray): Int {
    val rowPeak = rowCounts.maxOrNull() ?: 0
    val colPeak = colCounts.maxOrNull() ?: 0
    if (rowPeak <= 0 || colPeak <= 0) return 100
    val rowThr = (rowPeak * 0.20f).toInt().coerceAtLeast(2)
    val colThr = (colPeak * 0.20f).toInt().coerceAtLeast(2)
    val firstY = rowCounts.indexOfFirst { it >= rowThr }
    val lastY = rowCounts.indexOfLast { it >= rowThr }
    val firstX = colCounts.indexOfFirst { it >= colThr }
    val lastX = colCounts.indexOfLast { it >= colThr }
    return if (firstX in 0..lastX && firstY in 0..lastY) {
        ((lastX - firstX + 1) * 100) / (lastY - firstY + 1)
    } else {
        100
    }
}
