package com.pokechampions.tracker.core.data.backup

import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.OpponentPokemon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `csv export escapes commas and includes header`() {
        val csv = MatchBackupSerializer.toCsv(sampleMatches)
        val lines = csv.trim().lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("sessionUuid,result,format"))
        assertTrue(lines[1].contains("\"선출 대짱이, 이어롭 주의\""))
        assertTrue(lines[1].contains("0:428:0;1:1000:0"))
    }
}
