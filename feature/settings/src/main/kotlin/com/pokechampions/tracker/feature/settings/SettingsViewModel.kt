package com.pokechampions.tracker.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pokechampions.tracker.core.data.backup.MatchBackupSerializer
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val matchRepository: MatchRepository,
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesRepository.userPreferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UserPreferences(),
        )

    private val _backupStatus = MutableStateFlow<String?>(null)
    val backupStatus: StateFlow<String?> = _backupStatus.asStateFlow()

    fun setGameLanguage(language: GameLanguage) {
        viewModelScope.launch { preferencesRepository.setGameLanguage(language) }
    }

    fun setRoiProfile(profile: RoiProfileType) {
        viewModelScope.launch { preferencesRepository.setRoiProfile(profile) }
    }

    fun setSaveDebugSnapshots(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setSaveDebugSnapshots(enabled) }
    }

    fun setShowDebugLog(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setShowDebugLog(enabled) }
    }

    fun exportCsv(writeContent: (String) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val matches = matchRepository.observeMatches().first()
                writeContent(MatchBackupSerializer.toCsv(matches))
                matches.size
            }.onSuccess { count ->
                _backupStatus.value = "CSV 내보내기 완료 (${count}건)"
            }.onFailure {
                _backupStatus.value = "CSV 내보내기 실패: ${it.localizedMessage}"
            }
        }
    }

    fun exportJson(writeContent: (String) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val matches = matchRepository.observeMatches().first()
                writeContent(MatchBackupSerializer.toJson(matches))
                matches.size
            }.onSuccess { count ->
                _backupStatus.value = "JSON 백업 완료 (${count}건)"
            }.onFailure {
                _backupStatus.value = "JSON 백업 실패: ${it.localizedMessage}"
            }
        }
    }

    fun importJson(jsonContent: String) {
        viewModelScope.launch {
            runCatching {
                val parsed = MatchBackupSerializer.fromJson(jsonContent)
                matchRepository.importMatches(parsed) to parsed.size
            }.onSuccess { (imported, total) ->
                _backupStatus.value = "JSON 가져오기 완료: 신규 ${imported}건 반영 (전체 ${total}건 중)"
            }.onFailure {
                _backupStatus.value = "JSON 가져오기 실패: ${it.localizedMessage}"
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
