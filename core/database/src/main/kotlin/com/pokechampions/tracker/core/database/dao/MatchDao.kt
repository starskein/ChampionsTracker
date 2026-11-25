package com.pokechampions.tracker.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.pokechampions.tracker.core.database.entity.MatchEntity
import com.pokechampions.tracker.core.database.entity.MatchPickEntity
import com.pokechampions.tracker.core.database.entity.MatchWithOpponents
import com.pokechampions.tracker.core.database.entity.OpponentPokemonEntity
import kotlinx.coroutines.flow.Flow

data class OpponentUsageRow(
    val speciesId: Int,
    val formId: Int,
    val encounters: Int,
    val winRate: Double,
)

@Dao
interface MatchDao {

    @Transaction
    @Query("SELECT * FROM `match` ORDER BY COALESCE(endedAt, startedAt) DESC")
    fun observeMatches(): Flow<List<MatchWithOpponents>>

    @Transaction
    @Query("SELECT * FROM `match` WHERE id = :matchId")
    fun observeMatch(matchId: Long): Flow<MatchWithOpponents?>

    @Transaction
    suspend fun insertMatchWithOpponents(
        match: MatchEntity,
        opponents: List<OpponentPokemonEntity>,
        picks: List<MatchPickEntity> = emptyList(),
    ): Long {
        val id = insertMatch(match)
        if (id != -1L) {
            if (opponents.isNotEmpty()) {
                insertOpponents(opponents.map { it.copy(matchId = id) })
            }
            if (picks.isNotEmpty()) {
                insertPicks(picks.map { it.copy(matchId = id) })
            }
        }
        return id
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMatch(match: MatchEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOpponents(list: List<OpponentPokemonEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPicks(list: List<MatchPickEntity>)

    @Update
    suspend fun updateMatch(match: MatchEntity)

    @Query("DELETE FROM `match` WHERE id = :matchId")
    suspend fun deleteMatch(matchId: Long)

    /** 상대 포켓몬별 조우 횟수 & 해당 포켓몬 상대로의 내 승률 */
    @Query(
        """
        SELECT op.speciesId, op.formId,
               COUNT(*) AS encounters,
               SUM(CASE WHEN m.result = 'WIN' THEN 1 ELSE 0 END) * 1.0 / COUNT(*) AS winRate
        FROM opponent_pokemon op
        JOIN `match` m ON m.id = op.matchId
        WHERE m.result IN ('WIN', 'LOSE')
          AND (:seasonId IS NULL OR m.seasonId = :seasonId)
        GROUP BY op.speciesId, op.formId
        ORDER BY encounters DESC
        """
    )
    fun observeOpponentUsage(seasonId: Long?): Flow<List<OpponentUsageRow>>
}
