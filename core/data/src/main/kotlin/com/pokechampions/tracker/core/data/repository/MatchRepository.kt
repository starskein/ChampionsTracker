package com.pokechampions.tracker.core.data.repository

import com.pokechampions.tracker.core.data.mapper.toDomain
import com.pokechampions.tracker.core.data.mapper.toEntity
import com.pokechampions.tracker.core.database.dao.MatchDao
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.OpponentUsageStat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

interface MatchRepository {
    fun observeMatches(): Flow<List<Match>>
    fun observeMatch(matchId: Long): Flow<Match?>
    fun observeOpponentUsage(seasonId: Long? = null): Flow<List<OpponentUsageStat>>
    suspend fun saveMatch(match: Match): Long
    suspend fun importMatches(matches: List<Match>): Int
    suspend fun updateMatch(match: Match)
    suspend fun deleteMatch(matchId: Long)
}

@Singleton
class DefaultMatchRepository @Inject constructor(
    private val matchDao: MatchDao,
) : MatchRepository {

    override fun observeMatches(): Flow<List<Match>> =
        matchDao.observeMatches().map { list -> list.map { it.toDomain() } }

    override fun observeMatch(matchId: Long): Flow<Match?> =
        matchDao.observeMatch(matchId).map { it?.toDomain() }

    override fun observeOpponentUsage(seasonId: Long?): Flow<List<OpponentUsageStat>> =
        matchDao.observeOpponentUsage(seasonId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun saveMatch(match: Match): Long =
        matchDao.insertMatchWithOpponents(
            match = match.toEntity(),
            opponents = match.opponents.map { it.toEntity() },
            picks = match.picks.map { it.toEntity() },
        )

    override suspend fun importMatches(matches: List<Match>): Int {
        var imported = 0
        matches.forEach { match ->
            val insertedId = saveMatch(match.copy(id = 0))
            if (insertedId != -1L) imported++
        }
        return imported
    }

    override suspend fun updateMatch(match: Match) {
        matchDao.updateMatch(match.toEntity())
    }

    override suspend fun deleteMatch(matchId: Long) {
        matchDao.deleteMatch(matchId)
    }
}
