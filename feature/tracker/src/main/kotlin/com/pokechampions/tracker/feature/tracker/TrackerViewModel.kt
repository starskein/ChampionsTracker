package com.pokechampions.tracker.feature.tracker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pokechampions.tracker.core.capture.CaptureSession
import com.pokechampions.tracker.core.capture.CaptureStats
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.overlay.OverlayService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID
import javax.inject.Inject

data class TrackerUiState(
    val isOverlayRunning: Boolean = false,
    val captureStats: CaptureStats = CaptureStats(),
    val saveDebugSnapshots: Boolean = false,
    val showDebugLog: Boolean = false,
    val todayWins: Int = 0,
    val todayLosses: Int = 0,
) {
    val todayWinRatePercent: Int
        get() {
            val total = todayWins + todayLosses
            return if (total == 0) 0 else (todayWins * 100) / total
        }
}

@HiltViewModel
class TrackerViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    val uiState: StateFlow<TrackerUiState> = combine(
        OverlayService.isRunning,
        CaptureSession.stats,
        preferencesRepository.userPreferences,
        matchRepository.observeMatches(),
    ) { overlayRunning, captureStats, prefs, matches ->
        val startOfDay = startOfTodayMillis()
        val todayMatches = matches.filter { (it.endedAt ?: it.startedAt) >= startOfDay }
        TrackerUiState(
            isOverlayRunning = overlayRunning,
            captureStats = captureStats,
            saveDebugSnapshots = prefs.saveDebugSnapshots,
            showDebugLog = prefs.showDebugLog,
            todayWins = todayMatches.count { it.result == BattleResult.WIN },
            todayLosses = todayMatches.count { it.result == BattleResult.LOSE },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = TrackerUiState(),
    )

    fun recordManualResult(result: BattleResult) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val activeTeamId = preferencesRepository.userPreferences.first().activeTeamId
            matchRepository.saveMatch(
                Match(
                    sessionUuid = UUID.randomUUID().toString(),
                    myTeamId = activeTeamId,
                    result = result,
                    startedAt = now,
                    endedAt = now,
                    manuallyEdited = true,
                )
            )
        }
    }

    private fun startOfTodayMillis(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
