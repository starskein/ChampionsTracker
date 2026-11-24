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
import com.pokechampions.tracker.core.model.OpponentPokemon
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
 * 2) TEAM_PREVIEW 시 좌측 내 파티 6마리 OCR → 기존 파티 자동 전환 또는 신규 파티 자동 등록
 * 3) BATTLE 시 우상단 상대 포켓몬 이름 OCR → [FuzzyNameMatcher] 교차 검증
 * 4) RESULT 시 [MlKitResultRecognizer]로 좌측 배너 승패 판정 → [MatchRepository] 자동 저장
 */
@Singleton
class RecognitionPipeline @Inject constructor(
    private val matchRepository: MatchRepository,
    private val speciesRepository: SpeciesRepository,
    private val teamRepository: TeamRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val resultRecognizer: MlKitResultRecognizer,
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

        if (classification.state == ScreenState.TEAM_PREVIEW && !partySyncedInCurrentPreview) {
            syncMyPartyFromPreview(frame, profile.myPartyTextArea.toPixelRect(bounds), prefs.gameLanguage)
        } else if (classification.state != ScreenState.TEAM_PREVIEW && stateMachine.currentState == ScreenState.IDLE) {
            partySyncedInCurrentPreview = false
        }

        val resultPrediction = if (classification.state == ScreenState.RESULT) {
            resultRecognizer.recognizeResult(frame, profile.myResultBadge.toPixelRect(bounds))
        } else {
            null
        }

        if (classification.state == ScreenState.BATTLE) {
            detectActiveOpponentByOcr(frame, profile.battleOpponentName.toPixelRect(bounds), prefs.gameLanguage)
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
            "Auto-saved match id=%d teamId=%s result=%s confidence=%.2f",
            matchId,
            latestActiveTeamId,
            completed.result,
            completed.confidence,
        )
    }

    private suspend fun syncMyPartyFromPreview(
        frame: Bitmap,
        partyRect: PixelRect,
        language: GameLanguage,
    ) {
        val lines = resultRecognizer.recognizeLines(frame, partyRect, language)
        if (lines.isEmpty()) return

        val candidates = speciesRepository.observeAllSpecies().first()
        val detected = MyPartyDetector.extractPartyFromOcrLines(lines, candidates, language)
        if (detected.size < MyPartyDetector.MIN_MATCH_FOR_EXISTING_TEAM) return

        val existingTeams = teamRepository.observeActiveTeams().first()
        val matched = MyPartyDetector.findMatchingTeam(detected, existingTeams)
        if (matched != null) {
            preferencesRepository.setActiveTeamId(matched.id)
            partySyncedInCurrentPreview = true
            Timber.i("Auto-selected existing team id=%d (%s)", matched.id, matched.name)
        } else if (detected.size >= MyPartyDetector.FULL_PARTY_SIZE) {
            val autoName = MyPartyDetector.buildAutoTeamName(detected, language)
            val newId = teamRepository.createTeam(
                MyTeam(
                    name = autoName,
                    createdAt = System.currentTimeMillis(),
                    members = detected.mapIndexed { idx, species ->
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

    private suspend fun detectActiveOpponentByOcr(
        frame: Bitmap,
        nameRect: PixelRect,
        language: GameLanguage,
    ) {
        val text = resultRecognizer.recognizePokemonNameText(frame, nameRect) ?: return
        val candidates = speciesRepository.observeCurrentPoolSpecies().first()
        val matched = FuzzyNameMatcher.match(text, candidates, language) ?: return
        stateMachine.recordDetectedOpponent(
            slot = 0,
            opponent = OpponentPokemon(
                slot = 0,
                speciesId = matched.species.speciesId,
                formId = matched.species.formId,
                confidence = matched.confidence,
            ),
        )
    }
}
