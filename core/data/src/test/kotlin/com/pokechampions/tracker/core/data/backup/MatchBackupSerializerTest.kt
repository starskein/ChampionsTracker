package com.pokechampions.tracker.core.data.backup

import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.MatchPick
import com.pokechampions.tracker.core.model.OpponentPokemon
import com.pokechampions.tracker.core.model.PickSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class MatchBackupSerializerTest {

    private val sampleMatches = listOf(
        Match(
            id = 1,
            sessionUuid = "uuid-1",
            result = BattleResult.WIN,
            format = BattleFormat.SINGLE,
            opponentName = "アヒージョ",
            startedAt = 1_700_000_000_000L,
            endedAt = 1_700_000_180_000L,
            recognitionConfidence = 0.99f,
            manuallyEdited = false,
            memo = "선출 대짱이, 이어롭 주의",
            opponents = listOf(
                OpponentPokemon(slot = 0, speciesId = 428, formId = 0),
                OpponentPokemon(slot = 1, speciesId = 1000, formId = 0),
            ),
            picks = listOf(
                MatchPick(side = PickSide.MINE, speciesId = 149, order = 1),
                MatchPick(side = PickSide.MINE, speciesId = 260, order = 2),
            ),
        ),
        Match(
            id = 2,
            sessionUuid = "uuid-2",
            result = BattleResult.LOSE,
            format = BattleFormat.DOUBLE,
            opponentName = null,
            startedAt = 1_700_001_000_000L,
            endedAt = 1_700_001_200_000L,
            recognitionConfidence = 0.95f,
            manuallyEdited = true,
            memo = null,
        ),
    )

    @Test
    fun `json round-trip preserves matches, memo, and opponents`() {
        val json = MatchBackupSerializer.toJson(sampleMatches)
        val restored = MatchBackupSerializer.fromJson(json)

        assertEquals(2, restored.size)
        assertEquals("uuid-1", restored[0].sessionUuid)
        assertEquals(BattleResult.WIN, restored[0].result)
        assertEquals("アヒージョ", restored[0].opponentName)
        assertEquals("선출 대짱이, 이어롭 주의", restored[0].memo)
        assertEquals(2, restored[0].opponents.size)
        assertEquals(428, restored[0].opponents[0].speciesId)
        assertEquals(BattleFormat.DOUBLE, restored[1].format)
        assertEquals(BattleResult.LOSE, restored[1].result)
    }

    @Test
    fun `team csv export includes bom, localized names, picks, and escapes commas`() {
        val names = mapOf(
            (149 to 0) to "망나뇽",
            (260 to 0) to "대짱이",
            (428 to 0) to "이어롭",
            (1000 to 0) to "타부자고",
        )
        val csv = MatchBackupSerializer.toTeamCsv(
            matches = sampleMatches,
            teamName = "시즌1 메인파티",
            speciesNameOf = { speciesId, formId -> names[speciesId to formId] ?: "#$speciesId" },
            timeZone = TimeZone.getTimeZone("Asia/Seoul"),
        )
        assertTrue(csv.startsWith("\uFEFF"))
        val lines = csv.removePrefix("\uFEFF").trim().lines()
        assertEquals(3, lines.size)
        assertEquals("일시,포맷,결과,내 파티,내 선출,상대 파티,상대 닉네임,메모", lines[0])
        assertTrue(lines[1].contains(",싱글,승리,시즌1 메인파티,망나뇽 → 대짱이,이어롭 / 타부자고,アヒージョ,\"선출 대짱이, 이어롭 주의\""))
        assertTrue(lines[2].contains(",더블,패배,시즌1 메인파티,,,,"))
    }
}
