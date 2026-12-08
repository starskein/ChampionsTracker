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
    fun aspectRatio(): Float = if (height > 0) width.toFloat() / height.toFloat() else 20f / 9f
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

    /**
     * 포켓몬 챔피언스 UI는 Unity CanvasScaler(Expand, 16:9 기준) 규칙을 따릅니다:
     * - aspect >= 16:9 (스마트폰): 높이 기준 스케일 + 영역별 가로 앵커(SELECT=0.50, READY 좌=0.25/우=0.75)
     * - aspect < 16:9 (태블릿·폴더블 4:3 등): 16:9 가로 고정(1.25x) + 세로 축소(aspect / (16/9))
     */
    fun scaleFrom20x9(aspectRatio: Float, anchorX: Float = 0.5f, anchorY: Float = 0.5f): NormalizedRoi {
        if (aspectRatio <= 0f) return this
        val ref16x9 = 16f / 9f
        val scaleX = if (aspectRatio >= ref16x9) {
            ((20f / 9f) / aspectRatio).coerceIn(0.70f, 1.35f)
        } else {
            (20f / 9f) / ref16x9
        }
        val scaleY = if (aspectRatio >= ref16x9) {
            1f
        } else {
            (aspectRatio / ref16x9).coerceIn(0.55f, 1f)
        }
        return NormalizedRoi(
            left = (anchorX + (left - anchorX) * scaleX).coerceIn(0f, 1f),
            top = (anchorY + (top - anchorY) * scaleY).coerceIn(0f, 1f),
            right = (anchorX + (right - anchorX) * scaleX).coerceIn(0f, 1f),
            bottom = (anchorY + (bottom - anchorY) * scaleY).coerceIn(0f, 1f),
        )
    }

    fun scaleVerticalForNarrow(aspectRatio: Float, anchorY: Float = 1f): NormalizedRoi {
        val ref16x9 = 16f / 9f
        if (aspectRatio <= 0f || aspectRatio >= ref16x9) return this
        val scaleY = (aspectRatio / ref16x9).coerceIn(0.55f, 1f)
        return NormalizedRoi(
            left = left,
            top = (anchorY + (top - anchorY) * scaleY).coerceIn(0f, 1f),
            right = right,
            bottom = (anchorY + (bottom - anchorY) * scaleY).coerceIn(0f, 1f),
        )
    }
}

data class OpponentSlotRoi(
    val icon: NormalizedRoi,
    val type1: NormalizedRoi,
    val type2: NormalizedRoi,
) {
    fun scaleFrom20x9(aspectRatio: Float, anchorX: Float = 0.5f, anchorY: Float = 0.5f): OpponentSlotRoi =
        OpponentSlotRoi(
            icon = icon.scaleFrom20x9(aspectRatio, anchorX, anchorY),
            type1 = type1.scaleFrom20x9(aspectRatio, anchorX, anchorY),
            type2 = type2.scaleFrom20x9(aspectRatio, anchorX, anchorY),
        )
}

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
                icon = NormalizedRoi(0.774f, yTop, 0.825f, yTop + 0.095f),
                type1 = NormalizedRoi(0.827f, 0.156f + i * 0.116f, 0.847f, 0.194f + i * 0.116f),
                type2 = NormalizedRoi(0.848f, 0.156f + i * 0.116f, 0.868f, 0.194f + i * 0.116f),
            )
        },
        readyOpponentSlotRois = List(6) { i ->
            val yTop = 0.178f + i * 0.116f
            OpponentSlotRoi(
                icon = NormalizedRoi(0.716f, yTop, 0.762f, yTop + 0.095f),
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

    val profile16x9: RoiProfile = forAspectRatio(16f / 9f, RoiProfileType.RATIO_16_9)

    fun forAspectRatio(aspectRatio: Float, type: RoiProfileType = RoiProfileType.AUTO): RoiProfile =
        profile20x9.copy(
            type = type,
            teamPreviewLeftParty = profile20x9.teamPreviewLeftParty.scaleFrom20x9(aspectRatio, 0.5f),
            teamPreviewRightParty = profile20x9.teamPreviewRightParty.scaleFrom20x9(aspectRatio, 0.5f),
            myPartyTextArea = profile20x9.myPartyTextArea.scaleFrom20x9(aspectRatio, 0.5f),
            myPartyIconSlots = profile20x9.myPartyIconSlots.map { it.scaleFrom20x9(aspectRatio, 0.5f) },
            readyMyPartySlotRois = profile20x9.readyMyPartySlotRois.map {
                it.scaleFrom20x9(aspectRatio, 0.25f)
            },
            opponentSlots = profile20x9.opponentSlots.map { it.scaleFrom20x9(aspectRatio, 0.5f) },
            opponentSlotRois = profile20x9.opponentSlotRois.map { it.scaleFrom20x9(aspectRatio, 0.5f) },
            readyOpponentSlotRois = profile20x9.readyOpponentSlotRois.map {
                it.scaleFrom20x9(aspectRatio, 0.75f)
            },
            resultLeftBanner = profile20x9.resultLeftBanner.scaleVerticalForNarrow(aspectRatio, anchorY = 1f),
            resultRightBanner = profile20x9.resultRightBanner.scaleVerticalForNarrow(aspectRatio, anchorY = 1f),
            myResultBadge = profile20x9.myResultBadge.scaleVerticalForNarrow(aspectRatio, anchorY = 1f),
            oppResultBadge = profile20x9.oppResultBadge.scaleVerticalForNarrow(aspectRatio, anchorY = 1f),
        )

    fun resolve(preferred: RoiProfileType, width: Int, height: Int): RoiProfile = when (preferred) {
        RoiProfileType.RATIO_16_9 -> profile16x9
        RoiProfileType.RATIO_19_5_9 -> forAspectRatio(19.5f / 9f, RoiProfileType.RATIO_19_5_9)
        RoiProfileType.RATIO_20_9 -> profile20x9
        RoiProfileType.RATIO_4_3 -> forAspectRatio(4f / 3f, RoiProfileType.RATIO_4_3)
        RoiProfileType.AUTO -> {
            val ratio = if (height > 0) width.toFloat() / height.toFloat() else 20f / 9f
            if (abs(ratio - 20f / 9f) < 0.02f) profile20x9 else forAspectRatio(ratio, RoiProfileType.AUTO)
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
