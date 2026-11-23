package com.pokechampions.tracker.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.pokechampions.tracker.core.database.dao.MatchDao
import com.pokechampions.tracker.core.database.dao.SeasonDao
import com.pokechampions.tracker.core.database.dao.SpeciesDao
import com.pokechampions.tracker.core.database.dao.TeamDao
import com.pokechampions.tracker.core.database.entity.MatchEntity
import com.pokechampions.tracker.core.database.entity.MatchPickEntity
import com.pokechampions.tracker.core.database.entity.MyTeamEntity
import com.pokechampions.tracker.core.database.entity.MyTeamMemberEntity
import com.pokechampions.tracker.core.database.entity.OpponentPokemonEntity
import com.pokechampions.tracker.core.database.entity.PokemonSpeciesEntity
import com.pokechampions.tracker.core.database.entity.SeasonEntity

@Database(
    entities = [
        SeasonEntity::class,
        MyTeamEntity::class,
        MyTeamMemberEntity::class,
        MatchEntity::class,
        OpponentPokemonEntity::class,
        MatchPickEntity::class,
        PokemonSpeciesEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class PokeChampionsDatabase : RoomDatabase() {

    abstract fun matchDao(): MatchDao
    abstract fun speciesDao(): SpeciesDao
    abstract fun teamDao(): TeamDao
    abstract fun seasonDao(): SeasonDao

    companion object {
        const val DATABASE_NAME = "poke_champions_tracker.db"
        const val SPECIES_SEED_ASSET = "databases/species_seed.csv"
    }
}
