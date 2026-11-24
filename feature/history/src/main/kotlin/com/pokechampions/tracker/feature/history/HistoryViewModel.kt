package com.pokechampions.tracker.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class HistoryUiState(
    val matches: List<Match> = emptyList(),
    val speciesNames: Map<Pair<Int, Int>, String> = emptyMap(),
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    speciesRepository: SpeciesRepository,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    val uiState: StateFlow<HistoryUiState> = combine(
        matchRepository.observeMatches(),
        speciesRepository.observeAllSpecies(),
        preferencesRepository.userPreferences,
    ) { matches, speciesList, prefs ->
        val nameMap = speciesList.associate {
            (it.speciesId to it.formId) to it.localizedName(prefs.gameLanguage)
        }
        HistoryUiState(matches = matches, speciesNames = nameMap)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = HistoryUiState(),
    )

    fun recordManualResult(result: BattleResult) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val activeTeamId = preferencesRepository.userPreferences.first().activeTeamId
            matchRepository.saveMatch(
                Match(
                    sessionUuid = UUID.randomUUID().toString(),
                    myTeamId = activeTeamId,
                    result = result,
                    startedAt = now,
                    endedAt = now,
                    manuallyEdited = true,
                )
            )
        }
    }

    fun toggleMatchResult(match: Match) {
        viewModelScope.launch {
            val toggled = if (match.result == BattleResult.WIN) BattleResult.LOSE else BattleResult.WIN
            matchRepository.updateMatch(
                match.copy(
                    result = toggled,
                    manuallyEdited = true,
                    recognitionConfidence = 1.0f,
                )
            )
        }
    }

    fun updateMatch(updated: Match) {
        viewModelScope.launch {
            matchRepository.updateMatch(
                updated.copy(
                    manuallyEdited = true,
                    recognitionConfidence = 1.0f,
                )
            )
        }
    }

    fun deleteMatch(matchId: Long) {
        viewModelScope.launch {
            matchRepository.deleteMatch(matchId)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
