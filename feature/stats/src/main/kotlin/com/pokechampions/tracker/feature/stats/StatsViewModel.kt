package com.pokechampions.tracker.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.model.BattleResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class StatsUiState(
    val totalMatches: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val speciesCount: Int = 0,
    val currentPoolCount: Int = 0,
) {
    val winRatePercent: Int
        get() {
            val decided = wins + losses
            return if (decided == 0) 0 else (wins * 100) / decided
        }
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    matchRepository: MatchRepository,
    speciesRepository: SpeciesRepository,
) : ViewModel() {

    val uiState: StateFlow<StatsUiState> = combine(
        matchRepository.observeMatches(),
        speciesRepository.observeAllSpecies(),
    ) { matches, species ->
        StatsUiState(
            totalMatches = matches.size,
            wins = matches.count { it.result == BattleResult.WIN },
            losses = matches.count { it.result == BattleResult.LOSE },
            speciesCount = species.size,
            currentPoolCount = species.count { it.inCurrentPool },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = StatsUiState(),
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
