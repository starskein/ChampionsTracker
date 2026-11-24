package com.pokechampions.tracker.core.recognition

import android.graphics.Bitmap

/**
 * Android [Bitmap] 의존성 없이 JVM 테스트(ImageIO 등)에서도 동일하게 인식 알고리즘을
 * 검증하기 위한 경량 RGB 이미지 추상화.
 */
interface RgbImage {
    val width: Int
    val height: Int

    /** (x, y) 픽셀의 0x00RRGGBB 정수값 반환 */
    fun getRgb(x: Int, y: Int): Int
}

/**
 * [Bitmap.getPixels] 1회 일괄 복사로 픽셀 배열을 캐싱해 JNI 왕복 병목을 제거합니다.
 */
class BitmapRgbImage(bitmap: Bitmap) : RgbImage {
    override val width: Int = bitmap.width
    override val height: Int = bitmap.height
    private val pixels: IntArray = IntArray(width * height).also {
        bitmap.getPixels(it, 0, width, 0, 0, width, height)
    }

    override fun getRgb(x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return pixels[cy * width + cx] and RGB_MASK
    }

    private companion object {
        const val RGB_MASK = 0x00FFFFFF
    }
}

fun Bitmap.asRgbImage(): RgbImage = BitmapRgbImage(this)

internal fun rgbRed(rgb: Int): Int = (rgb shr 16) and 0xFF
internal fun rgbGreen(rgb: Int): Int = (rgb shr 8) and 0xFF
internal fun rgbBlue(rgb: Int): Int = rgb and 0xFF
internal fun rgbLuma(rgb: Int): Int = (rgbRed(rgb) * 299 + rgbGreen(rgb) * 587 + rgbBlue(rgb) * 114) / 1000
