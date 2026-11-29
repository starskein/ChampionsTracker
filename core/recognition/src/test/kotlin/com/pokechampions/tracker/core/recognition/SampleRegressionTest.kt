package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.ScreenState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 0 실기기 샘플 이미지(samples/, Galaxy S21+ 2400×1080) 기반 JVM 회귀 테스트 세트.
 */
class SampleRegressionTest {

    private class ArrayRgbImage(
        override val width: Int,
        override val height: Int,
        private val pixels: IntArray,
    ) : RgbImage {
        override fun getRgb(x: Int, y: Int): Int {
            val cx = x.coerceIn(0, width - 1)
            val cy = y.coerceIn(0, height - 1)
            return pixels[cy * width + cx] and 0x00FFFFFF
        }
    }

    private val samplesRoot = File("../../samples")

    private fun readPng(file: File): RgbImage {
        assertTrue("Sample not found: ${file.absolutePath}", file.exists())
        val imageIo = Class.forName("javax.imageio.ImageIO")
        val buffered = imageIo.getMethod("read", File::class.java).invoke(null, file)
        assertNotNull("Failed to decode PNG: ${file.name}", buffered)
        val cls = buffered!!.javaClass
        val w = cls.getMethod("getWidth").invoke(buffered) as Int
        val h = cls.getMethod("getHeight").invoke(buffered) as Int
        val pixels = IntArray(w * h)
        val intType = Int::class.javaPrimitiveType
        cls.getMethod(
            "getRGB",
            intType,
            intType,
            intType,
            intType,
            IntArray::class.java,
            intType,
            intType,
        ).invoke(buffered, 0, 0, w, h, pixels, 0, w)
        return ArrayRgbImage(w, h, pixels)
    }

    private fun loadSample(relativePath: String): RgbImage = readPng(File(samplesRoot, relativePath))

    @Test
    fun `classifies all team-preview samples with 100 percent accuracy`() {
        val dir = File(samplesRoot, "team-preview")
        val pngs = dir.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected team-preview samples", pngs.isNotEmpty())

        pngs.forEach { file ->
            val result = ScreenClassifier.classify(readPng(file), RoiProfileType.AUTO)
            assertEquals("Failed on ${file.name}", ScreenState.TEAM_PREVIEW, result.state)
        }
    }

    @Test
    fun `classifies all result samples as RESULT and WIN or LOSE`() {
        val dir = File(samplesRoot, "result")
        val files = dir.listFiles { f -> f.extension in setOf("png", "jpg") }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected result samples", files.isNotEmpty())

        files.forEach { file ->
            val rgb = readPng(file)
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val resLeft = ScreenClassifier.measureColorRatios(rgb, profile.resultLeftBanner.toPixelRect(bounds))
            val resRight = ScreenClassifier.measureColorRatios(rgb, profile.resultRightBanner.toPixelRect(bounds))
            val divider = ScreenClassifier.measureCenterDividerRatio(rgb, bounds)
            val classified = ScreenClassifier.classify(rgb, RoiProfileType.AUTO)
            assertEquals(
                "Failed screen classification on ${file.name} (left=$resLeft right=$resRight divider=$divider)",
                ScreenState.RESULT,
                classified.state,
            )

            val expectedResult = if (file.name.contains("패배")) BattleResult.LOSE else BattleResult.WIN
            val badgeRatios = ScreenClassifier.measureColorRatios(rgb, profile.myResultBadge.toPixelRect(bounds))
            val visual = ResultVisualClassifier.classifySymmetric(
                rgb,
                profile.myResultBadge.toPixelRect(bounds),
                profile.oppResultBadge.toPixelRect(bounds),
            )
            assertEquals(
                "Failed $expectedResult visual check on ${file.name} (badgeRatios=$badgeRatios)",
                expectedResult,
                visual.result,
            )
        }
    }

    @Test
    fun `battle samples never false-positive as RESULT or TEAM_PREVIEW`() {
        val dir = File(samplesRoot, "battle")
        val pngs = dir.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected battle samples", pngs.isNotEmpty())

        var detectedBattleCount = 0
        pngs.forEach { file ->
            val classified = ScreenClassifier.classify(readPng(file), RoiProfileType.AUTO)
            assertTrue(
                "Unexpected ${classified.state} on battle sample ${file.name}",
                classified.state == ScreenState.BATTLE || classified.state == ScreenState.IDLE,
            )
            if (classified.state == ScreenState.BATTLE) detectedBattleCount++
        }
        assertTrue("Expected at least one command HUD frame classified as BATTLE", detectedBattleCount >= 2)
    }

    @Test
    fun `end-to-end sample sequence commits exactly one WIN match`() {
        val stateMachine = BattleStateMachine(
            StateMachineConfig(requiredConsecutiveFrames = 2, minResultVotes = 2)
        )
        val sequence = listOf(
            "team-preview/매칭완료_준비단계_1.png",
            "team-preview/매칭완료_준비단계_2.png",
            "team-preview/매칭완료_준비완료_1.png",
            "battle/배틀_1.png",
            "battle/배틀_4.png",
            "battle/배틀_3.png", // 컷신 (IDLE) — BATTLE 상태 유지되어야 함
            "result/매치 승리_1.png",
            "result/매치 승리_2.png",
            "result/매치 승리_2.png",
        )

        var timestamp = 1_000L
        val committed = mutableListOf<MatchCompletedEvent>()
        sequence.forEach { path ->
            val rgb = loadSample(path)
            val classified = ScreenClassifier.classify(rgb)
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val pred = if (classified.state == ScreenState.RESULT) {
                ResultVisualClassifier.classify(rgb, profile.myResultBadge.toPixelRect(bounds))
            } else {
                null
            }
            val update = stateMachine.onFrame(classified.state, timestamp, pred)
            update.completedMatch?.let { committed.add(it) }
            timestamp += 1_000L
        }

        assertEquals(1, committed.size)
        val match = committed.single()
        assertNotNull(match.sessionUuid)
        assertEquals(BattleResult.WIN, match.result)
    }

    @Test
    fun `classifies VS intro screen as BATTLE and entrance cutscene as IDLE`() {
        val vsRgb = loadSample("battle/배틀_시작_VS.jpg")
        val vsClassified = ScreenClassifier.classify(vsRgb, RoiProfileType.AUTO)
        assertEquals("Expected VS intro screen to be BATTLE", ScreenState.BATTLE, vsClassified.state)

        val cutsceneRgb = loadSample("other/배틀_입장_연출.jpg")
        val cutsceneClassified = ScreenClassifier.classify(cutsceneRgb, RoiProfileType.AUTO)
        assertEquals("Expected entrance cutscene to be IDLE", ScreenState.IDLE, cutsceneClassified.state)

        // TEAM_PREVIEW → IDLE(컷신) → VS(BATTLE 2프레임) → IDLE(입장 연출) 시 즉시 BATTLE 진입 및 유지
        val sm = BattleStateMachine()
        repeat(3) { i -> sm.onFrame(ScreenState.TEAM_PREVIEW, (i + 1) * 250L) }
        assertEquals(ScreenState.TEAM_PREVIEW, sm.currentState)
        sm.onFrame(ScreenState.IDLE, 1_000L)
        sm.onFrame(vsClassified.state, 1_250L)
        sm.onFrame(vsClassified.state, 1_500L)
        assertEquals("Should transition TEAM_PREVIEW -> BATTLE on VS screen", ScreenState.BATTLE, sm.currentState)
        sm.onFrame(cutsceneClassified.state, 2_500L)
        assertEquals("Should stay BATTLE during entrance cutscene", ScreenState.BATTLE, sm.currentState)
    }
}
