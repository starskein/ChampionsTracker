package com.pokechampions.tracker.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserPreferencesDataSource @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val userPreferences: Flow<UserPreferences> = dataStore.data.map { prefs ->
        UserPreferences(
            captureFps = prefs[KEY_CAPTURE_FPS] ?: UserPreferences.DEFAULT_CAPTURE_FPS,
            gameLanguage = prefs[KEY_GAME_LANGUAGE]
                ?.let { name -> GameLanguage.entries.firstOrNull { it.name == name } }
                ?: GameLanguage.KOREAN,
            roiProfile = prefs[KEY_ROI_PROFILE]
                ?.let { name -> RoiProfileType.entries.firstOrNull { it.name == name } }
                ?: RoiProfileType.AUTO,
            saveDebugSnapshots = prefs[KEY_SAVE_DEBUG_SNAPSHOTS] ?: false,
            showDebugLog = prefs[KEY_SHOW_DEBUG_LOG] ?: false,
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            activeTeamId = prefs[KEY_ACTIVE_TEAM_ID],
        )
    }

    val speciesSeedVersion: Flow<Int> = dataStore.data.map { prefs ->
        prefs[KEY_SPECIES_SEED_VERSION] ?: 0
    }

    suspend fun setCaptureFps(fps: Int) {
        dataStore.edit { it[KEY_CAPTURE_FPS] = fps.coerceIn(1, 4) }
    }

    suspend fun setGameLanguage(language: GameLanguage) {
        dataStore.edit { it[KEY_GAME_LANGUAGE] = language.name }
    }

    suspend fun setRoiProfile(profile: RoiProfileType) {
        dataStore.edit { it[KEY_ROI_PROFILE] = profile.name }
    }

    suspend fun setSaveDebugSnapshots(enabled: Boolean) {
        dataStore.edit { it[KEY_SAVE_DEBUG_SNAPSHOTS] = enabled }
    }

    suspend fun setShowDebugLog(enabled: Boolean) {
        dataStore.edit { it[KEY_SHOW_DEBUG_LOG] = enabled }
    }

    suspend fun setSpeciesSeedVersion(version: Int) {
        dataStore.edit { it[KEY_SPECIES_SEED_VERSION] = version }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[KEY_ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setActiveTeamId(teamId: Long?) {
        dataStore.edit { prefs ->
            if (teamId == null) prefs.remove(KEY_ACTIVE_TEAM_ID) else prefs[KEY_ACTIVE_TEAM_ID] = teamId
        }
    }

    private companion object {
        val KEY_CAPTURE_FPS = intPreferencesKey("capture_fps")
        val KEY_GAME_LANGUAGE = stringPreferencesKey("game_language")
        val KEY_ROI_PROFILE = stringPreferencesKey("roi_profile")
        val KEY_SAVE_DEBUG_SNAPSHOTS = booleanPreferencesKey("save_debug_snapshots")
        val KEY_SHOW_DEBUG_LOG = booleanPreferencesKey("show_debug_log")
        val KEY_SPECIES_SEED_VERSION = intPreferencesKey("species_seed_version")
        val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val KEY_ACTIVE_TEAM_ID = longPreferencesKey("active_team_id")
    }
}
