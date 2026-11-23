package com.pokechampions.tracker.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.pokechampions.tracker.core.database.entity.PokemonSpeciesEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SpeciesDao {

    @Query("SELECT * FROM pokemon_species ORDER BY speciesId ASC, formId ASC")
    fun observeAllSpecies(): Flow<List<PokemonSpeciesEntity>>

    @Query("SELECT * FROM pokemon_species WHERE inCurrentPool = 1 ORDER BY speciesId ASC, formId ASC")
    fun observeCurrentPoolSpecies(): Flow<List<PokemonSpeciesEntity>>

    @Query(
        """
        SELECT * FROM pokemon_species
        WHERE nameKo LIKE '%' || :query || '%'
           OR nameEn LIKE '%' || :query || '%'
           OR nameJa LIKE '%' || :query || '%'
        ORDER BY speciesId ASC, formId ASC
        """
    )
    fun searchSpecies(query: String): Flow<List<PokemonSpeciesEntity>>

    @Query("SELECT * FROM pokemon_species WHERE speciesId = :speciesId AND formId = :formId")
    suspend fun getSpecies(speciesId: Int, formId: Int = 0): PokemonSpeciesEntity?

    @Query(
        """
        SELECT * FROM pokemon_species
        WHERE (:onlyCurrentPool = 0 OR inCurrentPool = 1)
          AND (
            (type1 = :typeA AND (:typeB IS NULL AND type2 IS NULL OR type2 = :typeB))
            OR (:typeB IS NOT NULL AND type1 = :typeB AND type2 = :typeA)
          )
        """
    )
    suspend fun findByTypes(
        typeA: String,
        typeB: String?,
        onlyCurrentPool: Boolean = true,
    ): List<PokemonSpeciesEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(species: List<PokemonSpeciesEntity>)

    @Query("SELECT COUNT(*) FROM pokemon_species")
    suspend fun count(): Int
}
