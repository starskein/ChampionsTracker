package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.ScreenState

data class ClassificationResult(
    val state: ScreenState,
    val confidence: Float,
)

/**
 * 초저비용(<5ms) 복합 ROI 구조 기반 화면 분류기.
 *
 * Phase 0 실기기 샘플(2400×1080) 실측 검증 기준:
 * - RESULT: 좌하단 파란 배너(B >= 0.80) + 우하단 빨간 배너(R >= 0.80) + 화면 정중앙 검은 세로 분할선(>= 0.90)
 * - TEAM_PREVIEW: 좌측 파란 파티(B >= 0.40) + 우측 빨간 파티(R >= 0.35)
 * - BATTLE: 우하단 파란 액션 버튼(B >= 0.40) + 우상단 상대 포켓몬 빨간 이름 바(R >= 0.50)
 */
object ScreenClassifier {

    private const val GRID_SAMPLES = 12
    private const val RESULT_BANNER_MIN = 0.80f
    private const val RESULT_OPPOSITE_MAX = 0.15f
    private const val RESULT_CENTER_DIVIDER_MIN = 0.90f
    private const val VS_BANNER_MIN = 0.45f
    private const val VS_OPPOSITE_MAX = 0.12f
    private const val VS_CENTER_DIVIDER_MAX = 0.70f
    private const val TP_LEFT_BLUE_MIN = 0.40f
    private const val TP_RIGHT_RED_MIN = 0.35f
    private const val TP_OPPOSITE_MAX = 0.18f
    private const val TP_BOTTOM_BUTTON_MIN = 0.20f
    private const val BATTLE_BUTTON_BLUE_MIN = 0.40f
    private const val BATTLE_OPP_BAR_RED_MIN = 0.50f
    private const val DIVIDER_SAMPLES = 40
    private const val DIVIDER_DARK_LUMA = 35
    private const val DIVIDER_HALF_WIDTH_PX = 3

    fun classify(
        image: RgbImage,
        preferredProfile: RoiProfileType = RoiProfileType.AUTO,
    ): ClassificationResult {
        if (image.width < image.height) return ClassificationResult(ScreenState.IDLE, 0f)
        val bounds = LetterboxDetector.detectGameBounds(image)
        val profile = RoiProfiles.resolve(preferredProfile, bounds.width, bounds.height)

        val resLeft = measureColorRatios(image, profile.resultLeftBanner.toPixelRect(bounds))
        val resRight = measureColorRatios(image, profile.resultRightBanner.toPixelRect(bounds))
        classifyBottomBanners(image, bounds, resLeft, resRight)?.let { return it }

        val tpLeft = measureColorRatios(image, profile.teamPreviewLeftParty.toPixelRect(bounds))
        val tpRight = measureColorRatios(image, profile.teamPreviewRightParty.toPixelRect(bounds))
        val isLeftPartyBlue = tpLeft.blueRatio >= TP_LEFT_BLUE_MIN && tpLeft.redRatio <= TP_OPPOSITE_MAX
        val isRightPartyRed = tpRight.redRatio >= TP_RIGHT_RED_MIN && tpRight.blueRatio <= TP_OPPOSITE_MAX
        val aspect = bounds.aspectRatio()
        val previewBottomLeft = if (aspect < 16f / 9f) {
            measureColorRatios(
                image,
                RoiProfiles.profile20x9.resultLeftBanner.scaleFrom20x9(aspect, 0.5f, 0.5f).toPixelRect(bounds),
            )
        } else {
            resLeft
        }
        val previewBottomRight = if (aspect < 16f / 9f) {
            measureColorRatios(
                image,
                RoiProfiles.profile20x9.resultRightBanner.scaleFrom20x9(aspect, 0.5f, 0.5f).toPixelRect(bounds),
            )
        } else {
            resRight
        }
        val hasBottomPreviewButton = previewBottomLeft.blueRatio >= TP_BOTTOM_BUTTON_MIN ||
            previewBottomRight.redRatio >= TP_BOTTOM_BUTTON_MIN
        if (isLeftPartyBlue && isRightPartyRed && hasBottomPreviewButton) {
            return ClassificationResult(
                ScreenState.TEAM_PREVIEW,
                ((tpLeft.blueRatio + tpRight.redRatio) / 2f).coerceIn(0f, 1f),
            )
        }

        val battleBtn = measureColorRatios(image, profile.battleActionButtons.toPixelRect(bounds))
        val oppTopBar = measureColorRatios(image, profile.battleOpponentName.toPixelRect(bounds))
        return if (battleBtn.blueRatio >= BATTLE_BUTTON_BLUE_MIN && oppTopBar.redRatio >= BATTLE_OPP_BAR_RED_MIN) {
            ClassificationResult(
                ScreenState.BATTLE,
                ((battleBtn.blueRatio + oppTopBar.redRatio) / 2f).coerceIn(0f, 1f),
            )
        } else {
            ClassificationResult(ScreenState.IDLE, 0f)
        }
    }

    private fun classifyBottomBanners(
        image: RgbImage,
        bounds: PixelRect,
        resLeft: ColorRatios,
        resRight: ColorRatios,
    ): ClassificationResult? {
        if (resLeft.blueRatio < VS_BANNER_MIN || resRight.redRatio < VS_BANNER_MIN) return null

        val centerDivider = measureCenterDividerRatio(image, bounds)
        val isResultBanners = resLeft.blueRatio >= RESULT_BANNER_MIN &&
            resLeft.redRatio <= RESULT_OPPOSITE_MAX &&
            resRight.redRatio >= RESULT_BANNER_MIN &&
            resRight.blueRatio <= RESULT_OPPOSITE_MAX
        val isVsBanners = resLeft.redRatio <= VS_OPPOSITE_MAX &&
            resRight.blueRatio <= VS_OPPOSITE_MAX &&
            centerDivider < VS_CENTER_DIVIDER_MAX
        val conf = ((resLeft.blueRatio + resRight.redRatio) / 2f).coerceIn(0f, 1f)
        return when {
            isResultBanners && centerDivider >= RESULT_CENTER_DIVIDER_MIN ->
                ClassificationResult(ScreenState.RESULT, conf)
            isVsBanners ->
                ClassificationResult(ScreenState.BATTLE, conf)
            else -> null
        }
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

    /** 결과 화면 정중앙(x = 0.50)을 가로지르는 검은 세로 분할선 비율 측정 */
    internal fun measureCenterDividerRatio(image: RgbImage, bounds: PixelRect): Float {
        if (bounds.width <= 10 || bounds.height <= 10) return 0f
        val centerX = bounds.left + bounds.width / 2
        var darkCount = 0

        for (i in 0 until DIVIDER_SAMPLES) {
            val y = bounds.top + ((0.05f + 0.90f * i / DIVIDER_SAMPLES) * bounds.height).toInt()
            var minLuma = 255
            for (dx in -DIVIDER_HALF_WIDTH_PX..DIVIDER_HALF_WIDTH_PX) {
                val luma = rgbLuma(image.getRgb(centerX + dx, y))
                if (luma < minLuma) minLuma = luma
            }
            if (minLuma < DIVIDER_DARK_LUMA) darkCount++
        }
        return darkCount.toFloat() / DIVIDER_SAMPLES
    }
}
