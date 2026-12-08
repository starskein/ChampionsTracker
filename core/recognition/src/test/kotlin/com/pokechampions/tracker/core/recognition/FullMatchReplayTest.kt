package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.PokemonSpecies
import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.ScreenState
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 폰에서 수집한 전체 매치 디버그 스냅샷 시퀀스(local-replays/)를 시간순으로
 * 실제 인식 파이프라인(ScreenClassifier → BattleStateMachine → IconPartyRecognizer
 * → MyPickRecognizer → ResultVisualClassifier)에 흘려보내는 오프라인 E2E 리플레이 테스트.
 *
 * CI 등 로컬 리플레이가 없는 환경에서는 Assume으로 자동 스킵됩니다.
 */
class FullMatchReplayTest {

    private class ArrayRgbImage(
        override val width: Int,
        override val height: Int,
        private val pixels: IntArray,
    ) : RgbImage {
        override fun getRgb(x: Int, y: Int): Int =
            pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)] and 0x00FFFFFF
    }

    private fun readImage(file: File): RgbImage {
        val imageIo = Class.forName("javax.imageio.ImageIO")
        val buffered = imageIo.getMethod("read", File::class.java).invoke(null, file)!!
        val cls = buffered.javaClass
        val w = cls.getMethod("getWidth").invoke(buffered) as Int
        val h = cls.getMethod("getHeight").invoke(buffered) as Int
        val pixels = IntArray(w * h)
        val intType = Int::class.javaPrimitiveType
        cls.getMethod("getRGB", intType, intType, intType, intType, IntArray::class.java, intType, intType)
            .invoke(buffered, 0, 0, w, h, pixels, 0, w)
        return ArrayRgbImage(w, h, pixels)
    }

    private fun parseTimestampMs(filename: String, fallbackMs: Long): Long {
        val match = Regex("""pct_(\d{8}_\d{6})_(\d{3})\.jpg""").find(filename) ?: return fallbackMs
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        val base = sdf.parse(match.groupValues[1])?.time ?: return fallbackMs
        return base + match.groupValues[2].toLong()
    }

    private fun loadChampionsPoolSpecies(): List<PokemonSpecies> {
        val file = File("../database/src/main/assets/databases/species_seed.csv")
        return file.readLines(Charsets.UTF_8)
            .drop(1)
            .mapNotNull { line ->
                val p = line.split(",")
                if (p.size < 9 || p[8] != "1") return@mapNotNull null
                PokemonSpecies(p[0].toInt(), p[1].toInt(), p[2], p[3], p[4], p[5], p[6].ifBlank { null }, p[7], true)
            }
    }

    @Test
    fun `replays full 16x9 match sequence end-to-end with 6 opponents, 3 picks, and WIN`() {
        val replayDir = File("../../local-replays/match_16x9")
        val frames = replayDir.listFiles { f -> f.extension == "jpg" }?.sortedBy { it.name }.orEmpty()
        assumeTrue("Local 16:9 replay dataset not present", frames.isNotEmpty())

        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val myTeam6Ids = setOf(908, 381, 373, 485, 768, 730)
        val myTeam6 = pool.filter { it.speciesId in myTeam6Ids && it.formId == 0 }
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        val sm = BattleStateMachine()
        val committed = mutableListOf<MatchCompletedEvent>()
        var picksRecorded = false
        var fallbackTs = 1_000L

        frames.forEach { file ->
            val ts = parseTimestampMs(file.name, fallbackTs)
            fallbackTs = ts + 500L
            val rgb = readImage(file)
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val cls = ScreenClassifier.classify(rgb, RoiProfileType.AUTO)
            val pred = if (cls.state == ScreenState.RESULT) {
                ResultVisualClassifier.classifySymmetric(
                    rgb,
                    profile.myResultBadge.toPixelRect(bounds),
                    profile.oppResultBadge.toPixelRect(bounds),
                )
            } else {
                null
            }

            val prev = sm.currentState
            val update = sm.onFrame(cls.state, ts, pred)
            if (prev != update.currentState) {
                println("[${file.name}] ${rgb.width}x${rgb.height} cls=${cls.state} sm=$prev->${update.currentState} pred=$pred")
            }

            if (cls.state == ScreenState.TEAM_PREVIEW && update.currentState != ScreenState.BATTLE) {
                val opps = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
                if (sm.recordOpponentParty(opps)) {
                    val oppNames = opps.joinToString(",") { nameByKey[it.speciesId to it.formId] ?: "#${it.speciesId}" }
                    println("[${file.name}] OPP(${opps.size}): $oppNames")
                }
            }
            val shouldDetectPicks = !picksRecorded &&
                update.currentState == ScreenState.TEAM_PREVIEW &&
                IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds)
            if (shouldDetectPicks) {
                val selected = MyPickRecognizer.detectSelectedSlots(rgb, bounds)
                if (selected.isNotEmpty()) {
                    val myBySlot = IconPartyRecognizer.identifyMyPartyByIcons(rgb, profile, bounds, myTeam6, signatures)
                        .associate { it.slot to it.species.speciesId }
                    val orderBySlot = selected.mapNotNull { slot ->
                        MyPickRecognizer.detectOrderDigit(rgb, slot, bounds)?.let { slot to it }
                    }.toMap()
                    val picks = MyPickRecognizer.buildMyPicks(selected, myBySlot, orderBySlot)
                    if (picks.size >= 3) {
                        sm.recordMyPicks(picks)
                        picksRecorded = true
                        println("[${file.name}] PICKS: ${picks.joinToString("->") { "${it.order}:${it.speciesId}" }}")
                    }
                }
            } else if (update.currentState == ScreenState.IDLE) {
                picksRecorded = false
            }

            update.completedMatch?.let {
                committed.add(it)
                picksRecorded = false
                println("[${file.name}] COMMITTED: result=${it.result} opp=${it.opponents.map { o -> o.speciesId }} picks=${it.picks.map { p -> "${p.order}:${p.speciesId}" }}")
            }
        }

        println("Total frames replayed: ${frames.size}, committed matches: ${committed.size}")
        assertEquals("Expected exactly 1 committed match", 1, committed.size)
        val match = committed.single()
        assertEquals(BattleResult.WIN, match.result)
        assertEquals(listOf(450, 38, 978, 485, 381, 768), match.opponents.map { it.speciesId })
        assertEquals(listOf(768, 485, 908), match.picks.map { it.speciesId })
        assertEquals(listOf(1, 2, 3), match.picks.map { it.order })
    }

    @Test
    fun `replays full double battle sequence end-to-end with 6 opponents, 4 picks, and WIN`() {
        val replayDir = File("../../local-replays/match_double")
        val frames = replayDir.listFiles { f -> f.extension == "jpg" }?.sortedBy { it.name }.orEmpty()
        assumeTrue("Local double battle replay dataset not present", frames.isNotEmpty())

        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val myTeam6Ids = setOf(908, 381, 373, 485, 768, 730)
        val myTeam6 = pool.filter { it.speciesId in myTeam6Ids && it.formId == 0 }
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        val sm = BattleStateMachine()
        val committed = mutableListOf<MatchCompletedEvent>()
        var picksRecorded = false
        var fallbackTs = 1_000L

        frames.forEach { file ->
            val ts = parseTimestampMs(file.name, fallbackTs)
            fallbackTs = ts + 500L
            val rgb = readImage(file)
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val cls = ScreenClassifier.classify(rgb, RoiProfileType.AUTO)
            val pred = if (cls.state == ScreenState.RESULT) {
                ResultVisualClassifier.classifySymmetric(
                    rgb,
                    profile.myResultBadge.toPixelRect(bounds),
                    profile.oppResultBadge.toPixelRect(bounds),
                )
            } else {
                null
            }

            val prev = sm.currentState
            val update = sm.onFrame(cls.state, ts, pred)
            if (prev != update.currentState || cls.state == ScreenState.RESULT) {
                println("[DBL ${file.name}] cls=${cls.state} sm=$prev->${update.currentState} pred=$pred")
            }

            if (cls.state == ScreenState.TEAM_PREVIEW && update.currentState != ScreenState.BATTLE) {
                val opps = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
                if (sm.recordOpponentParty(opps)) {
                    val oppNames = opps.joinToString(",") { nameByKey[it.speciesId to it.formId] ?: "#${it.speciesId}" }
                    println("[DBL ${file.name}] OPP(${opps.size}): $oppNames")
                }
            }
            val shouldDetectPicks = !picksRecorded &&
                update.currentState == ScreenState.TEAM_PREVIEW &&
                IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds)
            if (shouldDetectPicks) {
                val selected = MyPickRecognizer.detectSelectedSlots(rgb, bounds)
                if (selected.isNotEmpty()) {
                    val myBySlot = IconPartyRecognizer.identifyMyPartyByIcons(rgb, profile, bounds, myTeam6, signatures)
                        .associate { it.slot to it.species.speciesId }
                    val orderBySlot = selected.mapNotNull { slot ->
                        MyPickRecognizer.detectOrderDigit(rgb, slot, bounds)?.let { slot to it }
                    }.toMap()
                    val picks = MyPickRecognizer.buildMyPicks(selected, myBySlot, orderBySlot)
                    if (picks.size >= 3) {
                        sm.recordMyPicks(picks)
                        picksRecorded = true
                        println("[DBL ${file.name}] PICKS(selected=$selected orders=$orderBySlot): ${picks.joinToString("->") { "${it.order}:${it.speciesId}" }}")
                    }
                }
            } else if (update.currentState == ScreenState.IDLE) {
                picksRecorded = false
            }

            update.completedMatch?.let {
                committed.add(it)
                picksRecorded = false
                println("[DBL ${file.name}] COMMITTED: format=${it.format} result=${it.result} opp=${it.opponents.map { o -> o.speciesId }} picks=${it.picks.map { p -> "${p.order}:${p.speciesId}" }}")
            }
        }

        println("Total double frames replayed: ${frames.size}, committed matches: ${committed.size}")
        assertEquals("Expected exactly 1 committed double match", 1, committed.size)
        val match = committed.single()
        assertEquals(com.pokechampions.tracker.core.model.BattleFormat.DOUBLE, match.format)
        assertEquals(BattleResult.WIN, match.result)
        assertEquals(listOf(25, 983, 94, 445, 130, 184), match.opponents.map { it.speciesId })
        assertEquals(listOf(768, 730, 381, 485), match.picks.map { it.speciesId })
        assertEquals(listOf(1, 2, 3, 4), match.picks.map { it.order })
    }
}
