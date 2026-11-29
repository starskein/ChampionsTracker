package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.RoiProfileType
import kotlin.math.abs

data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

/** 0.0 ~ 1.0 정규화 좌표 ROI */
data class NormalizedRoi(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun toPixelRect(bounds: PixelRect): PixelRect = PixelRect(
        left = bounds.left + (left * bounds.width).toInt(),
        top = bounds.top + (top * bounds.height).toInt(),
        right = bounds.left + (right * bounds.width).toInt(),
        bottom = bounds.top + (bottom * bounds.height).toInt(),
    )
}

data class OpponentSlotRoi(
    val icon: NormalizedRoi,
    val type1: NormalizedRoi,
    val type2: NormalizedRoi,
)

data class RoiProfile(
    val type: RoiProfileType,
    val teamPreviewLeftParty: NormalizedRoi,
    val teamPreviewRightParty: NormalizedRoi,
    val myPartyTextArea: NormalizedRoi,
    val myPartyIconSlots: List<NormalizedRoi>,
    val readyMyPartySlotRois: List<OpponentSlotRoi>,
    val opponentSlots: List<NormalizedRoi>,
    val opponentSlotRois: List<OpponentSlotRoi>,
    val readyOpponentSlotRois: List<OpponentSlotRoi>,
    val battleActionButtons: NormalizedRoi,
    val battleOpponentName: NormalizedRoi,
    val resultLeftBanner: NormalizedRoi,
    val resultRightBanner: NormalizedRoi,
    val myResultBadge: NormalizedRoi,
    val oppResultBadge: NormalizedRoi,
)

object RoiProfiles {

    /** Phase 0 실기기 샘플(Galaxy S21+, 2400×1080, 20:9 가로) 기준 실측 프로필 */
    val profile20x9 = RoiProfile(
        type = RoiProfileType.RATIO_20_9,
        teamPreviewLeftParty = NormalizedRoi(0.18f, 0.15f, 0.32f, 0.82f),
        teamPreviewRightParty = NormalizedRoi(0.75f, 0.15f, 0.87f, 0.82f),
        myPartyTextArea = NormalizedRoi(0.135f, 0.14f, 0.295f, 0.84f),
        myPartyIconSlots = List(6) { i ->
            NormalizedRoi(0.296f, 0.145f + i * 0.116f, 0.348f, 0.238f + i * 0.116f)
        },
        readyMyPartySlotRois = List(6) { i ->
            val yTop = 0.178f + i * 0.116f
            OpponentSlotRoi(
                icon = NormalizedRoi(0.212f, yTop, 0.264f, yTop + 0.095f),
                type1 = NormalizedRoi(0.268f, 0.191f + i * 0.116f, 0.288f, 0.229f + i * 0.116f),
                type2 = NormalizedRoi(0.289f, 0.191f + i * 0.116f, 0.309f, 0.229f + i * 0.116f),
            )
        },
        opponentSlots = List(6) { i ->
            NormalizedRoi(0.745f, 0.14f + i * 0.116f, 0.875f, 0.24f + i * 0.116f)
        },
        opponentSlotRois = List(6) { i ->
            val yTop = 0.145f + i * 0.116f
            OpponentSlotRoi(
                icon = NormalizedRoi(0.768f, yTop, 0.825f, yTop + 0.095f),
                type1 = NormalizedRoi(0.827f, 0.156f + i * 0.116f, 0.847f, 0.194f + i * 0.116f),
                type2 = NormalizedRoi(0.848f, 0.156f + i * 0.116f, 0.868f, 0.194f + i * 0.116f),
            )
        },
        readyOpponentSlotRois = List(6) { i ->
            val yTop = 0.178f + i * 0.116f
            OpponentSlotRoi(
                icon = NormalizedRoi(0.710f, yTop, 0.766f, yTop + 0.095f),
                type1 = NormalizedRoi(0.766f, 0.191f + i * 0.116f, 0.786f, 0.229f + i * 0.116f),
                type2 = NormalizedRoi(0.787f, 0.191f + i * 0.116f, 0.807f, 0.229f + i * 0.116f),
            )
        },
        battleActionButtons = NormalizedRoi(0.84f, 0.55f, 0.95f, 0.90f),
        battleOpponentName = NormalizedRoi(0.81f, 0.03f, 0.94f, 0.09f),
        resultLeftBanner = NormalizedRoi(0.18f, 0.86f, 0.37f, 0.96f),
        resultRightBanner = NormalizedRoi(0.62f, 0.86f, 0.81f, 0.96f),
        myResultBadge = NormalizedRoi(0.14f, 0.48f, 0.39f, 0.82f),
        oppResultBadge = NormalizedRoi(0.61f, 0.48f, 0.86f, 0.82f),
    )

    val profile16x9 = profile20x9.copy(
        type = RoiProfileType.RATIO_16_9,
        teamPreviewLeftParty = NormalizedRoi(0.12f, 0.15f, 0.30f, 0.82f),
        teamPreviewRightParty = NormalizedRoi(0.72f, 0.15f, 0.88f, 0.82f),
        myPartyTextArea = NormalizedRoi(0.08f, 0.14f, 0.26f, 0.84f),
    )

    fun resolve(preferred: RoiProfileType, width: Int, height: Int): RoiProfile = when (preferred) {
        RoiProfileType.RATIO_16_9 -> profile16x9
        RoiProfileType.RATIO_20_9, RoiProfileType.RATIO_19_5_9, RoiProfileType.RATIO_4_3 -> profile20x9
        RoiProfileType.AUTO -> {
            val ratio = if (height > 0) width.toFloat() / height.toFloat() else 2.22f
            if (abs(ratio - 16f / 9f) < abs(ratio - 20f / 9f)) profile16x9 else profile20x9
        }
    }
}

/**
 * 상하/좌우 검은 레터박스를 감지해 실제 게임 렌더 영역을 반환합니다.
 */
object LetterboxDetector {

    private const val DARK_LUMA_LIMIT = 14
    private const val MAX_MARGIN_RATIO = 0.2f
    private const val SAMPLE_STEP = 16

    fun detectGameBounds(image: RgbImage): PixelRect {
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0) return PixelRect(0, 0, 0, 0)

        val maxXMargin = (w * MAX_MARGIN_RATIO).toInt()
        val maxYMargin = (h * MAX_MARGIN_RATIO).toInt()

        var left = 0
        while (left < maxXMargin && isColumnDark(image, left)) left++

        var right = w
        while (right > w - maxXMargin && isColumnDark(image, right - 1)) right--

        var top = 0
        while (top < maxYMargin && isRowDark(image, top)) top++

        var bottom = h
        while (bottom > h - maxYMargin && isRowDark(image, bottom - 1)) bottom--

        return PixelRect(left, top, right, bottom)
    }

    private fun isColumnDark(image: RgbImage, x: Int): Boolean {
        val step = (image.height / SAMPLE_STEP).coerceAtLeast(1)
        var y = 0
        while (y < image.height) {
            if (rgbLuma(image.getRgb(x, y)) > DARK_LUMA_LIMIT) return false
            y += step
        }
        return true
    }

    private fun isRowDark(image: RgbImage, y: Int): Boolean {
        val step = (image.width / SAMPLE_STEP).coerceAtLeast(1)
        var x = 0
        while (x < image.width) {
            if (rgbLuma(image.getRgb(x, y)) > DARK_LUMA_LIMIT) return false
            x += step
        }
        return true
    }
}
