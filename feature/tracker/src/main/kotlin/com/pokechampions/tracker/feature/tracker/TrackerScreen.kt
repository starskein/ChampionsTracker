package com.pokechampions.tracker.feature.tracker

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pokechampions.tracker.core.capture.CaptureStats
import com.pokechampions.tracker.core.capture.FrameStore
import com.pokechampions.tracker.core.capture.RecognitionDebugLog
import com.pokechampions.tracker.core.designsystem.theme.StatusLoseRed
import com.pokechampions.tracker.core.designsystem.theme.StatusNeutralGray
import com.pokechampions.tracker.core.designsystem.theme.StatusWinGreen
import com.pokechampions.tracker.core.model.BattleResult

@Composable
fun TrackerRoute(
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onStartCapture: (saveSnapshots: Boolean) -> Unit,
    onStopCapture: () -> Unit,
    onOpenOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TrackerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    TrackerScreen(
        uiState = uiState,
        onStartOverlay = onStartOverlay,
        onStopOverlay = onStopOverlay,
        onStartCapture = { onStartCapture(BuildConfig.DEBUG && uiState.saveDebugSnapshots) },
        onStopCapture = onStopCapture,
        onRecordManual = viewModel::recordManualResult,
        onOpenOnboarding = onOpenOnboarding,
        modifier = modifier,
    )
}

@Composable
fun TrackerScreen(
    uiState: TrackerUiState,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onRecordManual: (BattleResult) -> Unit,
    onOpenOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Champions Tracker",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = onOpenOnboarding) {
                Text("권한 안내")
            }
        }

        TodaySummaryCard(
            wins = uiState.todayWins,
            losses = uiState.todayLosses,
            winRatePercent = uiState.todayWinRatePercent,
            onRecordManual = onRecordManual,
        )

        OverlayControlCard(
            isRunning = uiState.isOverlayRunning,
            onStart = onStartOverlay,
            onStop = onStopOverlay,
        )

        CaptureControlCard(
            stats = uiState.captureStats,
            saveSnapshots = BuildConfig.DEBUG && uiState.saveDebugSnapshots,
            onStart = onStartCapture,
            onStop = onStopCapture,
        )

        if (BuildConfig.DEBUG && uiState.showDebugLog) {
            DebugLogCard()
        }
    }
}

@Composable
private fun DebugLogCard() {
    val entries by RecognitionDebugLog.entries.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "개발자 인식 로그 (${entries.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row {
                    TextButton(
                        enabled = entries.isNotEmpty(),
                        onClick = {
                            clipboard.setText(AnnotatedString(RecognitionDebugLog.exportText()))
                            copied = true
                        },
                    ) {
                        Text(if (copied) "복사됨" else "복사")
                    }
                    TextButton(
                        enabled = entries.isNotEmpty(),
                        onClick = {
                            RecognitionDebugLog.clear()
                            copied = false
                        },
                    ) {
                        Text("초기화")
                    }
                }
            }
            if (entries.isEmpty()) {
                Text(
                    text = "화면 캡처 중 인식 상태·배너 비율·오류가 여기에 실시간 기록됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = entries.takeLast(80).joinToString("\n"),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TodaySummaryCard(
    wins: Int,
    losses: Int,
    winRatePercent: Int,
    onRecordManual: (BattleResult) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "오늘의 전적",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${wins}승 ${losses}패 · 승률 $winRatePercent%",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onRecordManual(BattleResult.WIN) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusWinGreen),
                ) {
                    Text("승리 +1", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { onRecordManual(BattleResult.LOSE) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusLoseRed),
                ) {
                    Text("패배 +1", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun OverlayControlCard(
    isRunning: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isActive = isRunning)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "플로팅 버블 & 퀵패널",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "게임 위에 떠 있는 버블을 탭하면 퀵패널이 열려 바로 승/패를 기록할 수 있습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            if (isRunning) {
                OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
                    Text("플로팅 위젯 중지")
                }
            } else {
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                    Text("플로팅 위젯 시작")
                }
            }
        }
    }
}

@Composable
private fun CaptureControlCard(
    stats: CaptureStats,
    saveSnapshots: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isActive = stats.isRunning)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "자동 전적 인식",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(4.dp))
            val statusSubtitle = when {
                BuildConfig.DEBUG -> "현재 상태: ${stats.screenState.labelKo} (${stats.screenState.targetFps} FPS)"
                stats.isRunning -> "현재 상태: ${stats.screenState.labelKo}"
                else -> "게임 화면에서 팀 미리보기·선출·승패를 자동으로 기록합니다."
            }
            Text(
                text = statusSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (BuildConfig.DEBUG && (stats.isRunning || stats.analyzedFrames > 0)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "분석 ${stats.analyzedFrames} · 저장 ${stats.savedFrames} · 검은 화면 ${stats.blackFrames}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (stats.captureWidth > 0) {
                    Text(
                        text = "캡처 해상도 ${stats.captureWidth} × ${stats.captureHeight}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            if (stats.isRunning) {
                OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
                    Text("자동 인식 중지")
                }
            } else {
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                    Text("자동 인식 시작")
                }
            }

            if (saveSnapshots) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "디버그 스냅샷 저장 ON · ${FrameStore.locationLabel(context)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusDot(isActive: Boolean) {
    val dotColor by animateColorAsState(
        targetValue = if (isActive) StatusWinGreen else StatusNeutralGray,
        label = "statusDot",
    )
    Box(
        modifier = Modifier
            .size(10.dp)
            .background(dotColor, CircleShape),
    )
}
