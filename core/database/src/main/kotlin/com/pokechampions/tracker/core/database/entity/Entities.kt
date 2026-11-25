package com.pokechampions.tracker.core.database.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.PickSide

@Entity(tableName = "season")
data class SeasonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startAt: Long,
    val endAt: Long? = null,
)

@Entity(tableName = "my_team")
data class MyTeamEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val archived: Boolean = false,
)

@Entity(
    tableName = "my_team_member",
    indices = [Index("teamId"), Index(value = ["speciesId", "formId"])],
    foreignKeys = [
        ForeignKey(
            entity = MyTeamEntity::class,
            parentColumns = ["id"],
            childColumns = ["teamId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MyTeamMemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val teamId: Long,
    val slot: Int,
    val speciesId: Int,
    val formId: Int = 0,
    val item: String? = null,
    val ability: String? = null,
)

@Entity(
    tableName = "match",
    indices = [
        Index(value = ["sessionUuid"], unique = true),
        Index("seasonId"),
        Index("myTeamId"),
        Index("endedAt"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = SeasonEntity::class,
            parentColumns = ["id"],
            childColumns = ["seasonId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = MyTeamEntity::class,
            parentColumns = ["id"],
            childColumns = ["myTeamId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class MatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionUuid: String,
    val seasonId: Long? = null,
    val myTeamId: Long? = null,
    val result: BattleResult,
    val format: BattleFormat,
    val opponentName: String? = null,
    val opponentRank: Int? = null,
    val startedAt: Long,
    val endedAt: Long? = null,
    val recognitionConfidence: Float = 1.0f,
    val manuallyEdited: Boolean = false,
    val memo: String? = null,
)

@Entity(
    tableName = "opponent_pokemon",
    indices = [Index("matchId"), Index(value = ["speciesId", "formId"])],
    foreignKeys = [
        ForeignKey(
            entity = MatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["matchId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class OpponentPokemonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val matchId: Long,
    val slot: Int,
    val speciesId: Int,
    val formId: Int = 0,
    val confidence: Float = 1.0f,
    val manuallyCorrected: Boolean = false,
)

@Entity(
    tableName = "match_pick",
    indices = [Index("matchId")],
    foreignKeys = [
        ForeignKey(
            entity = MatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["matchId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MatchPickEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val matchId: Long,
    val side: PickSide,
    val speciesId: Int,
    val order: Int,
)

@Entity(
    tableName = "pokemon_species",
    primaryKeys = ["speciesId", "formId"],
)
data class PokemonSpeciesEntity(
    val speciesId: Int,
    val formId: Int = 0,
    val nameKo: String,
    val nameEn: String,
    val nameJa: String,
    val type1: String,
    val type2: String? = null,
    val iconAsset: String = "",
    val inCurrentPool: Boolean = true,
)

data class MatchWithOpponents(
    @Embedded val match: MatchEntity,
    @Relation(parentColumn = "id", entityColumn = "matchId")
    val opponents: List<OpponentPokemonEntity>,
    @Relation(parentColumn = "id", entityColumn = "matchId")
    val picks: List<MatchPickEntity> = emptyList(),
)

data class MyTeamWithMembers(
    @Embedded val team: MyTeamEntity,
    @Relation(parentColumn = "id", entityColumn = "teamId")
    val members: List<MyTeamMemberEntity>,
)
