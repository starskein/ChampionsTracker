package com.pokechampions.tracker.core.data.repository

import com.pokechampions.tracker.core.datastore.UserPreferencesDataSource
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

interface UserPreferencesRepository {
    val userPreferences: Flow<UserPreferences>
    suspend fun setCaptureFps(fps: Int)
    suspend fun setGameLanguage(language: GameLanguage)
    suspend fun setRoiProfile(profile: RoiProfileType)
    suspend fun setSaveDebugSnapshots(enabled: Boolean)
    suspend fun setShowDebugLog(enabled: Boolean)
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setActiveTeamId(teamId: Long?)
}

@Singleton
class DefaultUserPreferencesRepository @Inject constructor(
    private val dataSource: UserPreferencesDataSource,
) : UserPreferencesRepository {

    override val userPreferences: Flow<UserPreferences> = dataSource.userPreferences

    override suspend fun setCaptureFps(fps: Int) = dataSource.setCaptureFps(fps)

    override suspend fun setGameLanguage(language: GameLanguage) = dataSource.setGameLanguage(language)

    override suspend fun setRoiProfile(profile: RoiProfileType) = dataSource.setRoiProfile(profile)

    override suspend fun setSaveDebugSnapshots(enabled: Boolean) =
        dataSource.setSaveDebugSnapshots(enabled)

    override suspend fun setShowDebugLog(enabled: Boolean) =
        dataSource.setShowDebugLog(enabled)

    override suspend fun setOnboardingCompleted(completed: Boolean) =
        dataSource.setOnboardingCompleted(completed)

    override suspend fun setActiveTeamId(teamId: Long?) =
        dataSource.setActiveTeamId(teamId)
}
