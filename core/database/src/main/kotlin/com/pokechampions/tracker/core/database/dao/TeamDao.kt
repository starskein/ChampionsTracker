package com.pokechampions.tracker.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.pokechampions.tracker.core.database.entity.MyTeamEntity
import com.pokechampions.tracker.core.database.entity.MyTeamMemberEntity
import com.pokechampions.tracker.core.database.entity.MyTeamWithMembers
import kotlinx.coroutines.flow.Flow

@Dao
interface TeamDao {

    @Transaction
    @Query("SELECT * FROM my_team WHERE archived = 0 ORDER BY createdAt DESC")
    fun observeActiveTeams(): Flow<List<MyTeamWithMembers>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTeam(team: MyTeamEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMembers(members: List<MyTeamMemberEntity>)

    @Transaction
    suspend fun insertTeamWithMembers(
        team: MyTeamEntity,
        members: List<MyTeamMemberEntity>,
    ): Long {
        val teamId = insertTeam(team)
        if (members.isNotEmpty()) {
            insertMembers(members.map { it.copy(teamId = teamId) })
        }
        return teamId
    }

    @Query("UPDATE my_team SET name = :name WHERE id = :teamId")
    suspend fun renameTeam(teamId: Long, name: String)

    @Query("UPDATE my_team SET archived = 1 WHERE id = :teamId")
    suspend fun archiveTeam(teamId: Long)
}
