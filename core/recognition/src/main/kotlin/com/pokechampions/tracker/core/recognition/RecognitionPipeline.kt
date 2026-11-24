package com.pokechampions.tracker.core.recognition

import android.graphics.Bitmap
import com.pokechampions.tracker.core.capture.CaptureSession
import com.pokechampions.tracker.core.capture.FrameProcessor
import com.pokechampions.tracker.core.common.AppDispatchers
import com.pokechampions.tracker.core.common.Dispatcher
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.model.Match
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
 * 2) RESULT 시 [MlKitResultRecognizer]로 좌측 배너 승패 판정
 * 3) BATTLE 시 우상단 상대 포켓몬 이름 OCR → [FuzzyNameMatcher] 교차 검증
 * 4) [BattleStateMachine] 전이 및 매치 종료 시 [MatchRepository] 자동 저장
 */
@Singleton
class RecognitionPipeline @Inject constructor(
    private val matchRepository: MatchRepository,
    private val speciesRepository: SpeciesRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val resultRecognizer: MlKitResultRecognizer,
    @Dispatcher(AppDispatchers.Default) defaultDispatcher: CoroutineDispatcher,
) : FrameProcessor {

    private val scope = CoroutineScope(SupervisorJob() + defaultDispatcher)
    private val stateMachine = BattleStateMachine()
    private val mutex = Mutex()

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
        val matchId = matchRepository.saveMatch(
            Match(
                sessionUuid = completed.sessionUuid,
                myTeamId = prefs.activeTeamId,
                result = completed.result,
                format = completed.format,
                startedAt = completed.startedAt,
                endedAt = completed.endedAt,
                recognitionConfidence = completed.confidence,
                opponents = completed.opponents,
            )
        )
        Timber.i(
            "Auto-saved match id=%d result=%s confidence=%.2f opponents=%d",
            matchId,
            completed.result,
            completed.confidence,
            completed.opponents.size,
        )
    }

    private suspend fun detectActiveOpponentByOcr(
        frame: Bitmap,
        nameRect: PixelRect,
        language: com.pokechampions.tracker.core.model.GameLanguage,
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
