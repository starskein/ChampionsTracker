package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.MyTeam
import com.pokechampions.tracker.core.model.PokemonSpecies

/**
 * 팀 프리뷰 좌측 내 파티 텍스트 영역의 OCR 줄 목록에서
 * 지닌물건 텍스트를 걸러내고 내 파티 포켓몬(최대 6마리)을 식별합니다.
 */
object MyPartyDetector {

    const val FULL_PARTY_SIZE = 6
    const val MIN_MATCH_FOR_EXISTING_TEAM = 4
    private const val STRICT_NAME_CONFIDENCE = 0.78f

    fun extractPartyFromOcrLines(
        lines: List<String>,
        candidates: List<PokemonSpecies>,
        language: GameLanguage,
    ): List<PokemonSpecies> = lines
        .asSequence()
        .mapNotNull { FuzzyNameMatcher.match(it, candidates, language) }
        .filter { it.confidence >= STRICT_NAME_CONFIDENCE }
        .map { it.species }
        .distinctBy { it.speciesId to it.formId }
        .take(FULL_PARTY_SIZE)
        .toList()

    /**
     * 감지된 포켓몬 조합과 일치하는 기존 [MyTeam]을 찾습니다.
     * - 6마리 감지: 기존 파티와 6마리 전원 일치 시에만 동일 파티로 판정 (1마리라도 교체되면 새 파티 등록)
     * - 4~5마리 감지: 감지된 전원이 기존 파티에 포함되는 경우 일치 판정
     */
    fun findMatchingTeam(
        detected: List<PokemonSpecies>,
        existingTeams: List<MyTeam>,
    ): MyTeam? {
        if (detected.size < MIN_MATCH_FOR_EXISTING_TEAM) return null
        val detectedIds = detected.map { it.speciesId }.toSet()

        return existingTeams
            .map { team ->
                val teamIds = team.members.map { it.speciesId }.toSet()
                val overlap = detectedIds.intersect(teamIds).size
                team to overlap
            }
            .filter { (_, overlap) ->
                if (detectedIds.size >= FULL_PARTY_SIZE) {
                    overlap == FULL_PARTY_SIZE
                } else {
                    overlap == detectedIds.size
                }
            }
            .maxByOrNull { it.second }
            ?.first
    }

    fun buildAutoTeamName(members: List<PokemonSpecies>, language: GameLanguage): String {
        val lead = members.firstOrNull()?.localizedName(language) ?: "내 파티"
        val rest = (members.size - 1).coerceAtLeast(0)
        return if (rest > 0) "자동 감지 · $lead 외 $rest" else "자동 감지 · $lead"
    }
}
