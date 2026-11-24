package com.pokechampions.tracker.core.capture

import android.graphics.Bitmap

/**
 * [TrackerService]가 캡처한 프레임을 [com.pokechampions.tracker.core.recognition.RecognitionPipeline]
 * 으로 전달하기 위한 경량 콜백 인터페이스 (모듈 간 순환 의존성 방지).
 */
interface FrameProcessor {
    fun onFrame(frame: Bitmap, timestampMs: Long)
    fun onSessionStopped()
}

object CapturePipelineBridge {
    @Volatile
    var processor: FrameProcessor? = null
}
