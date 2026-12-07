package com.pokechampions.tracker.core.data.repository

import com.pokechampions.tracker.core.data.mapper.toDomain
import com.pokechampions.tracker.core.data.mapper.toEntity
import com.pokechampions.tracker.core.database.dao.TeamDao
import com.pokechampions.tracker.core.model.MyTeam
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

interface TeamRepository {
    fun observeActiveTeams(): Flow<List<MyTeam>>
    suspend fun createTeam(team: MyTeam): Long
    suspend fun renameTeam(teamId: Long, name: String)
    suspend fun archiveTeam(teamId: Long)
}

@Singleton
class DefaultTeamRepository @Inject constructor(
    private val teamDao: TeamDao,
) : TeamRepository {

    override fun observeActiveTeams(): Flow<List<MyTeam>> =
        teamDao.observeActiveTeams().map { list -> list.map { it.toDomain() } }

    override suspend fun createTeam(team: MyTeam): Long =
        teamDao.insertTeamWithMembers(
            team = team.toEntity(),
            members = team.members.map { it.toEntity() },
        )

    override suspend fun renameTeam(teamId: Long, name: String) {
        teamDao.renameTeam(teamId, name)
    }

    override suspend fun archiveTeam(teamId: Long) {
        teamDao.archiveTeam(teamId)
    }
}
