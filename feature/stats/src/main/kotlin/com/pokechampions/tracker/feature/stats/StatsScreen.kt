package com.pokechampions.tracker.feature.stats

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val exportStatus by viewModel.exportStatus.collectAsStateWithLifecycle()
    val detail = uiState.selectedTeamDetail

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        val teamId = detail?.teamId
        if (uri != null && teamId != null) {
            viewModel.exportTeamCsv(teamId) { content ->
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
            }
        }
    }

    if (detail != null) {
        BackHandler { viewModel.closeTeamDetail() }
        TeamStatsDetailScreen(
            detail = detail,
            exportStatus = exportStatus,
            onBack = viewModel::closeTeamDetail,
            onExportCsv = {
                exportCsvLauncher.launch(buildTeamCsvFileName(detail.teamName))
            },
            modifier = modifier,
        )
    } else {
        StatsOverviewScreen(
            uiState = uiState,
            onOpenTeam = viewModel::openTeamDetail,
            modifier = modifier,
        )
    }
}

private fun buildTeamCsvFileName(teamName: String): String {
    val sanitized = teamName
        .trim()
        .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        .trim('_')
    return if (sanitized.isEmpty()) "champions_team_matches.csv" else "champions_${sanitized}.csv"
}

@Composable
fun StatsOverviewScreen(
    uiState: StatsUiState,
    onOpenTeam: (Long) -> Unit,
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
            text = "통계",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        SummaryCard(
            title = "전체 승률 ${uiState.winRatePercent}%",
            winRatePercent = uiState.winRatePercent,
            totalMatches = uiState.totalMatches,
            wins = uiState.wins,
            losses = uiState.losses,
            single = uiState.singleRecord,
            double = uiState.doubleRecord,
            recentForm = uiState.recentForm,
        )

        TeamListCard(
            teams = uiState.teamWinRates,
            onOpenTeam = onOpenTeam,
        )
    }
}

@Composable
private fun TeamStatsDetailScreen(
    detail: TeamDetailStats,
    exportStatus: String?,
    onBack: () -> Unit,
    onExportCsv: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "뒤로가기",
                )
            }
            Text(
                text = detail.teamName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onExportCsv,
                enabled = detail.totalMatches > 0,
            ) {
                Text("CSV 내보내기")
            }
        }

        if (exportStatus != null) {
            Text(
                text = exportStatus,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        SummaryCard(
            title = "파티 승률 ${detail.winRatePercent}%",
            winRatePercent = detail.winRatePercent,
            totalMatches = detail.totalMatches,
            wins = detail.wins,
            losses = detail.losses,
            single = detail.singleRecord,
            double = detail.doubleRecord,
            recentForm = detail.recentForm,
            members = detail.members,
        )

        PokemonStatListCard(
            title = "내 선출 포켓몬 승률",
            emptyMessage = "이 파티로 기록된 선출 데이터가 아직 없습니다.",
            items = detail.myPickWinRates,
            countPrefix = "선출 ",
        )

        PokemonStatListCard(
            title = "상대하기 어려운 포켓몬",
            subtitle = "2회 이상 조우 · 승률 낮은 순 Top 10",
            emptyMessage = "2회 이상 조우한 상대 포켓몬이 아직 없습니다.",
            items = detail.opponentMatchups,
            countPrefix = "",
        )
    }
}

@Composable
private fun SummaryCard(
    title: String,
    winRatePercent: Int,
    totalMatches: Int,
    wins: Int,
    losses: Int,
    single: FormatRecord,
    double: FormatRecord,
    recentForm: List<BattleResult>,
    members: List<Pair<Int, Int>> = emptyList(),
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            if (members.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    members.forEach { (speciesId, formId) ->
                        PokemonIcon(speciesId = speciesId, formId = formId, size = 32.dp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { winRatePercent / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("총 ${totalMatches}전", style = MaterialTheme.typography.bodyMedium)
                Text("${wins}승 ${losses}패", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "싱글 ${single.wins}승 ${single.losses}패 (${single.winRatePercent}%)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "더블 ${double.wins}승 ${double.losses}패 (${double.winRatePercent}%)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (recentForm.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                RecentFormRow(recentForm = recentForm)
            }
        }
    }
}

@Composable
private fun RecentFormRow(recentForm: List<BattleResult>) {
    Text(
        text = "최근 ${recentForm.size}전",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        recentForm.forEach { result ->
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

@Composable
private fun TeamListCard(
    teams: List<TeamWinRateItem>,
    onOpenTeam: (Long) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "내 파티별 전적",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            if (teams.isEmpty()) {
                Text(
                    text = "등록된 파티가 아직 없습니다. 배틀을 진행하거나 파티 탭에서 파티를 추가해 보세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                teams.forEachIndexed { index, team ->
                    if (index > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenTeam(team.teamId) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = team.teamName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${team.wins}승 ${team.losses}패 (${team.winRatePercent}%)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (team.members.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    team.members.forEach { (speciesId, formId) ->
                                        PokemonIcon(speciesId = speciesId, formId = formId, size = 26.dp)
                                    }
                                }
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "상세 보기",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PokemonStatListCard(
    title: String,
    emptyMessage: String,
    items: List<OpponentUsageItem>,
    countPrefix: String,
    subtitle: String? = null,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (items.isEmpty()) {
                Text(
                    text = emptyMessage,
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
                            text = "${countPrefix}${item.encounters}회 · 승률 ${item.winRatePercent}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
