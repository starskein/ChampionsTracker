package com.pokechampions.tracker.core.capture

import android.graphics.Bitmap
import com.pokechampions.tracker.core.model.ScreenState
import kotlinx.coroutines.flow.Flow

/** 캡처 파이프라인에서 전달되는 단일 프레임 */
data class CapturedFrame(
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val bitmap: Bitmap,
)

/** Phase 3 인식 파이프라인이 구독할 프레임 소스 추상화 */
interface FrameSource {
    val frames: Flow<CapturedFrame>
}

/**
 * 화면 상태([ScreenState])에 따라 적응형 캡처 간격(ms)을 계산합니다.
 * README 3.2: IDLE 1fps → TEAM_PREVIEW 4fps → BATTLE 1fps → RESULT 4fps
 */
object AdaptiveFpsPolicy {

    private const val MILLIS_PER_SECOND = 1_000L
    const val MIN_FPS = 1
    const val MAX_FPS = 4

    fun intervalMs(state: ScreenState, maxFpsOverride: Int? = null): Long {
        val desiredFps = maxFpsOverride?.coerceIn(MIN_FPS, MAX_FPS) ?: state.targetFps
        val clampedFps = desiredFps.coerceIn(MIN_FPS, MAX_FPS)
        return MILLIS_PER_SECOND / clampedFps
    }
}
