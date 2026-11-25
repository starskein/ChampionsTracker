package com.pokechampions.tracker.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.data.repository.TeamRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.PickSide
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class TeamWinRateItem(
    val teamId: Long,
    val teamName: String,
    val members: List<Pair<Int, Int>>,
    val wins: Int,
    val losses: Int,
) {
    val total: Int get() = wins + losses
    val winRatePercent: Int get() = if (total == 0) 0 else (wins * 100) / total
}

data class OpponentUsageItem(
    val speciesId: Int,
    val formId: Int,
    val displayName: String,
    val encounters: Int,
    val winRatePercent: Int,
)

data class FormatRecord(
    val wins: Int = 0,
    val losses: Int = 0,
) {
    val total: Int get() = wins + losses
    val winRatePercent: Int get() = if (total == 0) 0 else (wins * 100) / total
}

data class StatsUiState(
    val totalMatches: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val recentForm: List<BattleResult> = emptyList(),
    val singleRecord: FormatRecord = FormatRecord(),
    val doubleRecord: FormatRecord = FormatRecord(),
    val teamWinRates: List<TeamWinRateItem> = emptyList(),
    val myPickWinRates: List<OpponentUsageItem> = emptyList(),
    val opponentUsage: List<OpponentUsageItem> = emptyList(),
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
    teamRepository: TeamRepository,
    preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    val uiState: StateFlow<StatsUiState> = combine(
        matchRepository.observeMatches(),
        matchRepository.observeOpponentUsage(),
        speciesRepository.observeAllSpecies(),
        teamRepository.observeActiveTeams(),
        preferencesRepository.userPreferences,
    ) { matches, usageRows, speciesList, teams, prefs ->
        val speciesMap = speciesList.associateBy { it.speciesId to it.formId }
        val single = matches.filter { it.format == BattleFormat.SINGLE }
        val double = matches.filter { it.format == BattleFormat.DOUBLE }

        val teamStats = teams.map { team ->
            val teamMatches = matches.filter { it.myTeamId == team.id }
            TeamWinRateItem(
                teamId = team.id,
                teamName = team.name,
                members = team.members.map { it.speciesId to it.formId },
                wins = teamMatches.count { it.result == BattleResult.WIN },
                losses = teamMatches.count { it.result == BattleResult.LOSE },
            )
        }

        val topUsage = usageRows.take(TOP_OPPONENT_LIMIT).map { row ->
            val name = speciesMap[row.speciesId to row.formId]
                ?.localizedName(prefs.gameLanguage)
                ?: "#${row.speciesId}"
            OpponentUsageItem(
                speciesId = row.speciesId,
                formId = row.formId,
                displayName = name,
                encounters = row.encounters,
                winRatePercent = (row.winRate * 100).toInt(),
            )
        }

        val myPickStats = matches
            .filter { it.result == BattleResult.WIN || it.result == BattleResult.LOSE }
            .flatMap { match ->
                match.picks
                    .filter { it.side == PickSide.MINE }
                    .distinctBy { it.speciesId }
                    .map { pick -> pick.speciesId to match.result }
            }
            .groupBy({ it.first }, { it.second })
            .map { (speciesId, results) ->
                val wins = results.count { it == BattleResult.WIN }
                val total = results.size
                OpponentUsageItem(
                    speciesId = speciesId,
                    formId = 0,
                    displayName = speciesMap[speciesId to 0]?.localizedName(prefs.gameLanguage) ?: "#$speciesId",
                    encounters = total,
                    winRatePercent = if (total == 0) 0 else (wins * 100) / total,
                )
            }
            .sortedByDescending { it.encounters }
            .take(TOP_OPPONENT_LIMIT)

        StatsUiState(
            totalMatches = matches.size,
            wins = matches.count { it.result == BattleResult.WIN },
            losses = matches.count { it.result == BattleResult.LOSE },
            recentForm = matches.take(RECENT_FORM_LIMIT).map { it.result },
            singleRecord = FormatRecord(
                wins = single.count { it.result == BattleResult.WIN },
                losses = single.count { it.result == BattleResult.LOSE },
            ),
            doubleRecord = FormatRecord(
                wins = double.count { it.result == BattleResult.WIN },
                losses = double.count { it.result == BattleResult.LOSE },
            ),
            teamWinRates = teamStats,
            myPickWinRates = myPickStats,
            opponentUsage = topUsage,
            speciesCount = speciesList.size,
            currentPoolCount = speciesList.count { it.inCurrentPool },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = StatsUiState(),
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val RECENT_FORM_LIMIT = 10
        const val TOP_OPPONENT_LIMIT = 10
    }
}
