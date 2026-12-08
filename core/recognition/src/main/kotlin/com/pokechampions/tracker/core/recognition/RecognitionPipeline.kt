package com.pokechampions.tracker.core.recognition

import android.graphics.Bitmap
import com.pokechampions.tracker.core.capture.CaptureSession
import com.pokechampions.tracker.core.capture.FrameProcessor
import com.pokechampions.tracker.core.capture.RecognitionDebugLog
import com.pokechampions.tracker.core.common.AppDispatchers
import com.pokechampions.tracker.core.common.Dispatcher
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.data.repository.TeamRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.MyTeam
import com.pokechampions.tracker.core.model.MyTeamMember
import com.pokechampions.tracker.core.model.PokemonSpecies
import com.pokechampions.tracker.core.model.ScreenState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 실시간 캡처 프레임([Bitmap])을 받아:
 * 1) [ScreenClassifier]로 화면 상태 분류
 * 2) TEAM_PREVIEW 시:
 *    - 우측 상대 6슬롯: [IconPartyRecognizer](타입 배지 + 포켓몬 아이콘)로 6마리 식별
 *    - 좌측 내 파티 6슬롯: OCR + 아이콘 매칭 융합(닉네임 설정 시에도 아이콘으로 자동 보완) → 자동 전환/등록
 * 3) RESULT 시 [MlKitResultRecognizer]로 좌측 배너 승패 판정 → [MatchRepository] 자동 저장
 */
@Singleton
class RecognitionPipeline @Inject constructor(
    private val matchRepository: MatchRepository,
    private val speciesRepository: SpeciesRepository,
    private val teamRepository: TeamRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val resultRecognizer: MlKitResultRecognizer,
    private val iconSignatureStore: IconSignatureStore,
    @Dispatcher(AppDispatchers.Default) defaultDispatcher: CoroutineDispatcher,
) : FrameProcessor {

    private val scope = CoroutineScope(SupervisorJob() + defaultDispatcher)
    private val stateMachine = BattleStateMachine()
    private val mutex = Mutex()
    private var partySyncedInCurrentPreview = false
    private var picksRecordedInCurrentPreview = false

    override fun onFrame(frame: Bitmap, timestampMs: Long) {
        // 이전 프레임 처리 중이면 즉시 스킵 (conflate 원칙: Bitmap 대기열/메모리 누적 방지)
        if (!mutex.tryLock()) return
        val snapshot = frame.copy(Bitmap.Config.ARGB_8888, false)
        if (snapshot == null) {
            mutex.unlock()
            return
        }
        scope.launch {
            try {
                processFrameLocked(snapshot, timestampMs)
            } catch (e: Exception) {
                Timber.e(e, "processFrameLocked failed")
                RecognitionDebugLog.log("ERROR: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                snapshot.recycle()
                mutex.unlock()
            }
        }
    }

    override fun onSessionStopped() {
        scope.launch {
            mutex.withLock {
                stateMachine.reset()
                partySyncedInCurrentPreview = false
                picksRecordedInCurrentPreview = false
                CaptureSession.updateScreenState(ScreenState.IDLE)
                RecognitionDebugLog.log("SESSION STOPPED")
            }
        }
    }

    private suspend fun processFrameLocked(frame: Bitmap, timestampMs: Long) {
        val prefs = preferencesRepository.userPreferences.first()
        val rgb = frame.asRgbImage()
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(prefs.roiProfile, bounds.width, bounds.height)
        val classification = ScreenClassifier.classify(rgb, prefs.roiProfile)

        val resultPrediction = if (classification.state == ScreenState.RESULT) {
            resultRecognizer.recognizeResult(
                frame = frame,
                badgeRect = profile.myResultBadge.toPixelRect(bounds),
                oppBadgeRect = profile.oppResultBadge.toPixelRect(bounds),
            )
        } else {
            null
        }

        val prevState = stateMachine.currentState
        // 상태 전이를 먼저 실행해 IDLE → TEAM_PREVIEW 초기화 후 상대 6마리를 기록
        val update = stateMachine.onFrame(
            detectedState = classification.state,
            timestampMs = timestampMs,
            resultPrediction = resultPrediction,
        )
        CaptureSession.updateScreenState(update.currentState)
        logFrameDiagnostics(rgb, profile, bounds, classification, prevState, update.currentState, resultPrediction)

        if (classification.state == ScreenState.TEAM_PREVIEW && update.currentState != ScreenState.BATTLE) {
            handleTeamPreviewFrame(frame, rgb, profile, bounds, prefs.gameLanguage)
        } else if (update.currentState == ScreenState.TEAM_PREVIEW) {
            // '준비완료' 화면에서 하단 3마리를 선출하면 좌측 파란 비율이 낮아져 IDLE로 분류될 수 있으므로
            // TEAM_PREVIEW 상태가 유지되는 동안 선출 인식을 별도로 실행합니다.
            val canDetectReadyPicks = !picksRecordedInCurrentPreview &&
                !CaptureSession.stats.value.isOverlayExpanded &&
                IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds)
            if (canDetectReadyPicks) {
                val poolCandidates = speciesRepository.observeCurrentPoolSpecies().first()
                val signatures = iconSignatureStore.allSignatures()
                if (signatures.isNotEmpty() && poolCandidates.isNotEmpty()) {
                    detectMyPicksFromReadyScreen(frame, rgb, profile, bounds, poolCandidates, signatures)
                }
            }
        } else if (update.currentState == ScreenState.IDLE) {
            partySyncedInCurrentPreview = false
            picksRecordedInCurrentPreview = false
        }

        val completed = update.completedMatch ?: return
        partySyncedInCurrentPreview = false
        picksRecordedInCurrentPreview = false
        val latestActiveTeamId = preferencesRepository.userPreferences.first().activeTeamId
        val matchId = matchRepository.saveMatch(
            Match(
                sessionUuid = completed.sessionUuid,
                myTeamId = latestActiveTeamId,
                result = completed.result,
                format = completed.format,
                startedAt = completed.startedAt,
                endedAt = completed.endedAt,
                recognitionConfidence = completed.confidence,
                opponents = completed.opponents,
                picks = completed.picks,
            )
        )
        RecognitionDebugLog.log(
            "SAVED match#$matchId result=${completed.result} " +
                "opp=${completed.opponents.size} picks=${completed.picks.size}"
        )
        Timber.i(
            "Auto-saved match id=%d teamId=%s result=%s opponents=%d picks=%d",
            matchId,
            latestActiveTeamId,
            completed.result,
            completed.opponents.size,
            completed.picks.size,
        )
    }

    private fun logFrameDiagnostics(
        rgb: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        classification: ClassificationResult,
        prevState: ScreenState,
        nextState: ScreenState,
        pred: ResultPrediction?,
    ) {
        val resL = ScreenClassifier.measureColorRatios(rgb, profile.resultLeftBanner.toPixelRect(bounds))
        val resR = ScreenClassifier.measureColorRatios(rgb, profile.resultRightBanner.toPixelRect(bounds))
        val hasBannerHint = resL.blueRatio >= 0.35f || resR.redRatio >= 0.35f
        val stateChanged = prevState != nextState
        if (!stateChanged && classification.state == ScreenState.IDLE && !hasBannerHint) return

        val div = if (hasBannerHint || classification.state == ScreenState.RESULT) {
            ScreenClassifier.measureCenterDividerRatio(rgb, bounds)
        } else {
            0f
        }
        val myG = if (hasBannerHint || classification.state == ScreenState.RESULT) {
            ScreenClassifier.measureColorRatios(rgb, profile.myResultBadge.toPixelRect(bounds)).goldRatio
        } else {
            0f
        }
        val oppG = if (hasBannerHint || classification.state == ScreenState.RESULT) {
            ScreenClassifier.measureColorRatios(rgb, profile.oppResultBadge.toPixelRect(bounds)).goldRatio
        } else {
            0f
        }
        val predStr = pred?.let { "${it.result}(${(it.confidence * 100).toInt()}%)" } ?: "-"
        RecognitionDebugLog.log(
            "${rgb.width}x${rgb.height} cls=${classification.state} sm=$prevState->$nextState " +
                "L=${pct(resL.blueRatio)} R=${pct(resR.redRatio)} div=${pct(div)} " +
                "gL=${pct(myG)} gR=${pct(oppG)} pred=$predStr"
        )
    }

    private fun pct(v: Float): Int = (v * 100).toInt()

    private suspend fun handleTeamPreviewFrame(
        frame: Bitmap,
        rgb: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        language: GameLanguage,
    ) {
        val poolCandidates = speciesRepository.observeCurrentPoolSpecies().first()
        val signatures = iconSignatureStore.allSignatures()
        val shinySignatures = iconSignatureStore.allShinySignatures()

        // 1) 상대 파티 6마리 (타입 배지 + 일반/이로치 아이콘 매칭 — 닉네임/조기 항복 무관, 프레임 단위 원자적 갱신)
        if (signatures.isNotEmpty() && poolCandidates.isNotEmpty()) {
            val opponents = IconPartyRecognizer.identifyOpponentParty(
                image = rgb,
                profile = profile,
                bounds = bounds,
                candidates = poolCandidates,
                signatures = signatures,
                shinySignatures = shinySignatures,
            )
            if (stateMachine.recordOpponentParty(opponents)) {
                val nameMap = poolCandidates.associate { (it.speciesId to it.formId) to it.nameKo }
                val avgPct = (opponents.map { it.confidence }.average() * 100).toInt()
                val names = opponents.joinToString(",") { nameMap[it.speciesId to it.formId] ?: "#${it.speciesId}" }
                RecognitionDebugLog.log("OPP(${opponents.size}, $avgPct%): $names")
            }
        }

        // 플로팅 퀵패널이 펼쳐져 좌측 슬롯을 가리고 있으면 좌측 내 파티/선출 인식은 스킵
        if (CaptureSession.stats.value.isOverlayExpanded) return

        // 2) 내 파티 6마리 (OCR + 준비완료 화면 타입/아이콘)
        if (!partySyncedInCurrentPreview) {
            syncMyPartyFromPreview(frame, rgb, profile, bounds, language, poolCandidates, signatures)
        }

        // 3) 내 선출(3~4마리) 자동 인식 ('준비완료' 화면 좌측 밝은/연두 카드 + 순서 숫자)
        if (!picksRecordedInCurrentPreview &&
            IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds) &&
            signatures.isNotEmpty()
        ) {
            detectMyPicksFromReadyScreen(frame, rgb, profile, bounds, poolCandidates, signatures)
        }
    }

    private suspend fun detectMyPicksFromReadyScreen(
        frame: Bitmap,
        rgb: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        poolCandidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
    ) {
        val selectedSlots = MyPickRecognizer.detectSelectedSlots(rgb, bounds)
        if (selectedSlots.isEmpty()) return

        // 활성 내 파티(6마리)가 있으면 후보를 내 파티 6마리로 좁혀 동타입 오인식(에이스번→부스터, 핫삼→쏘콘 등) 방지
        val activeTeamId = preferencesRepository.userPreferences.first().activeTeamId
        val activeTeamMemberKeys = if (activeTeamId != null) {
            teamRepository.observeActiveTeams().first()
                .firstOrNull { it.id == activeTeamId }
                ?.members
                ?.map { it.speciesId to it.formId }
                ?.toSet()
                .orEmpty()
        } else {
            emptySet()
        }
        val restrictedCandidates = if (activeTeamMemberKeys.isNotEmpty()) {
            poolCandidates.filter { (it.speciesId to it.formId) in activeTeamMemberKeys }
                .ifEmpty { poolCandidates }
        } else {
            poolCandidates
        }

        val mySlots = IconPartyRecognizer.identifyMyPartyByIcons(
            image = rgb,
            profile = profile,
            bounds = bounds,
            candidates = restrictedCandidates,
            signatures = signatures,
            shinySignatures = iconSignatureStore.allShinySignatures(),
        ).associate { it.slot to it.species.speciesId }

        val orderBySlot = mutableMapOf<Int, Int>()
        selectedSlots.forEach { slot ->
            val digit = MyPickRecognizer.detectOrderDigit(rgb, slot, bounds)
                ?: resultRecognizer.recognizePickOrderDigit(frame, MyPickRecognizer.orderDigitRect(slot, bounds))
            if (digit != null) orderBySlot[slot] = digit
        }

        val picks = MyPickRecognizer.buildMyPicks(selectedSlots, mySlots, orderBySlot)
        if (picks.isNotEmpty()) {
            stateMachine.recordMyPicks(picks)
            if (picks.size >= MIN_COMPLETE_PICKS) {
                picksRecordedInCurrentPreview = true
            }
            Timber.i("Auto-detected my picks: %s", picks.map { "${it.order}:${it.speciesId}" })
            RecognitionDebugLog.log(
                "PICKS(${if (activeTeamMemberKeys.isNotEmpty()) "team6" else "pool"}): " +
                    picks.joinToString("->") { "${it.order}:${it.speciesId}" }
            )
        }
    }

    private suspend fun syncMyPartyFromPreview(
        frame: Bitmap,
        rgb: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        language: GameLanguage,
        poolCandidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
    ) {
        val isReadyLayout = IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds)
        val merged = if (isReadyLayout) {
            // '준비완료' 화면: 좌측 타입 배지 + 아이콘으로 닉네임과 무관하게 6마리 식별
            IconPartyRecognizer.identifyMyPartyByIcons(
                rgb,
                profile,
                bounds,
                poolCandidates,
                signatures,
                iconSignatureStore.allShinySignatures(),
            ).map { it.species }
        } else {
            // '준비단계' 화면: 이름 OCR로만 식별 (닉네임 등으로 6마리 미만이면 준비완료 화면에서 타입+아이콘으로 확정)
            val lines = resultRecognizer.recognizeLines(frame, profile.myPartyTextArea.toPixelRect(bounds), language)
            val allSpecies = speciesRepository.observeAllSpecies().first()
            MyPartyDetector.extractPartyFromOcrLines(lines, allSpecies, language)
        }
        // '준비단계'에서는 6마리 전원이 OCR로 읽힐 때만 확정(부분 OCR로 구 파티에 잘못 매칭되는 것 방지)
        val minRequired = if (isReadyLayout) {
            MyPartyDetector.MIN_MATCH_FOR_EXISTING_TEAM
        } else {
            MyPartyDetector.FULL_PARTY_SIZE
        }
        if (merged.size < minRequired) return

        val existingTeams = teamRepository.observeActiveTeams().first()
        val matched = MyPartyDetector.findMatchingTeam(merged, existingTeams)
        val partyNames = merged.joinToString(",") { it.nameKo }
        if (matched != null) {
            preferencesRepository.setActiveTeamId(matched.id)
            partySyncedInCurrentPreview = true
            Timber.i("Auto-selected existing team id=%d (%s)", matched.id, matched.name)
            RecognitionDebugLog.log("MY_TEAM(existing #${matched.id}): $partyNames")
        } else if (merged.size >= MyPartyDetector.FULL_PARTY_SIZE) {
            val autoName = MyPartyDetector.buildAutoTeamName(merged, language)
            val newId = teamRepository.createTeam(
                MyTeam(
                    name = autoName,
                    createdAt = System.currentTimeMillis(),
                    members = merged.take(MyPartyDetector.FULL_PARTY_SIZE).mapIndexed { idx, species ->
                        MyTeamMember(
                            slot = idx,
                            speciesId = species.speciesId,
                            formId = species.formId,
                        )
                    },
                )
            )
            preferencesRepository.setActiveTeamId(newId)
            partySyncedInCurrentPreview = true
            Timber.i("Auto-created and selected new team id=%d (%s)", newId, autoName)
            RecognitionDebugLog.log("MY_TEAM(new #$newId): $partyNames")
        }
    }

    private companion object {
        const val MIN_COMPLETE_PICKS = 3
    }
}
