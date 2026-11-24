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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pokechampions.tracker.core.designsystem.theme.PokeBlue
import com.pokechampions.tracker.core.designsystem.theme.PokeRed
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
        PokeballIcon(modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun PokeballIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val diameter = size.minDimension
        val radius = diameter / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        // 상단 빨간 반원
        drawArc(
            color = PokeRed,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(diameter, diameter),
        )
        // 하단 흰색 반원
        drawArc(
            color = Color.White,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(diameter, diameter),
        )
        // 중앙 띠
        drawLine(
            color = Color(0xFF1C1C1E),
            start = Offset(center.x - radius, center.y),
            end = Offset(center.x + radius, center.y),
            strokeWidth = diameter * 0.14f,
        )
        // 중앙 버튼
        drawCircle(color = Color(0xFF1C1C1E), radius = radius * 0.38f, center = center)
        drawCircle(color = Color.White, radius = radius * 0.22f, center = center)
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
