package com.pokechampions.tracker.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class HistoryUiState(
    val matches: List<Match> = emptyList(),
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
) : ViewModel() {

    val uiState: StateFlow<HistoryUiState> = matchRepository.observeMatches()
        .map { HistoryUiState(matches = it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = HistoryUiState(),
        )

    fun recordManualResult(result: BattleResult) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            matchRepository.saveMatch(
                Match(
                    sessionUuid = UUID.randomUUID().toString(),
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

    fun deleteMatch(matchId: Long) {
        viewModelScope.launch {
            matchRepository.deleteMatch(matchId)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
