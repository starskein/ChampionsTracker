package com.pokechampions.tracker.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameAnalyzerTest {

    private val size = FrameAnalyzer.SIGNATURE_WIDTH * FrameAnalyzer.SIGNATURE_HEIGHT

    @Test
    fun `fully black frame is detected as black`() {
        val analysis = FrameAnalyzer.analyzeLuma(IntArray(size) { 0 })
        assertEquals(1f, analysis.darkRatio)
        assertTrue(analysis.isBlack)
    }

    @Test
    fun `black frame with small overlay bubble is still black`() {
        // FLAG_SECURE 화면 위에 우리 앱 버블(약 3%)만 밝게 찍힌 상황
        val bubbleCells = (size * 0.03f).toInt()
        val luma = IntArray(size) { if (it < bubbleCells) 230 else 0 }
        assertTrue(FrameAnalyzer.analyzeLuma(luma).isBlack)
    }

    @Test
    fun `dark but visible game scene is not black`() {
        // 어두운 배경이라도 UI 요소가 화면의 10% 이상이면 정상 캡처로 판단
        val brightCells = (size * 0.10f).toInt()
        val luma = IntArray(size) { if (it < brightCells) 180 else 8 }
        assertFalse(FrameAnalyzer.analyzeLuma(luma).isBlack)
    }

    @Test
    fun `identical signatures are duplicates`() {
        val sig = IntArray(size) { it % 256 }
        assertTrue(FrameAnalyzer.isDuplicate(sig, sig.copyOf()))
    }

    @Test
    fun `first frame is never a duplicate`() {
        assertFalse(FrameAnalyzer.isDuplicate(null, IntArray(size)))
    }

    @Test
    fun `scene change is not a duplicate`() {
        val before = IntArray(size) { 40 }
        val after = IntArray(size) { 120 }
        assertEquals(80f, FrameAnalyzer.difference(before, after))
        assertFalse(FrameAnalyzer.isDuplicate(before, after))
    }

    @Test
    fun `minor noise below threshold is a duplicate`() {
        val before = IntArray(size) { 100 }
        val after = IntArray(size) { if (it % 2 == 0) 102 else 100 } // 평균 차이 1.0
        assertTrue(FrameAnalyzer.isDuplicate(before, after))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `mismatched signature sizes are rejected`() {
        FrameAnalyzer.difference(IntArray(4), IntArray(5))
    }
}
