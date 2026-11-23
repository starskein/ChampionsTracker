package com.pokechampions.tracker.core.data.repository

import com.pokechampions.tracker.core.data.mapper.toDomain
import com.pokechampions.tracker.core.database.SpeciesSeeder
import com.pokechampions.tracker.core.database.dao.SpeciesDao
import com.pokechampions.tracker.core.datastore.UserPreferencesDataSource
import com.pokechampions.tracker.core.model.PokemonSpecies
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

interface SpeciesRepository {
    fun observeAllSpecies(): Flow<List<PokemonSpecies>>
    fun observeCurrentPoolSpecies(): Flow<List<PokemonSpecies>>
    fun searchSpecies(query: String): Flow<List<PokemonSpecies>>
    suspend fun getSpecies(speciesId: Int, formId: Int = 0): PokemonSpecies?
    suspend fun findByTypes(
        typeA: String,
        typeB: String?,
        onlyCurrentPool: Boolean = true,
    ): List<PokemonSpecies>
    suspend fun syncSeedIfNeeded()
}

@Singleton
class DefaultSpeciesRepository @Inject constructor(
    private val speciesDao: SpeciesDao,
    private val speciesSeeder: SpeciesSeeder,
    private val preferencesDataSource: UserPreferencesDataSource,
) : SpeciesRepository {

    override fun observeAllSpecies(): Flow<List<PokemonSpecies>> =
        speciesDao.observeAllSpecies().map { list -> list.map { it.toDomain() } }

    override fun observeCurrentPoolSpecies(): Flow<List<PokemonSpecies>> =
        speciesDao.observeCurrentPoolSpecies().map { list -> list.map { it.toDomain() } }

    override fun searchSpecies(query: String): Flow<List<PokemonSpecies>> =
        speciesDao.searchSpecies(query).map { list -> list.map { it.toDomain() } }

    override suspend fun getSpecies(speciesId: Int, formId: Int): PokemonSpecies? =
        speciesDao.getSpecies(speciesId, formId)?.toDomain()

    override suspend fun findByTypes(
        typeA: String,
        typeB: String?,
        onlyCurrentPool: Boolean,
    ): List<PokemonSpecies> =
        speciesDao.findByTypes(typeA, typeB, onlyCurrentPool).map { it.toDomain() }

    override suspend fun syncSeedIfNeeded() {
        val lastVersion = preferencesDataSource.speciesSeedVersion.first()
        val seededVersion = speciesSeeder.seedIfNeeded(lastVersion)
        if (seededVersion != null) {
            preferencesDataSource.setSpeciesSeedVersion(seededVersion)
        }
    }
}
