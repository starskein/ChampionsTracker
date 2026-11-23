package com.pokechampions.tracker.core.model

data class PokemonSpecies(
    val speciesId: Int,
    val formId: Int = 0,
    val nameKo: String,
    val nameEn: String,
    val nameJa: String,
    val type1: String,
    val type2: String? = null,
    val iconAsset: String = "",
    val inCurrentPool: Boolean = true,
) {
    fun localizedName(language: GameLanguage): String = when (language) {
        GameLanguage.KOREAN -> nameKo
        GameLanguage.ENGLISH -> nameEn
        GameLanguage.JAPANESE -> nameJa
    }
}
