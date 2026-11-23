package com.pokechampions.tracker.core.database

import com.pokechampions.tracker.core.database.entity.PokemonSpeciesEntity

/**
 * `assets/databases/species_seed.csv`를 [PokemonSpeciesEntity] 리스트로 파싱합니다.
 * 순수 Kotlin 함수로 유지해 JVM 단위 테스트에서 바로 검증할 수 있습니다.
 */
object SpeciesSeedParser {

    private const val MIN_COLUMNS = 8
    private const val INDEX_IN_CURRENT_POOL = 8

    fun parse(csvContent: String): List<PokemonSpeciesEntity> =
        csvContent
            .lineSequence()
            .drop(1) // header
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split(",")
                if (parts.size < MIN_COLUMNS) return@mapNotNull null
                val speciesId = parts[0].toIntOrNull() ?: return@mapNotNull null
                val formId = parts[1].toIntOrNull() ?: 0
                val inCurrentPool = parts.getOrNull(INDEX_IN_CURRENT_POOL)
                    ?.let { it == "1" || it.equals("true", ignoreCase = true) }
                    ?: true
                PokemonSpeciesEntity(
                    speciesId = speciesId,
                    formId = formId,
                    nameKo = parts[2],
                    nameEn = parts[3],
                    nameJa = parts[4],
                    type1 = parts[5],
                    type2 = parts[6].ifBlank { null },
                    iconAsset = parts[7],
                    inCurrentPool = inCurrentPool,
                )
            }
            .toList()
}
