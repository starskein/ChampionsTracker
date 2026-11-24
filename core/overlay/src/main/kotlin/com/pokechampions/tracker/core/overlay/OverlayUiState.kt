package com.pokechampions.tracker.core.overlay

import com.pokechampions.tracker.core.model.ScreenState

internal data class OverlayUiState(
    val isExpanded: Boolean = false,
    val isCapturing: Boolean = false,
    val screenState: ScreenState = ScreenState.IDLE,
    val todayWins: Int = 0,
    val todayLosses: Int = 0,
    val feedbackMessage: String? = null,
) {
    val todayWinRatePercent: Int
        get() {
            val total = todayWins + todayLosses
            return if (total == 0) 0 else (todayWins * 100) / total
        }
}
