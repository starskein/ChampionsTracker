package com.pokechampions.tracker.feature.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pokechampions.tracker.core.designsystem.component.PokemonIcon
import com.pokechampions.tracker.core.designsystem.theme.StatusLoseRed
import com.pokechampions.tracker.core.designsystem.theme.StatusNeutralGray
import com.pokechampions.tracker.core.designsystem.theme.StatusWinGreen
import com.pokechampions.tracker.core.model.BattleResult

@Composable
fun StatsRoute(
    modifier: Modifier = Modifier,
    viewModel: StatsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    StatsScreen(uiState = uiState, modifier = modifier)
}

@Composable
fun StatsScreen(
    uiState: StatsUiState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "통계 대시보드",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        OverallSummaryCard(uiState = uiState)
        FormatBreakdownCard(single = uiState.singleRecord, double = uiState.doubleRecord)
        if (uiState.teamWinRates.isNotEmpty()) {
            TeamWinRateCard(teams = uiState.teamWinRates)
        }
        if (uiState.myPickWinRates.isNotEmpty()) {
            MyPickWinRateCard(items = uiState.myPickWinRates)
        }
        OpponentUsageCard(items = uiState.opponentUsage)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "마스터 데이터 (POKEMON_SPECIES)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "전체 ${uiState.speciesCount}종 · 챔피언스 입국 풀 ${uiState.currentPoolCount}종 로드됨",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OverallSummaryCard(uiState: StatsUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "전체 승률 ${uiState.winRatePercent}%",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { uiState.winRatePercent / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("총 ${uiState.totalMatches}전", style = MaterialTheme.typography.bodyMedium)
                Text("${uiState.wins}승 ${uiState.losses}패", style = MaterialTheme.typography.bodyMedium)
            }

            if (uiState.recentForm.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "최근 ${uiState.recentForm.size}전",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    uiState.recentForm.forEach { result ->
                        val (bg, label) = when (result) {
                            BattleResult.WIN -> StatusWinGreen to "W"
                            BattleResult.LOSE -> StatusLoseRed to "L"
                            BattleResult.DRAW -> StatusNeutralGray to "D"
                            BattleResult.UNKNOWN -> StatusNeutralGray to "?"
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatBreakdownCard(single: FormatRecord, double: FormatRecord) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "배틀 포맷별 승률",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            FormatRow(label = "싱글배틀", record = single)
            Spacer(Modifier.height(6.dp))
            FormatRow(label = "더블배틀", record = double)
        }
    }
}

@Composable
private fun FormatRow(label: String, record: FormatRecord) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = "${record.wins}승 ${record.losses}패 (${record.winRatePercent}%)",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun TeamWinRateCard(teams: List<TeamWinRateItem>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "내 파티별 승률",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            teams.forEachIndexed { index, team ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = team.teamName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "${team.wins}승 ${team.losses}패 (${team.winRatePercent}%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (team.members.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            team.members.forEach { (speciesId, formId) ->
                                PokemonIcon(
                                    speciesId = speciesId,
                                    formId = formId,
                                    size = 24.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyPickWinRateCard(items: List<OpponentUsageItem>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "내 선출 포켓몬 승률 Top ${items.size.coerceAtLeast(10)}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${index + 1}.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        PokemonIcon(
                            speciesId = item.speciesId,
                            formId = item.formId,
                            contentDescription = item.displayName,
                            size = 30.dp,
                        )
                        Text(
                            text = item.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Text(
                        text = "선출 ${item.encounters}회 · 승률 ${item.winRatePercent}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun OpponentUsageCard(items: List<OpponentUsageItem>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "상대 포켓몬 조우 Top ${items.size.coerceAtLeast(10)}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            if (items.isEmpty()) {
                Text(
                    text = "상대 포켓몬이 기록된 매치가 아직 없습니다. 배틀 중 자동 인식되면 조우 횟수와 상대별 승률이 집계됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                items.forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${index + 1}. ${item.displayName}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "${item.encounters}회 · 승률 ${item.winRatePercent}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
