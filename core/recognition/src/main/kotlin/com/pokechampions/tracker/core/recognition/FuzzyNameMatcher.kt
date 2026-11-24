package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.PokemonSpecies
import kotlin.math.max
import kotlin.math.min

data class NameMatchResult(
    val species: PokemonSpecies,
    val confidence: Float,
)

/**
 * Levenshtein 거리 기반 다국어(ko/en/ja) 포켓몬 이름 퍼지 매처.
 * 배틀 커맨드 화면 우상단의 상대 포켓몬 이름 OCR 결과를 오타 보정해 매칭합니다.
 */
object FuzzyNameMatcher {

    private const val MIN_ACCEPTABLE_CONFIDENCE = 0.65f
    private const val CURRENT_POOL_BONUS = 0.05f

    fun match(
        rawOcrText: String,
        candidates: List<PokemonSpecies>,
        language: GameLanguage,
    ): NameMatchResult? {
        val cleaned = normalize(rawOcrText)
        if (cleaned.isEmpty() || candidates.isEmpty()) return null

        var bestSpecies: PokemonSpecies? = null
        var bestScore = 0f

        for (species in candidates) {
            val target = normalize(species.localizedName(language))
            if (target.isEmpty()) continue
            val baseSim = similarity(cleaned, target)
            val score = (baseSim + if (species.inCurrentPool) CURRENT_POOL_BONUS else 0f).coerceAtMost(1f)
            if (score > bestScore) {
                bestScore = score
                bestSpecies = species
            }
        }

        val winner = bestSpecies ?: return null
        return if (bestScore >= MIN_ACCEPTABLE_CONFIDENCE) NameMatchResult(winner, bestScore) else null
    }

    fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    private fun similarity(a: String, b: String): Float {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1f
        return 1f - (levenshteinDistance(a, b).toFloat() / maxLen)
    }

    /** 한글/영문/일본어 문자와 숫자만 남기고 공백·문장부호·성별 기호(♂/♀) 등을 모두 제거 */
    private fun normalize(text: String): String =
        text.trim()
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}]+"), "")
}
