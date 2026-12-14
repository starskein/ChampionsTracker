package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.MatchPick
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
    /** RESULT 오탐 시 다른 화면이 연속 감지되면 이전 상태로 복귀할 프레임 수 */
    val resultExitFrames: Int = 3,
    /** 활성 배틀(상대/선출 기록 완료) 중 교체/정보 화면이 TEAM_PREVIEW로 오탐되는 것을 차단할 쿨다운 (60초) */
    val battleToTeamPreviewCooldownMs: Long = 60_000L,
)

data class MatchCompletedEvent(
    val sessionUuid: String,
    val result: BattleResult,
    val format: BattleFormat,
    val startedAt: Long,
    val endedAt: Long,
    val confidence: Float,
    val opponents: List<OpponentPokemon>,
    val picks: List<MatchPick> = emptyList(),
)

data class StateUpdate(
    val currentState: ScreenState,
    val completedMatch: MatchCompletedEvent? = null,
)

/**
 * `IDLE → TEAM_PREVIEW → BATTLE → RESULT → IDLE` 배틀 상태 머신 (README 4.6).
 *
 * - 연속 N프레임 디바운싱으로 단일 오탐 차단
 * - RESULT 진입은 유효한 승/패 예측(WIN/LOSE)이 동반될 때만 허용하며, 오탐 시 이전 상태로 자동 복귀
 * - 새 TEAM_PREVIEW 진입 시(IDLE 또는 BATTLE에서) 항상 새 매치 세션 초기화
 */
class BattleStateMachine(
    private val config: StateMachineConfig = StateMachineConfig(),
) {
    var currentState: ScreenState = ScreenState.IDLE
        private set

    private var stateBeforeResult: ScreenState = ScreenState.IDLE
    private var nonResultStreak = 0
    private var pendingState: ScreenState? = null
    private var pendingCount = 0
    private var lastActiveAt = 0L
    private var lastBattleFrameAt = 0L
    private var matchStartedAt = 0L
    private var lastCommittedAt = Long.MIN_VALUE
    private var currentSessionUuid: String = UUID.randomUUID().toString()

    private val resultVotes = mutableListOf<ResultPrediction>()
    private val pendingResultVotes = mutableListOf<ResultPrediction>()
    private val detectedOpponents = LinkedHashMap<Int, OpponentPokemon>()
    private val slotVotes = Array(FULL_PARTY_SIZE) { mutableMapOf<Pair<Int, Int>, SlotVote>() }
    private var opponentPartyConfirmations = 0
    private var pendingOutlierSpecies: Set<Int> = emptySet()
    private var detectedMyPicks: List<MatchPick> = emptyList()

    private data class SlotVote(val count: Int, val confidenceSum: Float) {
        val avgConfidence: Float get() = confidenceSum / count
    }

    fun recordDetectedOpponent(slot: Int, opponent: OpponentPokemon) {
        val existing = detectedOpponents[slot]
        if (existing == null || opponent.confidence > existing.confidence) {
            detectedOpponents[slot] = opponent
        }
    }

    /**
     * 프레임 단위 전체 상대 파티(최대 6마리)를 슬롯별 다수결 투표로 집계합니다.
     * - 레이저·애니메이션이 특정 슬롯을 1~2프레임 스쳐도 나머지 다수 프레임의 정상 인식이 유지됩니다.
     * - 2프레임 이상 확인된 6마리 파티는 화면 전환·화이트 플래시 등 단일 이상 프레임에 의해 오염되지 않습니다.
     */
    fun recordOpponentParty(opponents: List<OpponentPokemon>): Boolean {
        if (opponents.isEmpty()) return false
        val currentSize = detectedOpponents.size
        val nextSpecies = opponents.map { it.speciesId }.toSet()
        val currentSpecies = detectedOpponents.values.map { it.speciesId }.toSet()
        val overlap = currentSpecies.intersect(nextSpecies).size

        if (isProtectedConfirmedParty(currentSize, overlap)) {
            val outlierRepeated = pendingOutlierSpecies.intersect(nextSpecies).size >= SAME_PARTY_OVERLAP_MIN
            if (!outlierRepeated) {
                pendingOutlierSpecies = nextSpecies
                return false
            }
            clearOpponentTracking()
        }

        if (currentSpecies.isNotEmpty() && overlap >= SAME_PARTY_OVERLAP_MIN) {
            opponentPartyConfirmations++
            pendingOutlierSpecies = emptySet()
        } else if (currentSize == 0) {
            opponentPartyConfirmations = 1
        }

        accumulateSlotVotes(opponents)
        return rebuildOpponentsFromVotes()
    }

    private fun isProtectedConfirmedParty(currentSize: Int, overlap: Int): Boolean =
        currentSize >= FULL_PARTY_SIZE &&
            opponentPartyConfirmations >= CONFIRMED_PARTY_FRAMES &&
            overlap < DISJOINT_PARTY_OVERLAP_MAX

    private fun accumulateSlotVotes(opponents: List<OpponentPokemon>) {
        opponents.forEach { opp ->
            if (opp.slot in slotVotes.indices) {
                val key = opp.speciesId to opp.formId
                val prev = slotVotes[opp.slot][key]
                slotVotes[opp.slot][key] = if (prev == null) {
                    SlotVote(1, opp.confidence)
                } else {
                    SlotVote(prev.count + 1, prev.confidenceSum + opp.confidence)
                }
            }
        }
    }

    private fun rebuildOpponentsFromVotes(): Boolean {
        val rankedPerSlot = slotVotes.mapIndexedNotNull { slot, votes ->
            if (votes.isEmpty()) return@mapIndexedNotNull null
            val sorted = votes.entries.sortedWith(
                compareByDescending<Map.Entry<Pair<Int, Int>, SlotVote>> { it.value.count }
                    .thenByDescending { it.value.avgConfidence },
            )
            slot to sorted
        }.sortedWith(
            compareByDescending<Pair<Int, List<Map.Entry<Pair<Int, Int>, SlotVote>>>> { it.second.first().value.count }
                .thenByDescending { it.second.first().value.avgConfidence },
        )

        val usedSpeciesIds = mutableSetOf<Int>()
        val rebuilt = LinkedHashMap<Int, OpponentPokemon>()
        for ((slot, entries) in rankedPerSlot) {
            val pick = entries.firstOrNull { it.key.first !in usedSpeciesIds } ?: entries.first()
            usedSpeciesIds.add(pick.key.first)
            rebuilt[slot] = OpponentPokemon(
                slot = slot,
                speciesId = pick.key.first,
                formId = pick.key.second,
                confidence = pick.value.avgConfidence,
            )
        }

        val changed = rebuilt.size != detectedOpponents.size ||
            rebuilt.any { (slot, opp) ->
                val prev = detectedOpponents[slot]
                prev == null || prev.speciesId != opp.speciesId || prev.formId != opp.formId
            }
        detectedOpponents.clear()
        rebuilt.entries.sortedBy { it.key }.forEach { (slot, opp) -> detectedOpponents[slot] = opp }
        return changed
    }

    private fun clearOpponentTracking() {
        detectedOpponents.clear()
        slotVotes.forEach { it.clear() }
        opponentPartyConfirmations = 0
        pendingOutlierSpecies = emptySet()
    }

    fun recordMyPicks(picks: List<MatchPick>) {
        if (picks.size >= detectedMyPicks.size) {
            detectedMyPicks = picks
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
        if (detectedState == ScreenState.BATTLE) {
            lastBattleFrameAt = timestampMs
        }
        return when {
            currentState == ScreenState.RESULT ->
                handleResultState(detectedState, timestampMs, resultPrediction)
            detectedState == ScreenState.IDLE -> handleIdleFrame(timestampMs)
            isInResultCooldown(detectedState, timestampMs) -> StateUpdate(currentState)
            else -> handleStateTransition(detectedState, timestampMs, resultPrediction)
        }
    }

    private fun handleResultState(
        detectedState: ScreenState,
        timestampMs: Long,
        resultPrediction: ResultPrediction?,
    ): StateUpdate {
        if (detectedState != ScreenState.RESULT) {
            nonResultStreak++
            if (nonResultStreak >= config.resultExitFrames) {
                // RESULT 오탐 또는 결과 화면 이탈 시 이전 상태(BATTLE/IDLE)로 복귀
                resultVotes.clear()
                nonResultStreak = 0
                currentState = stateBeforeResult
                lastActiveAt = timestampMs
                resetPending()
            }
            return StateUpdate(currentState)
        }

        nonResultStreak = 0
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
        val isUnconfirmedResult = detectedState == ScreenState.RESULT &&
            (resultPrediction == null || resultPrediction.result == BattleResult.UNKNOWN)
        if (
            detectedState == currentState ||
            isUnconfirmedResult ||
            isRecentBattleFalsePreview(detectedState, timestampMs)
        ) {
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
            pendingResultVotes.clear()
        }
        if (detectedState == ScreenState.RESULT && resultPrediction != null) {
            pendingResultVotes.add(resultPrediction)
        }

        if (pendingCount >= requiredTransitionFrames(detectedState)) {
            val carriedVotes = if (detectedState == ScreenState.RESULT && pendingResultVotes.size > 1) {
                pendingResultVotes.dropLast(1)
            } else {
                emptyList()
            }
            transitionTo(detectedState, timestampMs)
            if (currentState == ScreenState.RESULT) {
                resultVotes.addAll(carriedVotes)
                return handleResultState(detectedState, timestampMs, resultPrediction)
            }
        }
        return StateUpdate(currentState)
    }

    private fun isRecentBattleFalsePreview(detectedState: ScreenState, timestampMs: Long): Boolean {
        val hasRecordedMatchData = detectedOpponents.isNotEmpty() || detectedMyPicks.isNotEmpty()
        return currentState == ScreenState.BATTLE &&
            detectedState == ScreenState.TEAM_PREVIEW &&
            hasRecordedMatchData &&
            timestampMs - lastBattleFrameAt < config.battleToTeamPreviewCooldownMs
    }

    private fun requiredTransitionFrames(detectedState: ScreenState): Int {
        val isFast = (currentState == ScreenState.TEAM_PREVIEW && detectedState == ScreenState.BATTLE) ||
            (currentState == ScreenState.BATTLE && detectedState == ScreenState.RESULT)
        return if (isFast) config.requiredConsecutiveFrames.coerceAtMost(2) else config.requiredConsecutiveFrames
    }

    fun reset() {
        currentState = ScreenState.IDLE
        stateBeforeResult = ScreenState.IDLE
        nonResultStreak = 0
        resetPending()
        resultVotes.clear()
        clearOpponentTracking()
        detectedMyPicks = emptyList()
        matchStartedAt = 0L
        lastBattleFrameAt = 0L
    }

    private fun isValidTransition(from: ScreenState, to: ScreenState): Boolean = when (from) {
        ScreenState.IDLE -> to == ScreenState.TEAM_PREVIEW || to == ScreenState.BATTLE || to == ScreenState.RESULT
        ScreenState.TEAM_PREVIEW -> to == ScreenState.BATTLE || to == ScreenState.RESULT
        ScreenState.BATTLE -> to == ScreenState.RESULT || to == ScreenState.TEAM_PREVIEW
        ScreenState.RESULT -> to == ScreenState.IDLE
    }

    private fun transitionTo(next: ScreenState, timestampMs: Long) {
        if (next == ScreenState.RESULT) {
            stateBeforeResult = currentState
            nonResultStreak = 0
            resultVotes.clear()
        } else if (next == ScreenState.TEAM_PREVIEW || (currentState == ScreenState.IDLE && next != ScreenState.IDLE)) {
            currentSessionUuid = UUID.randomUUID().toString()
            matchStartedAt = timestampMs
            if (next == ScreenState.TEAM_PREVIEW) {
                clearOpponentTracking()
                detectedMyPicks = emptyList()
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
        val detectedFormat = if (detectedMyPicks.size >= DOUBLE_PICK_COUNT) {
            BattleFormat.DOUBLE
        } else {
            BattleFormat.SINGLE
        }
        val event = MatchCompletedEvent(
            sessionUuid = currentSessionUuid,
            result = winnerResult,
            format = detectedFormat,
            startedAt = started,
            endedAt = timestampMs,
            confidence = avgConfidence,
            opponents = detectedOpponents.values.sortedBy { it.slot },
            picks = detectedMyPicks,
        )
        lastCommittedAt = timestampMs
        resultVotes.clear()
        clearOpponentTracking()
        detectedMyPicks = emptyList()
        matchStartedAt = 0L
        return event
    }

    private fun resetPending() {
        pendingState = null
        pendingCount = 0
        pendingResultVotes.clear()
    }

    private companion object {
        const val DOUBLE_PICK_COUNT = 4
        const val FULL_PARTY_SIZE = 6
        const val CONFIRMED_PARTY_FRAMES = 2
        const val SAME_PARTY_OVERLAP_MIN = 4
        const val DISJOINT_PARTY_OVERLAP_MAX = 3
    }
}
