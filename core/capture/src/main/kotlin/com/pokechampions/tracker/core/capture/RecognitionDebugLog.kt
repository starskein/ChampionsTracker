package com.pokechampions.tracker.core.capture

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 개발/디버깅용 실시간 인식 파이프라인 로그 버퍼.
 * 메모리 내 최근 [MAX_ENTRIES]줄만 유지하며, 트래커 화면에서 바로 확인·복사할 수 있습니다.
 */
object RecognitionDebugLog {

    private const val MAX_ENTRIES = 250
    private val lock = Any()
    private val buffer = ArrayDeque<String>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = _entries.asStateFlow()

    fun log(message: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "[$ts] $message"
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) buffer.removeFirst()
            buffer.addLast(line)
            _entries.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun exportText(): String = _entries.value.joinToString("\n")
}
