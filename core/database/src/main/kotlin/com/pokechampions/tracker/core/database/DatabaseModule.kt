package com.pokechampions.tracker.core.database

import android.content.Context
import androidx.room.Room
import com.pokechampions.tracker.core.database.dao.MatchDao
import com.pokechampions.tracker.core.database.dao.SeasonDao
import com.pokechampions.tracker.core.database.dao.SpeciesDao
import com.pokechampions.tracker.core.database.dao.TeamDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun providePokeChampionsDatabase(
        @ApplicationContext context: Context,
    ): PokeChampionsDatabase = Room.databaseBuilder(
        context,
        PokeChampionsDatabase::class.java,
        PokeChampionsDatabase.DATABASE_NAME,
    ).build()

    @Provides
    fun provideMatchDao(db: PokeChampionsDatabase): MatchDao = db.matchDao()

    @Provides
    fun provideSpeciesDao(db: PokeChampionsDatabase): SpeciesDao = db.speciesDao()

    @Provides
    fun provideTeamDao(db: PokeChampionsDatabase): TeamDao = db.teamDao()

    @Provides
    fun provideSeasonDao(db: PokeChampionsDatabase): SeasonDao = db.seasonDao()
}
