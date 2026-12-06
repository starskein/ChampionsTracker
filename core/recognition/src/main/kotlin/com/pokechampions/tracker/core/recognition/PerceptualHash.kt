package com.pokechampions.tracker.core.recognition

/**
 * 64비트 dHash(Difference Hash) 계산기.
 * 포켓몬 아이콘 ROI의 그레이스케일 9×8 샘플에서 인접 픽셀 밝기 차이를 비트로 인코딩합니다.
 * 이로치(색상 차이)나 밝기 변화에 강인하며, 1,200종 대상 Top-K 선별을 1ms 미만으로 수행합니다.
 */
object PerceptualHash {

    private const val HASH_COLS = 9
    private const val HASH_ROWS = 8
    private const val TOTAL_BITS = 64

    fun computeDHash(image: RgbImage, rect: PixelRect): Long =
        computeDHash(image, rect) { _, _, _ -> false }

    fun computeDHash(
        image: RgbImage,
        rect: PixelRect,
        isBackground: (r: Int, g: Int, b: Int) -> Boolean,
    ): Long {
        if (rect.width <= 0 || rect.height <= 0) return 0L
        val grid = IntArray(HASH_ROWS * HASH_COLS)
        for (row in 0 until HASH_ROWS) {
            val y = rect.top + (rect.height * row) / HASH_ROWS
            for (col in 0 until HASH_COLS) {
                val x = rect.left + (rect.width * col) / HASH_COLS
                val rgb = image.getRgb(x, y)
                grid[row * HASH_COLS + col] = if (isBackground(rgbRed(rgb), rgbGreen(rgb), rgbBlue(rgb))) {
                    0
                } else {
                    rgbLuma(rgb)
                }
            }
        }
        var hash = 0L
        var bitIndex = 0
        for (row in 0 until HASH_ROWS) {
            for (col in 0 until HASH_COLS - 1) {
                val left = grid[row * HASH_COLS + col]
                val right = grid[row * HASH_COLS + col + 1]
                if (left > right) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun similarity(a: Long, b: Long): Float = 1f - (hammingDistance(a, b).toFloat() / TOTAL_BITS)
}
