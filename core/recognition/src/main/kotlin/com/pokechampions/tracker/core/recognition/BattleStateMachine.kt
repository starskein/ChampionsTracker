package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.OpponentPokemon
import com.pokechampions.tracker.core.model.ScreenState
import java.util.UUID

data class StateMachineConfig(
    /** 상태 전이에 필요한 연속 동일 분류 프레임 수 (디바운싱) */
    val requiredConsecutiveFrames: Int = 3,
    /** 배틀 중 기술 선택·교체·컷신 구간이 길어도 BATTLE 상태를 유지할 최대 시간 (10분) */
    val battleTimeoutMs: Long = 600_000L,
    /** 팀 프리뷰 타임아웃 (매칭 취소 등) */
    val teamPreviewTimeoutMs: Long = 180_000L,
    /** 결과 확정 후 동일 매치 중복 저장 방지 쿨다운 */
    val resultCooldownMs: Long = 10_000L,
    /** 승패 확정 최소 투표 프레임 수 */
    val minResultVotes: Int = 2,
)

data class MatchCompletedEvent(
    val sessionUuid: String,
    val result: BattleResult,
    val format: BattleFormat,
    val startedAt: Long,
    val endedAt: Long,
    val confidence: Float,
    val opponents: List<OpponentPokemon>,
)

data class StateUpdate(
    val currentState: ScreenState,
    val completedMatch: MatchCompletedEvent? = null,
)

/**
 * `IDLE → TEAM_PREVIEW → BATTLE → RESULT → IDLE` 배틀 상태 머신 (README 4.6).
 *
 * - 연속 N프레임 디바운싱으로 단일 오탐 차단
 * - 배틀 컷신 중 `IDLE` 프레임이 들어와도 [StateMachineConfig.battleTimeoutMs] 동안 `BATTLE` 유지
 * - `RESULT`에서 다중 프레임 투표로 승패 확정 후 UUID 1회 발행 + 쿨다운
 */
class BattleStateMachine(
    private val config: StateMachineConfig = StateMachineConfig(),
) {
    var currentState: ScreenState = ScreenState.IDLE
        private set

    private var pendingState: ScreenState? = null
    private var pendingCount = 0
    private var lastActiveAt = 0L
    private var matchStartedAt = 0L
    private var lastCommittedAt = Long.MIN_VALUE
    private var currentSessionUuid: String = UUID.randomUUID().toString()

    private val resultVotes = mutableListOf<ResultPrediction>()
    private val detectedOpponents = LinkedHashMap<Int, OpponentPokemon>()

    fun recordDetectedOpponent(slot: Int, opponent: OpponentPokemon) {
        val existing = detectedOpponents[slot]
        if (existing == null || opponent.confidence >= existing.confidence) {
            detectedOpponents[slot] = opponent
        }
    }

    fun onFrame(
        detectedState: ScreenState,
        timestampMs: Long,
        resultPrediction: ResultPrediction? = null,
    ): StateUpdate {
        if (detectedState != ScreenState.IDLE) {
            lastActiveAt = timestampMs
        }
        return when {
            currentState == ScreenState.RESULT -> handleResultState(timestampMs, resultPrediction)
            detectedState == ScreenState.IDLE -> handleIdleFrame(timestampMs)
            isInResultCooldown(detectedState, timestampMs) -> StateUpdate(currentState)
            else -> handleStateTransition(detectedState, timestampMs, resultPrediction)
        }
    }

    private fun handleResultState(
        timestampMs: Long,
        resultPrediction: ResultPrediction?,
    ): StateUpdate {
        if (resultPrediction != null && resultPrediction.result != BattleResult.UNKNOWN) {
            resultVotes.add(resultPrediction)
        }
        val event = tryCommitResult(timestampMs)
        if (event != null) {
            transitionTo(ScreenState.IDLE, timestampMs)
        }
        return StateUpdate(currentState, event)
    }

    private fun handleIdleFrame(timestampMs: Long): StateUpdate {
        val timeout = when (currentState) {
            ScreenState.BATTLE -> config.battleTimeoutMs
            ScreenState.TEAM_PREVIEW -> config.teamPreviewTimeoutMs
            else -> Long.MAX_VALUE
        }
        if (currentState != ScreenState.IDLE && timestampMs - lastActiveAt > timeout) {
            transitionTo(ScreenState.IDLE, timestampMs)
        }
        resetPending()
        return StateUpdate(currentState)
    }

    private fun isInResultCooldown(detectedState: ScreenState, timestampMs: Long): Boolean =
        detectedState == ScreenState.RESULT &&
            lastCommittedAt != Long.MIN_VALUE &&
            timestampMs - lastCommittedAt < config.resultCooldownMs

    private fun handleStateTransition(
        detectedState: ScreenState,
        timestampMs: Long,
        resultPrediction: ResultPrediction?,
    ): StateUpdate {
        if (detectedState == currentState) {
            resetPending()
            return StateUpdate(currentState)
        }
        if (!isValidTransition(currentState, detectedState)) {
            return StateUpdate(currentState)
        }

        if (pendingState == detectedState) {
            pendingCount++
        } else {
            pendingState = detectedState
            pendingCount = 1
        }

        if (pendingCount >= config.requiredConsecutiveFrames) {
            transitionTo(detectedState, timestampMs)
            if (currentState == ScreenState.RESULT) {
                return handleResultState(timestampMs, resultPrediction)
            }
        }
        return StateUpdate(currentState)
    }

    fun reset() {
        currentState = ScreenState.IDLE
        resetPending()
        resultVotes.clear()
        detectedOpponents.clear()
        matchStartedAt = 0L
    }

    private fun isValidTransition(from: ScreenState, to: ScreenState): Boolean = when (from) {
        ScreenState.IDLE -> to == ScreenState.TEAM_PREVIEW || to == ScreenState.BATTLE || to == ScreenState.RESULT
        ScreenState.TEAM_PREVIEW -> to == ScreenState.BATTLE || to == ScreenState.RESULT
        ScreenState.BATTLE -> to == ScreenState.RESULT || to == ScreenState.TEAM_PREVIEW
        ScreenState.RESULT -> to == ScreenState.IDLE
    }

    private fun transitionTo(next: ScreenState, timestampMs: Long) {
        if (currentState == ScreenState.IDLE && next != ScreenState.IDLE) {
            currentSessionUuid = UUID.randomUUID().toString()
            matchStartedAt = timestampMs
            // 새 TEAM_PREVIEW 시작 시에만 이전 상대 파티 초기화 (IDLE → RESULT 복구 시에는 유지)
            if (next == ScreenState.TEAM_PREVIEW) {
                detectedOpponents.clear()
            }
            resultVotes.clear()
        }
        currentState = next
        lastActiveAt = timestampMs
        resetPending()
    }

    private fun tryCommitResult(timestampMs: Long): MatchCompletedEvent? {
        if (resultVotes.size < config.minResultVotes) return null
        val grouped = resultVotes.groupBy { it.result }
        val (winnerResult, votes) = grouped.maxByOrNull { it.value.size } ?: return null
        if (votes.size < config.minResultVotes) return null

        val avgConfidence = votes.map { it.confidence }.average().toFloat()
        val started = if (matchStartedAt > 0L) matchStartedAt else timestampMs
        val event = MatchCompletedEvent(
            sessionUuid = currentSessionUuid,
            result = winnerResult,
            format = BattleFormat.SINGLE,
            startedAt = started,
            endedAt = timestampMs,
            confidence = avgConfidence,
            opponents = detectedOpponents.values.sortedBy { it.slot },
        )
        lastCommittedAt = timestampMs
        resultVotes.clear()
        detectedOpponents.clear()
        matchStartedAt = 0L
        return event
    }

    private fun resetPending() {
        pendingState = null
        pendingCount = 0
    }
}
