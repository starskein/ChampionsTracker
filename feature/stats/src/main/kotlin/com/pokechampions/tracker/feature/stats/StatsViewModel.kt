package com.pokechampions.tracker.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pokechampions.tracker.core.data.backup.MatchBackupSerializer
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.data.repository.TeamRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.PickSide
import com.pokechampions.tracker.core.model.PokemonSpecies
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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

data class TeamDetailStats(
    val teamId: Long,
    val teamName: String,
    val members: List<Pair<Int, Int>>,
    val totalMatches: Int,
    val wins: Int,
    val losses: Int,
    val recentForm: List<BattleResult>,
    val singleRecord: FormatRecord,
    val doubleRecord: FormatRecord,
    val myPickWinRates: List<OpponentUsageItem>,
    val opponentMatchups: List<OpponentUsageItem>,
) {
    val winRatePercent: Int
        get() {
            val decided = wins + losses
            return if (decided == 0) 0 else (wins * 100) / decided
        }
}

data class StatsUiState(
    val totalMatches: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val recentForm: List<BattleResult> = emptyList(),
    val singleRecord: FormatRecord = FormatRecord(),
    val doubleRecord: FormatRecord = FormatRecord(),
    val teamWinRates: List<TeamWinRateItem> = emptyList(),
    val selectedTeamDetail: TeamDetailStats? = null,
) {
    val winRatePercent: Int
        get() {
            val decided = wins + losses
            return if (decided == 0) 0 else (wins * 100) / decided
        }
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val speciesRepository: SpeciesRepository,
    private val teamRepository: TeamRepository,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    private val openedTeamId = MutableStateFlow<Long?>(null)
    private val _exportStatus = MutableStateFlow<String?>(null)
    val exportStatus: StateFlow<String?> = _exportStatus.asStateFlow()

    fun openTeamDetail(teamId: Long) {
        _exportStatus.value = null
        openedTeamId.value = teamId
    }

    fun closeTeamDetail() {
        _exportStatus.value = null
        openedTeamId.value = null
    }

    fun exportTeamCsv(teamId: Long, writeContent: (String) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val team = teamRepository.observeActiveTeams().first().firstOrNull { it.id == teamId }
                    ?: error("파티 정보를 찾을 수 없습니다.")
                val teamMatches = matchRepository.observeMatches().first().filter { it.myTeamId == teamId }
                val speciesMap = speciesRepository.observeAllSpecies().first()
                    .associateBy { it.speciesId to it.formId }
                val language = preferencesRepository.userPreferences.first().gameLanguage
                val csv = MatchBackupSerializer.toTeamCsv(
                    matches = teamMatches,
                    teamName = team.name,
                    speciesNameOf = { speciesId, formId ->
                        speciesMap[speciesId to formId]?.localizedName(language) ?: "#$speciesId"
                    },
                )
                writeContent(csv)
                teamMatches.size
            }.onSuccess { count ->
                _exportStatus.value = "CSV 내보내기 완료 (${count}건)"
            }.onFailure {
                _exportStatus.value = "CSV 내보내기 실패: ${it.localizedMessage}"
            }
        }
    }

    val uiState: StateFlow<StatsUiState> = combine(
        matchRepository.observeMatches(),
        speciesRepository.observeAllSpecies(),
        teamRepository.observeActiveTeams(),
        preferencesRepository.userPreferences,
        openedTeamId,
    ) { matches, speciesList, teams, prefs, detailTeamId ->
        val speciesMap = speciesList.associateBy { it.speciesId to it.formId }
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

        val detail = detailTeamId?.let { targetId ->
            val team = teams.firstOrNull { it.id == targetId } ?: return@let null
            val teamMatches = matches.filter { it.myTeamId == targetId }
            TeamDetailStats(
                teamId = team.id,
                teamName = team.name,
                members = team.members.map { it.speciesId to it.formId },
                totalMatches = teamMatches.size,
                wins = teamMatches.count { it.result == BattleResult.WIN },
                losses = teamMatches.count { it.result == BattleResult.LOSE },
                recentForm = teamMatches.take(RECENT_FORM_LIMIT).map { it.result },
                singleRecord = formatRecord(teamMatches, BattleFormat.SINGLE),
                doubleRecord = formatRecord(teamMatches, BattleFormat.DOUBLE),
                myPickWinRates = computeMyPickStats(teamMatches, speciesMap, prefs.gameLanguage),
                opponentMatchups = computeOpponentStats(teamMatches, speciesMap, prefs.gameLanguage),
            )
        }

        StatsUiState(
            totalMatches = matches.size,
            wins = matches.count { it.result == BattleResult.WIN },
            losses = matches.count { it.result == BattleResult.LOSE },
            recentForm = matches.take(RECENT_FORM_LIMIT).map { it.result },
            singleRecord = formatRecord(matches, BattleFormat.SINGLE),
            doubleRecord = formatRecord(matches, BattleFormat.DOUBLE),
            teamWinRates = teamStats,
            selectedTeamDetail = detail,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = StatsUiState(),
    )

    private fun formatRecord(matches: List<Match>, format: BattleFormat): FormatRecord {
        val subset = matches.filter { it.format == format }
        return FormatRecord(
            wins = subset.count { it.result == BattleResult.WIN },
            losses = subset.count { it.result == BattleResult.LOSE },
        )
    }

    private fun computeMyPickStats(
        matches: List<Match>,
        speciesMap: Map<Pair<Int, Int>, PokemonSpecies>,
        language: GameLanguage,
    ): List<OpponentUsageItem> = matches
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
                displayName = speciesMap[speciesId to 0]?.localizedName(language) ?: "#$speciesId",
                encounters = total,
                winRatePercent = if (total == 0) 0 else (wins * 100) / total,
            )
        }
        .sortedWith(compareByDescending<OpponentUsageItem> { it.encounters }.thenByDescending { it.winRatePercent })
        .take(TOP_PICK_LIMIT)

    private fun computeOpponentStats(
        matches: List<Match>,
        speciesMap: Map<Pair<Int, Int>, PokemonSpecies>,
        language: GameLanguage,
    ): List<OpponentUsageItem> = matches
        .filter { it.result == BattleResult.WIN || it.result == BattleResult.LOSE }
        .flatMap { match ->
            match.opponents
                .distinctBy { it.speciesId to it.formId }
                .map { opp -> (opp.speciesId to opp.formId) to match.result }
        }
        .groupBy({ it.first }, { it.second })
        .map { (key, results) ->
            val wins = results.count { it == BattleResult.WIN }
            val total = results.size
            OpponentUsageItem(
                speciesId = key.first,
                formId = key.second,
                displayName = speciesMap[key]?.localizedName(language) ?: "#${key.first}",
                encounters = total,
                winRatePercent = if (total == 0) 0 else (wins * 100) / total,
            )
        }
        // 2회 이상 조우한 상대 중 승률 낮은 순(까다로운 상대 우선), 동률 시 조우 많은 순 Top 10
        .filter { it.encounters >= MIN_OPPONENT_ENCOUNTERS }
        .sortedWith(compareBy<OpponentUsageItem> { it.winRatePercent }.thenByDescending { it.encounters })
        .take(TOP_OPPONENT_LIMIT)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val RECENT_FORM_LIMIT = 10
        const val TOP_PICK_LIMIT = 10
        const val MIN_OPPONENT_ENCOUNTERS = 2
        const val TOP_OPPONENT_LIMIT = 10
    }
}
