package com.pokechampions.tracker.capture

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 캡처 PoC 세션 통계. UI/알림에 표시되며 FLAG_SECURE 여부 판단 근거가 됩니다. */
data class CaptureStats(
    val isRunning: Boolean = false,
    val analyzedFrames: Int = 0,
    val savedFrames: Int = 0,
    val blackFrames: Int = 0,
    val captureWidth: Int = 0,
    val captureHeight: Int = 0,
    val lastSavedName: String? = null,
)

/**
 * [TrackerService] ↔ UI 간 상태 공유 (같은 프로세스 내에서만 유효).
 * 서비스는 캡처 스레드에서 갱신하고, UI는 [stats]를 구독합니다.
 */
object CaptureSession {

    private val _stats = MutableStateFlow(CaptureStats())
    val stats: StateFlow<CaptureStats> = _stats.asStateFlow()

    /** 새 세션 시작 시 이전 통계를 초기화 */
    internal fun onStarted(width: Int, height: Int) {
        _stats.value = CaptureStats(isRunning = true, captureWidth = width, captureHeight = height)
    }

    internal fun onResized(width: Int, height: Int) {
        _stats.update { it.copy(captureWidth = width, captureHeight = height) }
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

    /** 통계는 남겨두어 세션 종료 후에도 결과를 확인할 수 있게 함 */
    internal fun onStopped() {
        _stats.update { it.copy(isRunning = false) }
    }
}
