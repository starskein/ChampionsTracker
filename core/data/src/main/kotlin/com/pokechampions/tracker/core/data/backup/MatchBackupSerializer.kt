package com.pokechampions.tracker.core.data.backup

import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.OpponentPokemon
import java.util.UUID

/**
 * 외부 라이브러리 의존성 없는 순수 Kotlin CSV/JSON 전적 백업 직렬화기.
 * JVM 단위 테스트와 Android 런타임 모두에서 동일하게 동작합니다.
 */
object MatchBackupSerializer {

    private const val CSV_HEADER =
        "sessionUuid,result,format,opponentName,startedAt,endedAt,confidence,manuallyEdited,memo,opponents"

    fun toCsv(matches: List<Match>): String = buildString {
        appendLine(CSV_HEADER)
        matches.forEach { m ->
            val opponentsStr = m.opponents.joinToString(";") { "${it.slot}:${it.speciesId}:${it.formId}" }
            append(csvEscape(m.sessionUuid)).append(',')
            append(m.result.name).append(',')
            append(m.format.name).append(',')
            append(csvEscape(m.opponentName.orEmpty())).append(',')
            append(m.startedAt).append(',')
            append(m.endedAt ?: "").append(',')
            append(m.recognitionConfidence).append(',')
            append(m.manuallyEdited).append(',')
            append(csvEscape(m.memo.orEmpty())).append(',')
            appendLine(csvEscape(opponentsStr))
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
