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

class BitmapRgbImage(private val bitmap: Bitmap) : RgbImage {
    override val width: Int = bitmap.width
    override val height: Int = bitmap.height

    override fun getRgb(x: Int, y: Int): Int =
        bitmap.getPixel(x.coerceIn(0, width - 1), y.coerceIn(0, height - 1)) and RGB_MASK

    private companion object {
        const val RGB_MASK = 0x00FFFFFF
    }
}

fun Bitmap.asRgbImage(): RgbImage = BitmapRgbImage(this)

internal fun rgbRed(rgb: Int): Int = (rgb shr 16) and 0xFF
internal fun rgbGreen(rgb: Int): Int = (rgb shr 8) and 0xFF
internal fun rgbBlue(rgb: Int): Int = rgb and 0xFF
internal fun rgbLuma(rgb: Int): Int = (rgbRed(rgb) * 299 + rgbGreen(rgb) * 587 + rgbBlue(rgb) * 114) / 1000
