package com.pokechampions.tracker.core.data.backup

import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.OpponentPokemon
import com.pokechampions.tracker.core.model.PickSide
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * 외부 라이브러리 의존성 없는 순수 Kotlin 전적 직렬화기.
 * - JSON: 전체 전적 백업/복원용
 * - CSV: 특정 파티 전적 내보내기용 (엑셀·스프레드시트 한글 호환 UTF-8 BOM 포함)
 */
object MatchBackupSerializer {

    private const val UTF8_BOM = "\uFEFF"
    private const val TEAM_CSV_HEADER = "일시,포맷,결과,내 파티,내 선출,상대 파티,상대 닉네임,메모"

    fun toTeamCsv(
        matches: List<Match>,
        teamName: String,
        speciesNameOf: (speciesId: Int, formId: Int) -> String,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            this.timeZone = timeZone
        }
        return buildString {
            append(UTF8_BOM)
            appendLine(TEAM_CSV_HEADER)
            matches.forEach { m ->
                val formatLabel = when (m.format) {
                    BattleFormat.SINGLE -> "싱글"
                    BattleFormat.DOUBLE -> "더블"
                }
                val resultLabel = when (m.result) {
                    BattleResult.WIN -> "승리"
                    BattleResult.LOSE -> "패배"
                    BattleResult.DRAW -> "무승부"
                    BattleResult.UNKNOWN -> "미확정"
                }
                val myPicksStr = m.picks
                    .filter { it.side == PickSide.MINE }
                    .sortedBy { it.order }
                    .joinToString(" → ") { speciesNameOf(it.speciesId, 0) }
                val opponentsStr = m.opponents
                    .sortedBy { it.slot }
                    .joinToString(" / ") { speciesNameOf(it.speciesId, it.formId) }

                append(dateFormat.format(Date(m.startedAt))).append(',')
                append(formatLabel).append(',')
                append(resultLabel).append(',')
                append(csvEscape(teamName)).append(',')
                append(csvEscape(myPicksStr)).append(',')
                append(csvEscape(opponentsStr)).append(',')
                append(csvEscape(m.opponentName.orEmpty())).append(',')
                appendLine(csvEscape(m.memo.orEmpty()))
            }
        }
    }

    fun toJson(matches: List<Match>): String = buildString {
        append("{\n  \"version\": 1,\n  \"matches\": [\n")
        matches.forEachIndexed { idx, m ->
            append("    {\n")
            append("      \"sessionUuid\": \"${jsonEscape(m.sessionUuid)}\",\n")
            append("      \"result\": \"${m.result.name}\",\n")
            append("      \"format\": \"${m.format.name}\",\n")
            append("      \"opponentName\": ${m.opponentName?.let { "\"${jsonEscape(it)}\"" } ?: "null"},\n")
            append("      \"startedAt\": ${m.startedAt},\n")
            append("      \"endedAt\": ${m.endedAt ?: "null"},\n")
            append("      \"recognitionConfidence\": ${m.recognitionConfidence},\n")
            append("      \"manuallyEdited\": ${m.manuallyEdited},\n")
            append("      \"memo\": ${m.memo?.let { "\"${jsonEscape(it)}\"" } ?: "null"},\n")
            append("      \"opponents\": [")
            m.opponents.forEachIndexed { oIdx, op ->
                append("{\"slot\":${op.slot},\"speciesId\":${op.speciesId},\"formId\":${op.formId}}")
                if (oIdx < m.opponents.lastIndex) append(',')
            }
            append("]\n    }")
            if (idx < matches.lastIndex) append(',')
            append('\n')
        }
        append("  ]\n}")
    }

    fun fromJson(json: String): List<Match> {
        val matchesBlock = Regex("\"matches\"\\s*:\\s*\\[(.*)]", RegexOption.DOT_MATCHES_ALL)
            .find(json)?.groupValues?.get(1) ?: return emptyList()
        val objectPattern = Regex("\\{([^{}]*(?:\\{[^{}]*}[^{}]*)*)}")
        return objectPattern.findAll(matchesBlock).mapNotNull { matchObj ->
            parseMatchObject(matchObj.value)
        }.toList()
    }

    private fun parseMatchObject(obj: String): Match? {
        val resultName = extractString(obj, "result") ?: return null
        val result = BattleResult.entries.firstOrNull { it.name == resultName } ?: BattleResult.UNKNOWN
        val formatName = extractString(obj, "format")
        val format = BattleFormat.entries.firstOrNull { it.name == formatName } ?: BattleFormat.SINGLE
        val startedAt = extractLong(obj, "startedAt") ?: return null
        val opponents = parseOpponents(obj)

        return Match(
            sessionUuid = extractString(obj, "sessionUuid") ?: UUID.randomUUID().toString(),
            result = result,
            format = format,
            opponentName = extractString(obj, "opponentName"),
            startedAt = startedAt,
            endedAt = extractLong(obj, "endedAt"),
            recognitionConfidence = extractFloat(obj, "recognitionConfidence") ?: 1.0f,
            manuallyEdited = extractBoolean(obj, "manuallyEdited") ?: false,
            memo = extractString(obj, "memo"),
            opponents = opponents,
        )
    }

    private fun parseOpponents(obj: String): List<OpponentPokemon> {
        val arrayContent = Regex("\"opponents\"\\s*:\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL)
            .find(obj)?.groupValues?.get(1) ?: return emptyList()
        val itemPattern = Regex("\\{[^}]*}")
        return itemPattern.findAll(arrayContent).mapNotNull { item ->
            val raw = item.value
            val slot = extractLong(raw, "slot")?.toInt() ?: return@mapNotNull null
            val speciesId = extractLong(raw, "speciesId")?.toInt() ?: return@mapNotNull null
            val formId = extractLong(raw, "formId")?.toInt() ?: 0
            OpponentPokemon(slot = slot, speciesId = speciesId, formId = formId)
        }.toList()
    }

    private fun extractString(obj: String, key: String): String? {
        val match = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").find(obj) ?: return null
        return jsonUnescape(match.groupValues[1])
    }

    private fun extractLong(obj: String, key: String): Long? =
        Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(obj)?.groupValues?.get(1)?.toLongOrNull()

    private fun extractFloat(obj: String, key: String): Float? =
        Regex("\"$key\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)").find(obj)?.groupValues?.get(1)?.toFloatOrNull()

    private fun extractBoolean(obj: String, key: String): Boolean? =
        Regex("\"$key\"\\s*:\\s*(true|false)").find(obj)?.groupValues?.get(1)?.toBooleanStrictOrNull()
}

private fun csvEscape(value: String): String {
    val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
    return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
}

private fun jsonEscape(value: String): String = value
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("\n", "\\n")
    .replace("\r", "\\r")

private fun jsonUnescape(value: String): String = value
    .replace("\\n", "\n")
    .replace("\\r", "\r")
    .replace("\\\"", "\"")
    .replace("\\\\", "\\")
