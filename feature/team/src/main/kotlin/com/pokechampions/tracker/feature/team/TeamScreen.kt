package com.pokechampions.tracker.feature.team

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pokechampions.tracker.core.designsystem.component.EmptyStateBox
import com.pokechampions.tracker.core.designsystem.component.PokemonIcon
import com.pokechampions.tracker.core.designsystem.theme.StatusWinGreen
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.PokemonSpecies

@Composable
fun TeamRoute(
    modifier: Modifier = Modifier,
    viewModel: TeamViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    TeamScreen(
        uiState = uiState,
        onSearchQueryChanged = viewModel::onSearchQueryChanged,
        onCreateTeam = viewModel::createTeam,
        onSelectActiveTeam = viewModel::selectActiveTeam,
        onRenameTeam = viewModel::renameTeam,
        onDeleteTeam = viewModel::archiveTeam,
        modifier = modifier,
    )
}

@Composable
fun TeamScreen(
    uiState: TeamUiState,
    onSearchQueryChanged: (String) -> Unit,
    onCreateTeam: (String, List<PokemonSpecies>) -> Unit,
    onSelectActiveTeam: (Long?) -> Unit,
    onRenameTeam: (Long, String) -> Unit,
    onDeleteTeam: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingTeam by remember { mutableStateOf<TeamCardItem?>(null) }
    var deletingTeam by remember { mutableStateOf<TeamCardItem?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "내 파티 프리셋",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Button(onClick = { showCreateDialog = true }) {
                Text("+ 새 파티")
            }
        }

        if (uiState.teams.isEmpty()) {
            EmptyStateBox(
                title = "등록된 내 파티가 없습니다",
                description = "파티를 등록하고 활성화해 두면 이후 자동·수동 기록 전적이 해당 파티 승률로 자동 집계됩니다.",
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(uiState.teams, key = { it.team.id }) { item ->
                    TeamPresetCard(
                        item = item,
                        onToggleActive = {
                            onSelectActiveTeam(if (item.isActive) null else item.team.id)
                        },
                        onRename = { renamingTeam = item },
                        onDelete = { deletingTeam = item },
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateTeamDialog(
            searchQuery = uiState.searchQuery,
            searchResults = uiState.searchResults,
            language = uiState.language,
            onSearchQueryChanged = onSearchQueryChanged,
            onDismiss = {
                onSearchQueryChanged("")
                showCreateDialog = false
            },
            onCreate = { name, members ->
                onCreateTeam(name, members)
                showCreateDialog = false
            },
        )
    }

    renamingTeam?.let { target ->
        RenameTeamDialog(
            currentName = target.team.name,
            onDismiss = { renamingTeam = null },
            onConfirm = { newName ->
                onRenameTeam(target.team.id, newName)
                renamingTeam = null
            },
        )
    }

    deletingTeam?.let { target ->
        DeleteTeamConfirmDialog(
            teamName = target.team.name,
            onDismiss = { deletingTeam = null },
            onConfirm = {
                onDeleteTeam(target.team.id)
                deletingTeam = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TeamPresetCard(
    item: TeamCardItem,
    onToggleActive: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = item.team.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (item.isActive) {
                        Text(
                            text = "사용 중",
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusWinGreen,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Text(
                    text = "${item.wins}승 ${item.losses}패 (${item.winRatePercent}%)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (item.members.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item.members.forEach { member ->
                        AssistChip(
                            onClick = {},
                            leadingIcon = {
                                PokemonIcon(
                                    speciesId = member.speciesId,
                                    formId = member.formId,
                                    contentDescription = member.displayName,
                                    size = 24.dp,
                                )
                            },
                            label = { Text(member.displayName) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (item.isActive) {
                    OutlinedButton(onClick = onToggleActive, modifier = Modifier.weight(1f)) {
                        Text("사용 해제")
                    }
                } else {
                    Button(onClick = onToggleActive, modifier = Modifier.weight(1f)) {
                        Text("이 파티 사용")
                    }
                }
                TextButton(onClick = onRename) {
                    Text("이름 수정")
                }
                TextButton(onClick = onDelete) {
                    Text("삭제", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun RenameTeamDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("파티 이름 수정") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("파티 이름") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && name.trim() != currentName,
                onClick = { onConfirm(name) },
            ) {
                Text("저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        },
    )
}

@Composable
private fun DeleteTeamConfirmDialog(
    teamName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("파티 삭제") },
        text = { Text("'$teamName' 파티를 목록에서 삭제할까요? 기존 매치 전적은 유지됩니다.") },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("삭제", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateTeamDialog(
    searchQuery: String,
    searchResults: List<PokemonSpecies>,
    language: GameLanguage,
    onSearchQueryChanged: (String) -> Unit,
    onDismiss: () -> Unit,
    onCreate: (String, List<PokemonSpecies>) -> Unit,
) {
    var teamName by remember { mutableStateOf("") }
    val selectedMembers = remember { mutableStateListOf<PokemonSpecies>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 파티 프리셋") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = teamName,
                    onValueChange = { teamName = it },
                    label = { Text("파티 이름 (예: 비파티 S1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "선택된 멤버 (${selectedMembers.size}/6)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (selectedMembers.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        selectedMembers.forEach { species ->
                            FilterChip(
                                selected = true,
                                onClick = { selectedMembers.remove(species) },
                                leadingIcon = {
                                    PokemonIcon(
                                        speciesId = species.speciesId,
                                        formId = species.formId,
                                        contentDescription = species.localizedName(language),
                                        size = 22.dp,
                                    )
                                },
                                label = { Text("${species.localizedName(language)} ×") },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChanged,
                    label = { Text("포켓몬 검색 (한/영/일)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                LazyColumn(modifier = Modifier.heightIn(max = 180.dp)) {
                    items(searchResults, key = { "${it.speciesId}_${it.formId}" }) { species ->
                        val alreadySelected = selectedMembers.any {
                            it.speciesId == species.speciesId && it.formId == species.formId
                        }
                        SpeciesSearchRow(
                            species = species,
                            language = language,
                            alreadySelected = alreadySelected,
                            canAdd = !alreadySelected && selectedMembers.size < MAX_TEAM_MEMBERS,
                            onAdd = {
                                val exists = selectedMembers.any {
                                    it.speciesId == species.speciesId && it.formId == species.formId
                                }
                                if (!exists && selectedMembers.size < MAX_TEAM_MEMBERS) {
                                    selectedMembers.add(species)
                                }
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = teamName.isNotBlank() && selectedMembers.size in 1..MAX_TEAM_MEMBERS,
                onClick = { onCreate(teamName, selectedMembers.take(MAX_TEAM_MEMBERS)) },
            ) {
                Text("저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        },
    )
}

@Composable
private fun SpeciesSearchRow(
    species: PokemonSpecies,
    language: GameLanguage,
    alreadySelected: Boolean,
    canAdd: Boolean,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PokemonIcon(
                speciesId = species.speciesId,
                formId = species.formId,
                contentDescription = species.localizedName(language),
                size = 28.dp,
            )
            Text(
                text = species.localizedName(language),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        TextButton(enabled = canAdd, onClick = onAdd) {
            Text(if (alreadySelected) "선택됨" else "추가")
        }
    }
}

private const val MAX_TEAM_MEMBERS = 6
