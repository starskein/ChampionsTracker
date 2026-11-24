package com.pokechampions.tracker.core.recognition

import android.graphics.Bitmap
import com.pokechampions.tracker.core.capture.CaptureSession
import com.pokechampions.tracker.core.capture.FrameProcessor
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

    override fun onFrame(frame: Bitmap, timestampMs: Long) {
        val snapshot = frame.copy(Bitmap.Config.ARGB_8888, false) ?: return
        scope.launch {
            try {
                mutex.withLock {
                    processFrameLocked(snapshot, timestampMs)
                }
            } finally {
                snapshot.recycle()
            }
        }
    }

    override fun onSessionStopped() {
        scope.launch {
            mutex.withLock {
                stateMachine.reset()
                partySyncedInCurrentPreview = false
                CaptureSession.updateScreenState(ScreenState.IDLE)
            }
        }
    }

    private suspend fun processFrameLocked(frame: Bitmap, timestampMs: Long) {
        val prefs = preferencesRepository.userPreferences.first()
        val rgb = frame.asRgbImage()
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(prefs.roiProfile, bounds.width, bounds.height)
        val classification = ScreenClassifier.classify(rgb, prefs.roiProfile)

        if (classification.state == ScreenState.TEAM_PREVIEW) {
            handleTeamPreviewFrame(frame, rgb, profile, bounds, prefs.gameLanguage)
        } else if (stateMachine.currentState == ScreenState.IDLE) {
            partySyncedInCurrentPreview = false
        }

        val resultPrediction = if (classification.state == ScreenState.RESULT) {
            resultRecognizer.recognizeResult(frame, profile.myResultBadge.toPixelRect(bounds))
        } else {
            null
        }

        val update = stateMachine.onFrame(
            detectedState = classification.state,
            timestampMs = timestampMs,
            resultPrediction = resultPrediction,
        )
        CaptureSession.updateScreenState(update.currentState)

        val completed = update.completedMatch ?: return
        partySyncedInCurrentPreview = false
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
            )
        )
        Timber.i(
            "Auto-saved match id=%d teamId=%s result=%s opponents=%d",
            matchId,
            latestActiveTeamId,
            completed.result,
            completed.opponents.size,
        )
    }

    private suspend fun handleTeamPreviewFrame(
        frame: Bitmap,
        rgb: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        language: GameLanguage,
    ) {
        val poolCandidates = speciesRepository.observeCurrentPoolSpecies().first()
        val signatures = iconSignatureStore.allSignatures()

        // 1) 상대 파티 6마리 (타입 배지 + 아이콘 매칭 — 닉네임/조기 항복 무관)
        if (signatures.isNotEmpty() && poolCandidates.isNotEmpty()) {
            val opponents = IconPartyRecognizer.identifyOpponentParty(
                image = rgb,
                profile = profile,
                bounds = bounds,
                candidates = poolCandidates,
                signatures = signatures,
            )
            opponents.forEach { stateMachine.recordDetectedOpponent(it.slot, it) }
        }

        // 2) 내 파티 6마리 (OCR + 아이콘 매칭 융합 — 닉네임 설정 시에도 아이콘으로 보완)
        if (!partySyncedInCurrentPreview) {
            syncMyPartyFromPreview(frame, rgb, profile, bounds, language, poolCandidates, signatures)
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
        val lines = resultRecognizer.recognizeLines(frame, profile.myPartyTextArea.toPixelRect(bounds), language)
        val allSpecies = speciesRepository.observeAllSpecies().first()
        val ocrDetected = MyPartyDetector.extractPartyFromOcrLines(lines, allSpecies, language)

        val merged = mergeMyPartyOcrAndIcons(ocrDetected, rgb, profile, bounds, poolCandidates, signatures)
        if (merged.size < MyPartyDetector.MIN_MATCH_FOR_EXISTING_TEAM) return

        val existingTeams = teamRepository.observeActiveTeams().first()
        val matched = MyPartyDetector.findMatchingTeam(merged, existingTeams)
        if (matched != null) {
            preferencesRepository.setActiveTeamId(matched.id)
            partySyncedInCurrentPreview = true
            Timber.i("Auto-selected existing team id=%d (%s)", matched.id, matched.name)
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
        }
    }

    private fun mergeMyPartyOcrAndIcons(
        ocrDetected: List<PokemonSpecies>,
        rgb: RgbImage,
        profile: RoiProfile,
        bounds: PixelRect,
        poolCandidates: List<PokemonSpecies>,
        signatures: Map<Pair<Int, Int>, IconSignature>,
    ): List<PokemonSpecies> {
        if (ocrDetected.size >= MyPartyDetector.FULL_PARTY_SIZE || signatures.isEmpty()) {
            return ocrDetected
        }
        val iconMatches = IconPartyRecognizer.identifyMyPartyByIcons(
            image = rgb,
            profile = profile,
            bounds = bounds,
            candidates = poolCandidates,
            signatures = signatures,
        ).map { it.species }

        val combined = LinkedHashMap<Pair<Int, Int>, PokemonSpecies>()
        ocrDetected.forEach { combined[it.speciesId to it.formId] = it }
        iconMatches.forEach { sp ->
            if (combined.size < MyPartyDetector.FULL_PARTY_SIZE) {
                combined.putIfAbsent(sp.speciesId to sp.formId, sp)
            }
        }
        return combined.values.toList()
    }
}
