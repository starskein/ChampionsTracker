package com.pokechampions.tracker.core.capture

import com.pokechampions.tracker.core.model.ScreenState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 캡처 세션 실시간 통계 및 상태. UI/오버레이/알림에서 공통으로 구독합니다. */
data class CaptureStats(
    val isRunning: Boolean = false,
    val screenState: ScreenState = ScreenState.IDLE,
    val isOverlayExpanded: Boolean = false,
    val analyzedFrames: Int = 0,
    val savedFrames: Int = 0,
    val blackFrames: Int = 0,
    val captureWidth: Int = 0,
    val captureHeight: Int = 0,
    val lastSavedName: String? = null,
)

/**
 * [TrackerService] ↔ UI/오버레이 간 상태 공유 (단일 프로세스 내).
 */
object CaptureSession {

    private val _stats = MutableStateFlow(CaptureStats())
    val stats: StateFlow<CaptureStats> = _stats.asStateFlow()

    internal fun onStarted(width: Int, height: Int) {
        _stats.value = CaptureStats(
            isRunning = true,
            screenState = ScreenState.IDLE,
            captureWidth = width,
            captureHeight = height,
        )
    }

    internal fun onResized(width: Int, height: Int) {
        _stats.update { it.copy(captureWidth = width, captureHeight = height) }
    }

    fun updateScreenState(state: ScreenState) {
        _stats.update { it.copy(screenState = state) }
    }

    fun updateOverlayExpanded(expanded: Boolean) {
        _stats.update { it.copy(isOverlayExpanded = expanded) }
    }

    internal fun onFrameProcessed(isBlack: Boolean, savedName: String?) {
        _stats.update {
            it.copy(
                analyzedFrames = it.analyzedFrames + 1,
                blackFrames = it.blackFrames + if (isBlack) 1 else 0,
                savedFrames = it.savedFrames + if (savedName != null) 1 else 0,
                lastSavedName = savedName ?: it.lastSavedName,
            )
        }
    }

    internal fun onStopped() {
        _stats.update { it.copy(isRunning = false, screenState = ScreenState.IDLE) }
    }
}
