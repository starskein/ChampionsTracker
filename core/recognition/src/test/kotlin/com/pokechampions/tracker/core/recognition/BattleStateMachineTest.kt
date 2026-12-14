package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.MatchPick
import com.pokechampions.tracker.core.model.OpponentPokemon
import com.pokechampions.tracker.core.model.PickSide
import com.pokechampions.tracker.core.model.PokemonSpecies
import com.pokechampions.tracker.core.model.ScreenState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleStateMachineTest {

    @Test
    fun `debounces noisy single-frame classification`() {
        val sm = BattleStateMachine(StateMachineConfig(requiredConsecutiveFrames = 3))
        assertEquals(ScreenState.IDLE, sm.onFrame(ScreenState.TEAM_PREVIEW, 1_000L).currentState)
        assertEquals(ScreenState.IDLE, sm.onFrame(ScreenState.TEAM_PREVIEW, 2_000L).currentState)
        assertEquals(ScreenState.TEAM_PREVIEW, sm.onFrame(ScreenState.TEAM_PREVIEW, 3_000L).currentState)
    }

    @Test
    fun `prevents duplicate match save during cooldown`() {
        val sm = BattleStateMachine(
            StateMachineConfig(requiredConsecutiveFrames = 2, minResultVotes = 2, resultCooldownMs = 10_000L)
        )
        val win = ResultPrediction(BattleResult.WIN, 0.95f)
        sm.onFrame(ScreenState.RESULT, 1_000L, win)
        val first = sm.onFrame(ScreenState.RESULT, 2_000L, win)
        // Enter RESULT on 2nd frame (1 vote), commit on 3rd frame (2nd vote)
        val committed = first.completedMatch ?: sm.onFrame(ScreenState.RESULT, 3_000L, win).completedMatch
        assertNotNull(committed)
        assertEquals(BattleResult.WIN, committed?.result)

        // Immediately sending more RESULT frames within cooldown must not trigger a second save
        assertNull(sm.onFrame(ScreenState.RESULT, 4_000L, win).completedMatch)
        assertNull(sm.onFrame(ScreenState.RESULT, 5_000L, win).completedMatch)
        assertNull(sm.onFrame(ScreenState.RESULT, 6_000L, win).completedMatch)
    }

    @Test
    fun `rejects RESULT entry with UNKNOWN prediction and exits false RESULT back to BATTLE`() {
        val sm = BattleStateMachine(
            StateMachineConfig(requiredConsecutiveFrames = 2, minResultVotes = 3, resultExitFrames = 2)
        )
        // Enter BATTLE
        sm.onFrame(ScreenState.BATTLE, 1_000L)
        assertEquals(ScreenState.BATTLE, sm.onFrame(ScreenState.BATTLE, 2_000L).currentState)

        // RESULT with UNKNOWN prediction must not enter RESULT
        val unknown = ResultPrediction(BattleResult.UNKNOWN, 0f)
        sm.onFrame(ScreenState.RESULT, 3_000L, unknown)
        assertEquals(ScreenState.BATTLE, sm.onFrame(ScreenState.RESULT, 4_000L, unknown).currentState)

        // Even if RESULT is entered with fewer than minResultVotes, consecutive non-RESULT frames recover to BATTLE
        val singleWin = ResultPrediction(BattleResult.WIN, 0.8f)
        sm.onFrame(ScreenState.RESULT, 5_000L, singleWin)
        assertEquals(ScreenState.RESULT, sm.onFrame(ScreenState.RESULT, 6_000L, singleWin).currentState)
        sm.onFrame(ScreenState.BATTLE, 7_000L)
        assertEquals(ScreenState.BATTLE, sm.onFrame(ScreenState.BATTLE, 8_000L).currentState)
    }

    @Test
    fun `commits LOSE immediately on 2nd consecutive confirmed RESULT frame even at slow FPS`() {
        val sm = BattleStateMachine()
        // Enter BATTLE
        repeat(3) { i -> sm.onFrame(ScreenState.BATTLE, (i + 1) * 1_000L) }
        assertEquals(ScreenState.BATTLE, sm.currentState)

        // 2 consecutive LOSE(99%) frames (1.75s apart, matching real log) must commit on 2nd frame
        val lose = ResultPrediction(BattleResult.LOSE, 0.99f)
        assertNull(sm.onFrame(ScreenState.RESULT, 10_000L, lose).completedMatch)
        val second = sm.onFrame(ScreenState.RESULT, 11_750L, lose)
        assertNotNull("Expected immediate commit on 2nd confirmed RESULT frame", second.completedMatch)
        assertEquals(BattleResult.LOSE, second.completedMatch?.result)
        assertEquals(ScreenState.IDLE, second.currentState)
    }

    @Test
    fun `resets match session when transitioning from BATTLE to new TEAM_PREVIEW`() {
        val sm = BattleStateMachine(StateMachineConfig(requiredConsecutiveFrames = 2, minResultVotes = 2))
        sm.onFrame(ScreenState.BATTLE, 1_000L)
        sm.onFrame(ScreenState.BATTLE, 2_000L)
        assertEquals(ScreenState.BATTLE, sm.currentState)

        // Starting a new match from false BATTLE must transition cleanly to TEAM_PREVIEW
        sm.onFrame(ScreenState.TEAM_PREVIEW, 3_000L)
        assertEquals(ScreenState.TEAM_PREVIEW, sm.onFrame(ScreenState.TEAM_PREVIEW, 4_000L).currentState)
    }

    @Test
    fun `ignores false TEAM_PREVIEW frames during active BATTLE and preserves opponents and picks`() {
        val sm = BattleStateMachine()
        // 1) Normal TEAM_PREVIEW: record 6 opponents and 3 picks
        repeat(3) { i -> sm.onFrame(ScreenState.TEAM_PREVIEW, (i + 1) * 1_000L) }
        assertEquals(ScreenState.TEAM_PREVIEW, sm.currentState)

        val realOpponents = listOf(448, 380, 908, 130, 902, 479).mapIndexed { slot, sid ->
            OpponentPokemon(slot = slot, speciesId = sid, formId = 0, confidence = 0.78f)
        }
        val realPicks = listOf(812, 768, 730).mapIndexed { idx, sid ->
            MatchPick(side = PickSide.MINE, speciesId = sid, order = idx + 1)
        }
        assertTrue(sm.recordOpponentParty(realOpponents))
        sm.recordMyPicks(realPicks)

        // 2) Enter BATTLE
        sm.onFrame(ScreenState.BATTLE, 10_000L)
        assertEquals(ScreenState.BATTLE, sm.onFrame(ScreenState.BATTLE, 10_500L).currentState)

        // 3) Mid-battle switch/status screen misclassified as TEAM_PREVIEW even 25s after last BATTLE frame
        sm.onFrame(ScreenState.BATTLE, 60_000L)
        sm.onFrame(ScreenState.IDLE, 75_000L)
        assertEquals(ScreenState.BATTLE, sm.onFrame(ScreenState.TEAM_PREVIEW, 85_000L).currentState)
        assertEquals(ScreenState.BATTLE, sm.onFrame(ScreenState.TEAM_PREVIEW, 85_500L).currentState)
        assertEquals(ScreenState.BATTLE, sm.onFrame(ScreenState.TEAM_PREVIEW, 86_000L).currentState)
        assertEquals(ScreenState.BATTLE, sm.onFrame(ScreenState.TEAM_PREVIEW, 86_500L).currentState)

        // 4) Match ends with LOSE: original 6 opponents and 3 picks must be preserved intact
        val lose = ResultPrediction(BattleResult.LOSE, 0.99f)
        assertNull(sm.onFrame(ScreenState.RESULT, 110_000L, lose).completedMatch)
        val completed = sm.onFrame(ScreenState.RESULT, 110_500L, lose).completedMatch
        assertNotNull(completed)
        assertEquals(BattleResult.LOSE, completed?.result)
        assertEquals(listOf(448, 380, 908, 130, 902, 479), completed?.opponents?.map { it.speciesId })
        assertEquals(listOf(812, 768, 730), completed?.picks?.map { it.speciesId })
    }

    @Test
    fun `parses WIN and LOSE keywords and rejects ambiguous text`() {
        assertEquals(BattleResult.WIN, ResultTextParser.parse("WIN")?.result)
        assertEquals(BattleResult.LOSE, ResultTextParser.parse("LOSE")?.result)
        assertNull(ResultTextParser.parse("WIN LOSE"))
    }

    @Test
    fun `fuzzy matcher corrects minor OCR typo and prefers current pool`() {
        val candidates = listOf(
            PokemonSpecies(428, 0, "이어롭", "Lopunny", "ミミロップ", "NORMAL", null, "", inCurrentPool = true),
            PokemonSpecies(260, 0, "대짱이", "Swampert", "ラグラージ", "WATER", "GROUND", "", inCurrentPool = true),
        )
        val matched = FuzzyNameMatcher.match("이어름", candidates, GameLanguage.KOREAN)
        assertNotNull(matched)
        assertEquals(428, matched?.species?.speciesId)
        assertTrue((matched?.confidence ?: 0f) >= 0.65f)
    }

    @Test
    fun `perceptual hash similarity is 1 for identical images and low for inverted images`() {
        val gradient = object : RgbImage {
            override val width = 18
            override val height = 16
            override fun getRgb(x: Int, y: Int): Int {
                val v = (x * 14).coerceIn(0, 255)
                return (v shl 16) or (v shl 8) or v
            }
        }
        val inverted = object : RgbImage {
            override val width = 18
            override val height = 16
            override fun getRgb(x: Int, y: Int): Int {
                val v = (255 - x * 14).coerceIn(0, 255)
                return (v shl 16) or (v shl 8) or v
            }
        }
        val rect = PixelRect(0, 0, 18, 16)
        val h1 = PerceptualHash.computeDHash(gradient, rect)
        val h2 = PerceptualHash.computeDHash(inverted, rect)
        assertEquals(1f, PerceptualHash.similarity(h1, h1))
        assertTrue(PerceptualHash.similarity(h1, h2) < 0.2f)
    }

    @Test
    fun `single rogue high-confidence transition frame does not overwrite confirmed opponent party`() {
        val sm = BattleStateMachine()
        val realParty = listOf(700, 500, 812, 983, 381, 94).mapIndexed { idx, id ->
            OpponentPokemon(slot = idx, speciesId = id, formId = 0, confidence = 0.80f)
        }
        val rogueWhiteFlashParty = listOf(925, 745, 676, 351, 335, 934).mapIndexed { idx, id ->
            OpponentPokemon(slot = idx, speciesId = id, formId = 0, confidence = 0.94f)
        }

        // 정상 파티가 2프레임 이상 관측되어 확정됨
        assertTrue(sm.recordOpponentParty(realParty))
        sm.recordOpponentParty(realParty.map { it.copy(confidence = 0.81f) })

        // 전환/화이트 플래시 단일 프레임에서 완전히 다른 6마리가 더 높은 점수로 들어와도 덮어쓰지 않아야 함
        assertEquals(false, sm.recordOpponentParty(rogueWhiteFlashParty))
    }

    @Test
    fun `slot majority voting prevents single laser-glitched frame from flipping one slot`() {
        val sm = BattleStateMachine()
        val cleanParty = listOf(381, 38, 903, 485, 768, 149).mapIndexed { idx, id ->
            OpponentPokemon(slot = idx, speciesId = id, formId = 0, confidence = 0.78f)
        }
        val laserGlitchedParty = listOf(381, 38, 849, 485, 768, 149).mapIndexed { idx, id ->
            OpponentPokemon(slot = idx, speciesId = id, formId = 0, confidence = 0.85f)
        }

        // 정상 프레임 3회 (슬롯 2 = 포푸니크 903)
        repeat(3) { sm.recordOpponentParty(cleanParty) }
        // 레이저 스침 1회 (슬롯 2 = 스트린더 849, 평균 신뢰도는 더 높음)
        sm.recordOpponentParty(laserGlitchedParty)

        // 매치 커밋 시 다수결(3표 vs 1표)로 포푸니크(903)가 유지되어야 함
        val win = ResultPrediction(BattleResult.WIN, 0.99f)
        sm.onFrame(ScreenState.RESULT, 1_000L, win)
        sm.onFrame(ScreenState.RESULT, 1_500L, win)
        val done = sm.onFrame(ScreenState.RESULT, 2_000L, win)
        assertNotNull(done.completedMatch)
        assertEquals(903, done.completedMatch?.opponents?.get(2)?.speciesId)
    }
}
