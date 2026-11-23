package com.pokechampions.tracker.capture

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

/**
 * Phase 0 PoC용 경량 프레임 분석기.
 *
 * 프레임을 [SIGNATURE_WIDTH]x[SIGNATURE_HEIGHT] 휘도(luma) 격자로 축소해
 * - **검은 화면 판정**: 게임이 `FLAG_SECURE`를 적용하면 캡처 결과가 검게 나옴 (README 6.2)
 * - **중복 프레임 판정**: 화면 변화가 없으면 저장을 건너뛰어 샘플 수집 용량을 절약
 * 두 가지를 수행합니다.
 *
 * 판정 로직은 [analyzeLuma] / [difference]에 순수 함수로 분리해 JVM 단위 테스트가 가능합니다.
 */
object FrameAnalyzer {

    const val SIGNATURE_WIDTH = 32
    const val SIGNATURE_HEIGHT = 18

    /** 이 값 미만의 휘도(0~255)는 '어두운 칸'으로 간주 */
    const val DARK_LUMA_THRESHOLD = 16

    /**
     * 어두운 칸 비율이 이 값 이상이면 검은 화면으로 판정.
     * 100%가 아닌 이유: 우리 앱의 플로팅 버블은 보안 창과 별개라 검은 화면 위에도 그대로 찍히기 때문.
     */
    const val BLACK_FRAME_RATIO = 0.95f

    /** 이전 저장 프레임과의 평균 휘도 차이가 이 값 미만이면 중복으로 간주 */
    const val DUPLICATE_DIFF_THRESHOLD = 3f

    data class Analysis(val signature: IntArray, val darkRatio: Float) {
        val isBlack: Boolean get() = darkRatio >= BLACK_FRAME_RATIO

        override fun equals(other: Any?): Boolean =
            other is Analysis && darkRatio == other.darkRatio && signature.contentEquals(other.signature)

        override fun hashCode(): Int = 31 * signature.contentHashCode() + darkRatio.hashCode()
    }

    fun analyze(frame: Bitmap): Analysis {
        val small = Bitmap.createScaledBitmap(frame, SIGNATURE_WIDTH, SIGNATURE_HEIGHT, true)
        val pixels = IntArray(SIGNATURE_WIDTH * SIGNATURE_HEIGHT)
        small.getPixels(pixels, 0, SIGNATURE_WIDTH, 0, 0, SIGNATURE_WIDTH, SIGNATURE_HEIGHT)
        if (small !== frame) small.recycle()
        return analyzeLuma(IntArray(pixels.size) { luma(pixels[it]) })
    }

    fun analyzeLuma(luma: IntArray): Analysis {
        require(luma.isNotEmpty()) { "luma must not be empty" }
        val darkCount = luma.count { it < DARK_LUMA_THRESHOLD }
        return Analysis(luma, darkCount.toFloat() / luma.size)
    }

    /** 두 휘도 시그니처의 평균 절대 차이 (0~255) */
    fun difference(a: IntArray, b: IntArray): Float {
        require(a.size == b.size) { "signature size mismatch: ${a.size} != ${b.size}" }
        if (a.isEmpty()) return 0f
        var sum = 0L
        for (i in a.indices) sum += abs(a[i] - b[i])
        return sum.toFloat() / a.size
    }

    fun isDuplicate(previous: IntArray?, current: IntArray): Boolean =
        previous != null && difference(previous, current) < DUPLICATE_DIFF_THRESHOLD

    /** ITU-R BT.601 근사 휘도 */
    private fun luma(argb: Int): Int =
        (Color.red(argb) * 299 + Color.green(argb) * 587 + Color.blue(argb) * 114) / 1000
}
