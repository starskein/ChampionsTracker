package com.pokechampions.tracker.feature.team

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.data.repository.TeamRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.MyTeam
import com.pokechampions.tracker.core.model.MyTeamMember
import com.pokechampions.tracker.core.model.PokemonSpecies
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TeamMemberDisplay(
    val speciesId: Int,
    val formId: Int,
    val displayName: String,
)

data class TeamCardItem(
    val team: MyTeam,
    val members: List<TeamMemberDisplay>,
    val isActive: Boolean,
    val wins: Int,
    val losses: Int,
) {
    val winRatePercent: Int
        get() {
            val total = wins + losses
            return if (total == 0) 0 else (wins * 100) / total
        }
}

data class TeamUiState(
    val teams: List<TeamCardItem> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<PokemonSpecies> = emptyList(),
    val language: GameLanguage = GameLanguage.KOREAN,
)

@HiltViewModel
class TeamViewModel @Inject constructor(
    private val teamRepository: TeamRepository,
    matchRepository: MatchRepository,
    speciesRepository: SpeciesRepository,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")

    val uiState: StateFlow<TeamUiState> = combine(
        teamRepository.observeActiveTeams(),
        matchRepository.observeMatches(),
        speciesRepository.observeAllSpecies(),
        preferencesRepository.userPreferences,
        searchQuery,
    ) { teams, matches, speciesList, prefs, query ->
        val speciesMap = speciesList.associateBy { it.speciesId to it.formId }
        val teamCards = teams.map { team ->
            val teamMatches = matches.filter { it.myTeamId == team.id }
            TeamCardItem(
                team = team,
                members = team.members.map { member ->
                    TeamMemberDisplay(
                        speciesId = member.speciesId,
                        formId = member.formId,
                        displayName = speciesMap[member.speciesId to member.formId]
                            ?.localizedName(prefs.gameLanguage)
                            ?: "#${member.speciesId}",
                    )
                },
                isActive = prefs.activeTeamId == team.id,
                wins = teamMatches.count { it.result == BattleResult.WIN },
                losses = teamMatches.count { it.result == BattleResult.LOSE },
            )
        }

        val trimmed = query.trim().lowercase()
        val eligiblePool = speciesList.filter { s -> s.inCurrentPool && !isBattleOnlyForm(s) }
        val filteredSpecies = if (trimmed.isEmpty()) {
            eligiblePool.take(SEARCH_LIMIT)
        } else {
            eligiblePool
                .filter { s ->
                    s.nameKo.lowercase().contains(trimmed) ||
                        s.nameEn.lowercase().contains(trimmed) ||
                        s.nameJa.lowercase().contains(trimmed)
                }
                .take(SEARCH_LIMIT)
        }

        TeamUiState(
            teams = teamCards,
            searchQuery = query,
            searchResults = filteredSpecies,
            language = prefs.gameLanguage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = TeamUiState(),
    )

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun createTeam(name: String, members: List<PokemonSpecies>) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty() || members.isEmpty()) return
        viewModelScope.launch {
            val teamId = teamRepository.createTeam(
                MyTeam(
                    name = trimmedName,
                    createdAt = System.currentTimeMillis(),
                    members = members.take(MAX_PARTY_SIZE).mapIndexed { idx, species ->
                        MyTeamMember(
                            slot = idx,
                            speciesId = species.speciesId,
                            formId = species.formId,
                        )
                    },
                )
            )
            preferencesRepository.setActiveTeamId(teamId)
            searchQuery.value = ""
        }
    }

    fun selectActiveTeam(teamId: Long?) {
        viewModelScope.launch {
            preferencesRepository.setActiveTeamId(teamId)
        }
    }

    fun renameTeam(teamId: Long, newName: String) {
        val trimmedName = newName.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch {
            teamRepository.renameTeam(teamId, trimmedName)
        }
    }

    fun archiveTeam(teamId: Long) {
        viewModelScope.launch {
            teamRepository.archiveTeam(teamId)
            if (uiState.value.teams.any { it.team.id == teamId && it.isActive }) {
                preferencesRepository.setActiveTeamId(null)
            }
        }
    }

    private fun isBattleOnlyForm(species: PokemonSpecies): Boolean =
        species.formId > 0 && (
            species.speciesId == CASTFORM_SPECIES_ID ||
                species.nameEn.contains("Mega", ignoreCase = true) ||
                species.nameEn.contains("Blade", ignoreCase = true) ||
                species.nameEn.contains("Hero", ignoreCase = true)
            )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val SEARCH_LIMIT = 24
        const val MAX_PARTY_SIZE = 6
        const val CASTFORM_SPECIES_ID = 351
    }
}
