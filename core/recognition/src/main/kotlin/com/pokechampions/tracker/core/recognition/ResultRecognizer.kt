package com.pokechampions.tracker.core.recognition

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.GameLanguage
import kotlinx.coroutines.tasks.await
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

data class ResultPrediction(
    val result: BattleResult,
    val confidence: Float,
)

/**
 * 좌측 내 영역(x < 0.5) OCR 텍스트에서 승패 키워드를 추출합니다.
 */
object ResultTextParser {

    private val winKeywords = listOf("WIN", "VICTORY", "승리", "勝ち")
    private val loseKeywords = listOf("LOSE", "DEFEAT", "패배", "負け")

    fun parse(ocrText: String): ResultPrediction? {
        val normalized = ocrText.uppercase()
        val hasWin = winKeywords.any { normalized.contains(it) }
        val hasLose = loseKeywords.any { normalized.contains(it) }
        return when {
            hasWin && !hasLose -> ResultPrediction(BattleResult.WIN, 0.95f)
            hasLose && !hasWin -> ResultPrediction(BattleResult.LOSE, 0.95f)
            else -> null
        }
    }
}

/**
 * 결과 화면 좌/우 배너 ROI의 시각적 색상 특징 기반 승패 판정기.
 * - 승리 측: 황금 월계관 + 연두 WIN 텍스트 + 빨간 리본 (goldRatio >= 0.12)
 * - 패배 측: 무채색 은회색 LOSE 텍스트 (goldRatio <= 0.09, 바닥 빨간 조명과 무관)
 */
object ResultVisualClassifier {

    private const val WIN_GOLD_MIN = 0.12f
    private const val WIN_RED_MIN = 0.16f
    private const val LOSE_GOLD_MAX = 0.09f
    private const val GOLD_DIFF_MIN = 0.05f

    fun classify(image: RgbImage, myResultBadgeRect: PixelRect): ResultPrediction {
        val ratios = ScreenClassifier.measureColorRatios(image, myResultBadgeRect)
        return when {
            ratios.goldRatio >= WIN_GOLD_MIN && ratios.redRatio >= WIN_RED_MIN -> {
                val conf = (0.75f + ratios.goldRatio).coerceAtMost(0.95f)
                ResultPrediction(BattleResult.WIN, conf)
            }
            ratios.goldRatio <= LOSE_GOLD_MAX -> {
                ResultPrediction(BattleResult.LOSE, 0.78f)
            }
            else -> ResultPrediction(BattleResult.UNKNOWN, 0f)
        }
    }

    /** 좌측(나)과 우측(상대) 황금 월계관 비율을 대칭 비교해 바닥 조명의 영향을 제거합니다. */
    fun classifySymmetric(
        image: RgbImage,
        myResultBadgeRect: PixelRect,
        oppResultBadgeRect: PixelRect,
    ): ResultPrediction {
        val myRatios = ScreenClassifier.measureColorRatios(image, myResultBadgeRect)
        val oppRatios = ScreenClassifier.measureColorRatios(image, oppResultBadgeRect)
        return when {
            myRatios.goldRatio >= WIN_GOLD_MIN && myRatios.goldRatio >= oppRatios.goldRatio + GOLD_DIFF_MIN ->
                ResultPrediction(BattleResult.WIN, (0.80f + myRatios.goldRatio).coerceAtMost(0.96f))
            oppRatios.goldRatio >= WIN_GOLD_MIN && oppRatios.goldRatio >= myRatios.goldRatio + GOLD_DIFF_MIN ->
                ResultPrediction(BattleResult.LOSE, (0.80f + oppRatios.goldRatio).coerceAtMost(0.96f))
            else -> ResultPrediction(BattleResult.UNKNOWN, 0f)
        }
    }
}

/**
 * ML Kit Text Recognition v2 (Latin + Korean) 기반 ROI 전용 OCR 인식기.
 * 전체 프레임 OCR을 금지하고 크롭된 ROI 비트맵만 처리합니다 (README 4.5).
 */
@Singleton
class MlKitResultRecognizer @Inject constructor() {

    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val koreanRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    suspend fun recognizeResult(
        frame: Bitmap,
        badgeRect: PixelRect,
        oppBadgeRect: PixelRect? = null,
    ): ResultPrediction {
        val rgb = frame.asRgbImage()
        val visual = if (oppBadgeRect != null) {
            ResultVisualClassifier.classifySymmetric(rgb, badgeRect, oppBadgeRect)
        } else {
            ResultVisualClassifier.classify(rgb, badgeRect)
        }
        val cropped = cropSafely(frame, badgeRect) ?: return visual
        return try {
            val text = latinRecognizer.process(InputImage.fromBitmap(cropped, 0)).await().text
            val ocr = ResultTextParser.parse(text)
            fusePredictions(ocr, visual)
        } catch (e: Exception) {
            Timber.w(e, "ML Kit result OCR failed; falling back to visual classifier")
            visual
        } finally {
            cropped.recycle()
        }
    }

    suspend fun recognizePokemonNameText(frame: Bitmap, nameRect: PixelRect): String? {
        val cropped = cropSafely(frame, nameRect) ?: return null
        return try {
            koreanRecognizer.process(InputImage.fromBitmap(cropped, 0)).await().text
                .trim()
                .ifBlank { null }
        } catch (e: Exception) {
            Timber.w(e, "ML Kit pokemon name OCR failed")
            null
        } finally {
            cropped.recycle()
        }
    }

    suspend fun recognizeLines(
        frame: Bitmap,
        rect: PixelRect,
        language: GameLanguage,
    ): List<String> {
        val cropped = cropSafely(frame, rect) ?: return emptyList()
        val recognizer = if (language == GameLanguage.ENGLISH) latinRecognizer else koreanRecognizer
        return try {
            val visionText = recognizer.process(InputImage.fromBitmap(cropped, 0)).await()
            visionText.textBlocks
                .flatMap { it.lines }
                .sortedBy { it.boundingBox?.top ?: Int.MAX_VALUE }
                .map { it.text.trim() }
                .filter { it.isNotEmpty() }
        } catch (e: Exception) {
            Timber.w(e, "ML Kit multi-line OCR failed")
            emptyList()
        } finally {
            cropped.recycle()
        }
    }

    /** 준비완료 화면 선출 순서 숫자(1~4) 인식 */
    suspend fun recognizePickOrderDigit(frame: Bitmap, rect: PixelRect): Int? {
        val cropped = cropSafely(frame, rect) ?: return null
        return try {
            val raw = latinRecognizer.process(InputImage.fromBitmap(cropped, 0)).await().text
            raw.firstOrNull { it in '1'..'4' }?.digitToInt()
        } catch (e: Exception) {
            Timber.w(e, "ML Kit pick order digit OCR failed")
            null
        } finally {
            cropped.recycle()
        }
    }

    private fun fusePredictions(ocr: ResultPrediction?, visual: ResultPrediction): ResultPrediction = when {
        ocr != null && ocr.result == visual.result -> ResultPrediction(ocr.result, 0.99f)
        ocr != null -> ocr
        else -> visual
    }

    private fun cropSafely(bitmap: Bitmap, rect: PixelRect): Bitmap? {
        val left = rect.left.coerceIn(0, bitmap.width - 1)
        val top = rect.top.coerceIn(0, bitmap.height - 1)
        val width = rect.width.coerceAtMost(bitmap.width - left)
        val height = rect.height.coerceAtMost(bitmap.height - top)
        if (width <= 1 || height <= 1) return null
        return Bitmap.createBitmap(bitmap, left, top, width, height)
    }
}
