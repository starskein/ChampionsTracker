package com.pokechampions.tracker.feature.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import com.pokechampions.tracker.core.designsystem.theme.StatusLoseRed
import com.pokechampions.tracker.core.designsystem.theme.StatusNeutralGray
import com.pokechampions.tracker.core.designsystem.theme.StatusWinGreen
import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.PickSide
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryRoute(
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HistoryScreen(
        uiState = uiState,
        onRecordManual = viewModel::recordManualResult,
        onToggleResult = viewModel::toggleMatchResult,
        onUpdateMatch = viewModel::updateMatch,
        onDeleteMatch = viewModel::deleteMatch,
        modifier = modifier,
    )
}

@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    onRecordManual: (BattleResult) -> Unit,
    onToggleResult: (Match) -> Unit,
    onUpdateMatch: (Match) -> Unit,
    onDeleteMatch: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editingMatch by remember { mutableStateOf<Match?>(null) }
    var deletingMatch by remember { mutableStateOf<Match?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { onRecordManual(BattleResult.WIN) },
                modifier = Modifier.weight(1f),
            ) {
                Text("수동 승리 +1")
            }
            OutlinedButton(
                onClick = { onRecordManual(BattleResult.LOSE) },
                modifier = Modifier.weight(1f),
            ) {
                Text("수동 패배 +1")
            }
        }

        if (uiState.matches.isEmpty()) {
            EmptyStateBox(
                title = "기록된 전적이 없습니다",
                description = "트래킹을 시작하거나 상단 버튼으로 수동 기록을 추가해 보세요.",
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(uiState.matches, key = { it.id }) { match ->
                    MatchHistoryCard(
                        match = match,
                        speciesNames = uiState.speciesNames,
                        onEdit = { editingMatch = match },
                        onToggleResult = { onToggleResult(match) },
                        onDelete = { deletingMatch = match },
                    )
                }
            }
        }
    }

    editingMatch?.let { match ->
        MatchEditDialog(
            match = match,
            onDismiss = { editingMatch = null },
            onSave = { updated ->
                onUpdateMatch(updated)
                editingMatch = null
            },
        )
    }

    deletingMatch?.let { match ->
        AlertDialog(
            onDismissRequest = { deletingMatch = null },
            title = { Text("전적 삭제") },
            text = { Text("이 전적 기록을 삭제할까요? 삭제한 기록은 복구할 수 없습니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteMatch(match.id)
                        deletingMatch = null
                    },
                ) {
                    Text("삭제", color = StatusLoseRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMatch = null }) {
                    Text("취소")
                }
            },
        )
    }
}

@Composable
private fun MatchHistoryCard(
    match: Match,
    speciesNames: Map<Pair<Int, Int>, String>,
    onEdit: () -> Unit,
    onToggleResult: () -> Unit,
    onDelete: () -> Unit,
) {
    val resultColor = when (match.result) {
        BattleResult.WIN -> StatusWinGreen
        BattleResult.LOSE -> StatusLoseRed
        BattleResult.DRAW, BattleResult.UNKNOWN -> StatusNeutralGray
    }
    val needsReview = !match.manuallyEdited && match.recognitionConfidence < 0.85f
    val dateFormat = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
    val myPicks = match.picks
        .filter { it.side == PickSide.MINE }
        .sortedBy { it.order }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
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
                        text = match.result.labelKo(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = resultColor,
                    )
                    if (needsReview) {
                        Text(
                            text = "확인 필요 (${(match.recognitionConfidence * 100).toInt()}%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold,
                        )
                    } else if (match.manuallyEdited) {
                        Text(
                            text = "수동",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row {
                    TextButton(onClick = onToggleResult) {
                        Text("승패 보정")
                    }
                    TextButton(onClick = onDelete) {
                        Text("삭제")
                    }
                }
            }
            Text(
                text = "${match.format.labelKo()} · ${dateFormat.format(Date(match.endedAt ?: match.startedAt))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MatchSpeciesIconsSection(
                myPicks = myPicks,
                opponents = match.opponents,
                speciesNames = speciesNames,
            )
            if (!match.memo.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = match.memo.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun MatchSpeciesIconsSection(
    myPicks: List<com.pokechampions.tracker.core.model.MatchPick>,
    opponents: List<com.pokechampions.tracker.core.model.OpponentPokemon>,
    speciesNames: Map<Pair<Int, Int>, String>,
) {
    if (myPicks.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "선출",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.SemiBold,
            )
            myPicks.forEachIndexed { idx, pick ->
                if (idx > 0) {
                    Text(
                        text = "→",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PokemonIcon(
                    speciesId = pick.speciesId,
                    formId = 0,
                    contentDescription = speciesNames[pick.speciesId to 0].orEmpty(),
                    size = 32.dp,
                    badgeNumber = pick.order,
                )
            }
        }
    }
    if (opponents.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "상대",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            opponents.forEach { opp ->
                PokemonIcon(
                    speciesId = opp.speciesId,
                    formId = opp.formId,
                    contentDescription = speciesNames[opp.speciesId to opp.formId].orEmpty(),
                    size = 28.dp,
                )
            }
        }
    }
}

@Composable
private fun MatchEditDialog(
    match: Match,
    onDismiss: () -> Unit,
    onSave: (Match) -> Unit,
) {
    var selectedResult by remember(match.id) { mutableStateOf(match.result) }
    var selectedFormat by remember(match.id) { mutableStateOf(match.format) }
    var opponentName by remember(match.id) { mutableStateOf(match.opponentName.orEmpty()) }
    var memo by remember(match.id) { mutableStateOf(match.memo.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("전적 수정") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(BattleResult.WIN, BattleResult.LOSE, BattleResult.DRAW).forEach { res ->
                        FilterChip(
                            selected = selectedResult == res,
                            onClick = { selectedResult = res },
                            label = { Text(res.labelKo()) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BattleFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = { selectedFormat = fmt },
                            label = { Text(fmt.labelKo()) },
                        )
                    }
                }
                OutlinedTextField(
                    value = opponentName,
                    onValueChange = { opponentName = it },
                    label = { Text("상대 닉네임 (선택)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("메모 (선출, 특이사항 등)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        match.copy(
                            result = selectedResult,
                            format = selectedFormat,
                            opponentName = opponentName.trim().ifBlank { null },
                            memo = memo.trim().ifBlank { null },
                        )
                    )
                },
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

private fun BattleResult.labelKo(): String = when (this) {
    BattleResult.WIN -> "승리"
    BattleResult.LOSE -> "패배"
    BattleResult.DRAW -> "무승부"
    BattleResult.UNKNOWN -> "미확인"
}

private fun BattleFormat.labelKo(): String = when (this) {
    BattleFormat.SINGLE -> "싱글"
    BattleFormat.DOUBLE -> "더블"
}
