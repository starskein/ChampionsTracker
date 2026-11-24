package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.ScreenState

data class ClassificationResult(
    val state: ScreenState,
    val confidence: Float,
)

/**
 * 초저비용(<5ms) ROI 색상 비율 기반 화면 분류기.
 *
 * Phase 0 실기기 샘플(2400×1080)에서 검증된 특징:
 * - RESULT: 좌하단 파란 닉네임 배너(B >= 0.70) + 우하단 빨간 닉네임 배너(R >= 0.70)
 * - TEAM_PREVIEW: 좌측 파란 파티(B >= 0.40) + 우측 빨간 파티(R >= 0.35)
 * - BATTLE: 우하단 커맨드 버튼 영역(B >= 0.42)
 */
object ScreenClassifier {

    private const val GRID_SAMPLES = 12
    private const val RESULT_BANNER_MIN = 0.70f
    private const val TP_LEFT_BLUE_MIN = 0.40f
    private const val TP_RIGHT_RED_MIN = 0.35f
    private const val TP_OPPOSITE_MAX = 0.18f
    private const val BATTLE_BUTTON_BLUE_MIN = 0.42f

    fun classify(
        image: RgbImage,
        preferredProfile: RoiProfileType = RoiProfileType.AUTO,
    ): ClassificationResult {
        val bounds = LetterboxDetector.detectGameBounds(image)
        val profile = RoiProfiles.resolve(preferredProfile, bounds.width, bounds.height)

        val resLeft = measureColorRatios(image, profile.resultLeftBanner.toPixelRect(bounds))
        val resRight = measureColorRatios(image, profile.resultRightBanner.toPixelRect(bounds))
        if (resLeft.blueRatio >= RESULT_BANNER_MIN && resRight.redRatio >= RESULT_BANNER_MIN) {
            val conf = ((resLeft.blueRatio + resRight.redRatio) / 2f).coerceIn(0f, 1f)
            return ClassificationResult(ScreenState.RESULT, conf)
        }

        val tpLeft = measureColorRatios(image, profile.teamPreviewLeftParty.toPixelRect(bounds))
        val tpRight = measureColorRatios(image, profile.teamPreviewRightParty.toPixelRect(bounds))
        val isLeftPartyBlue = tpLeft.blueRatio >= TP_LEFT_BLUE_MIN && tpLeft.redRatio <= TP_OPPOSITE_MAX
        val isRightPartyRed = tpRight.redRatio >= TP_RIGHT_RED_MIN && tpRight.blueRatio <= TP_OPPOSITE_MAX
        if (isLeftPartyBlue && isRightPartyRed) {
            val conf = ((tpLeft.blueRatio + tpRight.redRatio) / 2f).coerceIn(0f, 1f)
            return ClassificationResult(ScreenState.TEAM_PREVIEW, conf)
        }

        val battleBtn = measureColorRatios(image, profile.battleActionButtons.toPixelRect(bounds))
        if (battleBtn.blueRatio >= BATTLE_BUTTON_BLUE_MIN) {
            return ClassificationResult(ScreenState.BATTLE, battleBtn.blueRatio.coerceIn(0f, 1f))
        }

        return ClassificationResult(ScreenState.IDLE, 0f)
    }

    internal data class ColorRatios(
        val blueRatio: Float,
        val redRatio: Float,
        val goldRatio: Float,
    )

    internal fun measureColorRatios(image: RgbImage, rect: PixelRect): ColorRatios {
        if (rect.width <= 0 || rect.height <= 0) return ColorRatios(0f, 0f, 0f)

        var total = 0
        var blue = 0
        var red = 0
        var gold = 0

        for (iy in 0 until GRID_SAMPLES) {
            val y = rect.top + (rect.height * iy) / GRID_SAMPLES
            for (ix in 0 until GRID_SAMPLES) {
                val x = rect.left + (rect.width * ix) / GRID_SAMPLES
                val rgb = image.getRgb(x, y)
                val r = rgbRed(rgb)
                val g = rgbGreen(rgb)
                val b = rgbBlue(rgb)
                total++

                if (b > r + 25 && b > 90) blue++
                if (r > b + 25 && r > 90 && r > g + 20) red++
                if (r > 155 && g > 135 && b < 110) gold++
            }
        }
        return ColorRatios(
            blueRatio = blue.toFloat() / total,
            redRatio = red.toFloat() / total,
            goldRatio = gold.toFloat() / total,
        )
    }
}
