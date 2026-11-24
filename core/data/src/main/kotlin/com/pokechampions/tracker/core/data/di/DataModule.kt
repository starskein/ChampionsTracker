package com.pokechampions.tracker.core.data.di

import com.pokechampions.tracker.core.data.repository.DefaultMatchRepository
import com.pokechampions.tracker.core.data.repository.DefaultSpeciesRepository
import com.pokechampions.tracker.core.data.repository.DefaultTeamRepository
import com.pokechampions.tracker.core.data.repository.DefaultUserPreferencesRepository
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.data.repository.TeamRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    abstract fun bindMatchRepository(impl: DefaultMatchRepository): MatchRepository

    @Binds
    abstract fun bindSpeciesRepository(impl: DefaultSpeciesRepository): SpeciesRepository

    @Binds
    abstract fun bindTeamRepository(impl: DefaultTeamRepository): TeamRepository

    @Binds
    abstract fun bindUserPreferencesRepository(
        impl: DefaultUserPreferencesRepository,
    ): UserPreferencesRepository
}
