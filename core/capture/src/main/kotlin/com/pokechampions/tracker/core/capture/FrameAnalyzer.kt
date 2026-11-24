package com.pokechampions.tracker.core.capture

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

/**
 * 경량 프레임 분석기:
 * - **검은 화면 판정** (`FLAG_SECURE` 여부 검증)
 * - **중복 프레임 판정** (정지 화면 스킵으로 CPU·저장 용량 절약)
 */
object FrameAnalyzer {

    const val SIGNATURE_WIDTH = 32
    const val SIGNATURE_HEIGHT = 18
    const val DARK_LUMA_THRESHOLD = 16
    const val BLACK_FRAME_RATIO = 0.95f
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

    fun difference(a: IntArray, b: IntArray): Float {
        require(a.size == b.size) { "signature size mismatch: ${a.size} != ${b.size}" }
        if (a.isEmpty()) return 0f
        var sum = 0L
        for (i in a.indices) sum += abs(a[i] - b[i])
        return sum.toFloat() / a.size
    }

    fun isDuplicate(previous: IntArray?, current: IntArray): Boolean =
        previous != null && difference(previous, current) < DUPLICATE_DIFF_THRESHOLD

    private fun luma(argb: Int): Int =
        (Color.red(argb) * 299 + Color.green(argb) * 587 + Color.blue(argb) * 114) / 1000
}
