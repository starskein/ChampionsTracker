package com.pokechampions.tracker.core.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pokechampions.tracker.core.designsystem.theme.PokeBlue
import com.pokechampions.tracker.core.designsystem.theme.PokeYellow
import com.pokechampions.tracker.core.designsystem.theme.StatusLoseRed
import com.pokechampions.tracker.core.designsystem.theme.StatusNeutralGray
import com.pokechampions.tracker.core.designsystem.theme.StatusWinGreen
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.ScreenState

@Composable
internal fun OverlayRoot(
    state: OverlayUiState,
    onToggleExpand: () -> Unit,
    onDrag: (dx: Float, dy: Float) -> Unit,
    onDragEnd: () -> Unit,
    onRecordResult: (BattleResult) -> Unit,
    onOpenApp: () -> Unit,
    onStopOverlay: () -> Unit,
) {
    if (state.isExpanded) {
        QuickPanel(
            state = state,
            onCollapse = onToggleExpand,
            onRecordResult = onRecordResult,
            onOpenApp = onOpenApp,
            onStopOverlay = onStopOverlay,
        )
    } else {
        OverlayBubble(
            screenState = state.screenState,
            isCapturing = state.isCapturing,
            onTap = onToggleExpand,
            onDrag = onDrag,
            onDragEnd = onDragEnd,
        )
    }
}

@Composable
private fun OverlayBubble(
    screenState: ScreenState,
    isCapturing: Boolean,
    onTap: () -> Unit,
    onDrag: (dx: Float, dy: Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val ringColor = when {
        !isCapturing -> PokeYellow
        screenState == ScreenState.TEAM_PREVIEW -> PokeBlue
        screenState == ScreenState.BATTLE -> Color(0xFFFF9500)
        screenState == ScreenState.RESULT -> StatusWinGreen
        else -> StatusNeutralGray
    }

    Box(
        modifier = Modifier
            .size(56.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(Color(0xE61C1C1E))
            .border(3.dp, ringColor, CircleShape)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    },
                )
            }
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        TrophySparkIcon(modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun TrophySparkIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val handleStroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // 상단 골드 4각 스파크
        val spark = Path().apply {
            moveTo(w * 0.50f, h * 0.04f)
            quadraticTo(w * 0.53f, h * 0.14f, w * 0.62f, h * 0.16f)
            quadraticTo(w * 0.53f, h * 0.18f, w * 0.50f, h * 0.28f)
            quadraticTo(w * 0.47f, h * 0.18f, w * 0.38f, h * 0.16f)
            quadraticTo(w * 0.47f, h * 0.14f, w * 0.50f, h * 0.04f)
            close()
        }
        drawPath(path = spark, color = Color(0xFFF5B82E))

        // 좌/우 손잡이
        val leftHandle = Path().apply {
            moveTo(w * 0.28f, h * 0.39f)
            lineTo(w * 0.12f, h * 0.39f)
            cubicTo(w * 0.10f, h * 0.56f, w * 0.19f, h * 0.67f, w * 0.35f, h * 0.69f)
        }
        val rightHandle = Path().apply {
            moveTo(w * 0.72f, h * 0.39f)
            lineTo(w * 0.88f, h * 0.39f)
            cubicTo(w * 0.90f, h * 0.56f, w * 0.81f, h * 0.67f, w * 0.65f, h * 0.69f)
        }
        drawPath(path = leftHandle, color = Color.White, style = handleStroke)
        drawPath(path = rightHandle, color = Color.White, style = handleStroke)

        // 컵 본체 + 기둥 + 받침대
        val cup = Path().apply {
            moveTo(w * 0.26f, h * 0.33f)
            lineTo(w * 0.74f, h * 0.33f)
            cubicTo(w * 0.74f, h * 0.58f, w * 0.65f, h * 0.74f, w * 0.50f, h * 0.76f)
            cubicTo(w * 0.35f, h * 0.74f, w * 0.26f, h * 0.58f, w * 0.26f, h * 0.33f)
            close()
        }
        val stem = Path().apply {
            moveTo(w * 0.45f, h * 0.73f)
            lineTo(w * 0.55f, h * 0.73f)
            lineTo(w * 0.59f, h * 0.89f)
            lineTo(w * 0.41f, h * 0.89f)
            close()
        }
        val base = Path().apply {
            moveTo(w * 0.30f, h * 0.88f)
            lineTo(w * 0.70f, h * 0.88f)
            lineTo(w * 0.72f, h * 0.95f)
            lineTo(w * 0.28f, h * 0.95f)
            close()
        }
        drawPath(path = cup, color = Color.White)
        drawPath(path = stem, color = Color.White)
        drawPath(path = base, color = Color.White)
    }
}

@Composable
private fun QuickPanel(
    state: OverlayUiState,
    onCollapse: () -> Unit,
    onRecordResult: (BattleResult) -> Unit,
    onOpenApp: () -> Unit,
    onStopOverlay: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .width(248.dp)
            .shadow(10.dp, RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 6.dp,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (state.isCapturing) StatusWinGreen else StatusNeutralGray),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.isCapturing) state.screenState.labelKo else "반자동 모드",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onCollapse, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "접기", modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "오늘 ${state.todayWins}승 ${state.todayLosses}패 · 승률 ${state.todayWinRatePercent}%",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )

            if (state.feedbackMessage != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = state.feedbackMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusWinGreen,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onRecordResult(BattleResult.WIN) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusWinGreen),
                ) {
                    Text("승리 +1", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { onRecordResult(BattleResult.LOSE) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusLoseRed),
                ) {
                    Text("패배 +1", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(onClick = onOpenApp, modifier = Modifier.weight(1f)) {
                    Text("앱 열기", style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(6.dp))
                TextButton(onClick = onStopOverlay) {
                    Text("종료", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
