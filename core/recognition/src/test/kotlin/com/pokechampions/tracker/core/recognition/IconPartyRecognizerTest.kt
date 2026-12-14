package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.PokemonSpecies
import com.pokechampions.tracker.core.model.RoiProfileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 실제 Phase 0 팀 프리뷰 샘플 4장(준비단계 1~2, 준비완료 1~2)에 대해
 * - 준비단계/준비완료 자동 레이아웃 판별
 * - 상대 파티 6마리 (타입 배지 + 아이콘)
 * - 내 파티 6마리 (준비완료: 타입 배지 + 아이콘, 준비단계: 아이콘)
 * 인식 결과를 출력 및 검증하는 회귀 테스트.
 */
class IconPartyRecognizerTest {

    private class ArrayRgbImage(
        override val width: Int,
        override val height: Int,
        private val pixels: IntArray,
    ) : RgbImage {
        override fun getRgb(x: Int, y: Int): Int =
            pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)] and 0x00FFFFFF
    }

    private fun readPng(file: File): RgbImage {
        assertTrue("Sample not found: ${file.absolutePath}", file.exists())
        val imageIo = Class.forName("javax.imageio.ImageIO")
        val buffered = imageIo.getMethod("read", File::class.java).invoke(null, file)
        assertNotNull(buffered)
        val cls = buffered!!.javaClass
        val w = cls.getMethod("getWidth").invoke(buffered) as Int
        val h = cls.getMethod("getHeight").invoke(buffered) as Int
        val pixels = IntArray(w * h)
        val intType = Int::class.javaPrimitiveType
        cls.getMethod("getRGB", intType, intType, intType, intType, IntArray::class.java, intType, intType)
            .invoke(buffered, 0, 0, w, h, pixels, 0, w)
        return ArrayRgbImage(w, h, pixels)
    }

    private fun loadChampionsPoolSpecies(): List<PokemonSpecies> {
        val file = File("../database/src/main/assets/databases/species_seed.csv")
        assertTrue("species_seed.csv not found at ${file.absolutePath}", file.exists())
        return file.readLines(Charsets.UTF_8)
            .drop(1)
            .mapNotNull { line ->
                val p = line.split(",")
                if (p.size < 9 || p[8] != "1") return@mapNotNull null
                PokemonSpecies(
                    speciesId = p[0].toInt(),
                    formId = p[1].toInt(),
                    nameKo = p[2],
                    nameEn = p[3],
                    nameJa = p[4],
                    type1 = p[5],
                    type2 = p[6].ifBlank { null },
                    iconAsset = p[7],
                    inCurrentPool = true,
                )
            }
    }

    @Test
    fun `classifies all 10 opponent type badges on real team preview sample`() {
        val rgb = readPng(File("../../samples/team-preview/매칭완료_준비단계_1.png"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

        val expected = listOf(
            setOf("DRAGON", "FLYING"),
            setOf("STEEL", "GHOST"),
            setOf("NORMAL"),
            setOf("GROUND"),
            setOf("POISON", "WATER"),
            setOf("DARK", "STEEL"),
        )

        profile.opponentSlotRois.forEachIndexed { slot, roi ->
            val t1 = TypeBadgeClassifier.classify(rgb, roi.type1.toPixelRect(bounds))
            val t2 = TypeBadgeClassifier.classify(rgb, roi.type2.toPixelRect(bounds))
            assertEquals("Slot $slot type mismatch", expected[slot], setOfNotNull(t1, t2))
        }
    }

    @Test
    fun `identifies both parties across all 4 team preview samples`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        assertTrue("Signature DB missing at ${sigFile.absolutePath}", sigFile.exists())
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        val expectedMyIds = listOf(1018, 186, 260, 815, 445, 212)
        val expectedOppIds = listOf(373, 1000, 428, 450, 748, 983)

        val sampleFiles = listOf(
            "매칭완료_준비단계_1.png" to false,
            "매칭완료_준비단계_2.png" to false,
            "매칭완료_준비완료_1.png" to true,
            "매칭완료_준비완료_2.png" to true,
        )

        sampleFiles.forEach { (filename, expectedReady) ->
            val rgb = readPng(File("../../samples/team-preview/$filename"))
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

            val isReady = IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds)
            assertEquals("Layout detection mismatch on $filename", expectedReady, isReady)

            val opponents = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
            val myByIcons = IconPartyRecognizer.identifyMyPartyByIcons(rgb, profile, bounds, pool, signatures)

            val oppCorrect = opponents.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
            val myCorrect = myByIcons.count { p -> expectedMyIds.getOrNull(p.slot) == p.species.speciesId }

            val oppStr = opponents.joinToString(", ") {
                "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
            }
            val myStr = myByIcons.joinToString(", ") {
                "${it.species.nameKo}(${(it.confidence * 100).toInt()}%)"
            }
            println("[$filename] layout=${if (isReady) "READY" else "SELECT"}")
            println("  MY  ($myCorrect/6): $myStr")
            println("  OPP ($oppCorrect/6): $oppStr")

            assertEquals("Expected 6 opponents on $filename", 6, opponents.size)
            assertTrue("Opponent accuracy too low on $filename: $oppCorrect/6 ($oppStr)", oppCorrect >= 4)
            if (isReady) {
                assertTrue("Ready-state MY party accuracy too low on $filename: $myCorrect/6 ($myStr)", myCorrect >= 4)
            }
        }
    }

    @Test
    fun `identifies opponent party on ready sample 3 with overlay covering left side`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        val rgb = readPng(File("../../samples/team-preview/매칭완료_준비완료_3.jpg"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
        val isReady = IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds)
        val opponents = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)

        val expectedOppIds = listOf(970, 637, 1000, 812, 768, 730)
        val oppCorrect = opponents.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
        val oppStr = opponents.joinToString(", ") {
            "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
        }
        val slots = if (isReady) profile.readyOpponentSlotRois else profile.opponentSlotRois
        val typesStr = slots.mapIndexed { idx, s ->
            val r1 = s.type1.toPixelRect(bounds)
            val r2 = s.type2.toPixelRect(bounds)
            val t1 = TypeBadgeClassifier.classify(rgb, r1, isLeftCard = false)
            val t2 = TypeBadgeClassifier.classify(rgb, r2, isLeftCard = false)
            val c1 = TypeBadgeClassifier.measureAverageColor(rgb, r1, isLeftCard = false)
            val c2 = TypeBadgeClassifier.measureAverageColor(rgb, r2, isLeftCard = false)
            "$idx:[$t1$c1, $t2$c2]"
        }.joinToString(" | ")
        println("[매칭완료_준비완료_3.jpg] bounds=$bounds isReady=$isReady types=$typesStr")
        println("  OPP ($oppCorrect/6): $oppStr")

        assertEquals(6, opponents.size)
        assertTrue("Opponent accuracy too low on 매칭완료_준비완료_3.jpg: $oppCorrect/6 ($oppStr) types=$typesStr", oppCorrect >= 5)
    }

    @Test
    fun `identifies opponent party with ICE FIGHTING ELECTRIC badges on select sample 3`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        val rgb = readPng(File("../../samples/team-preview/매칭완료_준비단계_3.jpg"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
        val isReady = IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds)
        assertEquals("Expected SELECT layout on 매칭완료_준비단계_3.jpg", false, isReady)

        val opponents = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
        // 실제 상대: 한카리아스(445), 따라큐(778), 드닐레이브(998), 누리레느(730), 번치코(257), 스트린더(849)
        val expectedOppIds = listOf(445, 778, 998, 730, 257, 849)
        val oppCorrect = opponents.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
        val oppStr = opponents.joinToString(", ") {
            "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
        }
        val typesStr = profile.opponentSlotRois.mapIndexed { idx, s ->
            val r1 = s.type1.toPixelRect(bounds)
            val r2 = s.type2.toPixelRect(bounds)
            val t1 = TypeBadgeClassifier.classify(rgb, r1, isLeftCard = false)
            val t2 = TypeBadgeClassifier.classify(rgb, r2, isLeftCard = false)
            val c1 = TypeBadgeClassifier.measureAverageColor(rgb, r1, isLeftCard = false)
            val c2 = TypeBadgeClassifier.measureAverageColor(rgb, r2, isLeftCard = false)
            "$idx:[$t1$c1, $t2$c2]"
        }.joinToString(" | ")
        println("[매칭완료_준비단계_3.jpg] OPP ($oppCorrect/6): $oppStr")
        println("  types=$typesStr")

        assertEquals(6, opponents.size)
        assertTrue("Opponent accuracy too low on 매칭완료_준비단계_3.jpg: $oppCorrect/6 ($oppStr) types=$typesStr", oppCorrect >= 5)
    }

    @Test
    fun `identifies opponent party with Staraptor and Pelipper on sample 4`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        // 실제 상대: 패리퍼(279), 대짱이(260), 브리두라스(1018), 찌르호크(398), 따라큐(778), 샤로다(497)
        val expectedOppIds = listOf(279, 260, 1018, 398, 778, 497)

        val selectRgb = readPng(File("../../samples/team-preview/매칭완료_준비단계_4.jpg"))
        val selectBounds = LetterboxDetector.detectGameBounds(selectRgb)
        val selectProfile = RoiProfiles.resolve(RoiProfileType.AUTO, selectBounds.width, selectBounds.height)
        val selectOpps = IconPartyRecognizer.identifyOpponentParty(
            selectRgb, selectProfile, selectBounds, pool, signatures,
        )
        val selectCorrect = selectOpps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
        val selectStr = selectOpps.joinToString(", ") {
            "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
        }
        println("[매칭완료_준비단계_4.jpg] OPP ($selectCorrect/6): $selectStr")
        assertEquals("Expected Pelipper(279) at slot 0 on select 4 ($selectStr)", 279, selectOpps[0].speciesId)
        assertTrue("Opponent accuracy too low on select 4: $selectCorrect/6 ($selectStr)", selectCorrect >= 5)

        val readyRgb = readPng(File("../../samples/team-preview/매칭완료_준비완료_4.jpg"))
        val readyBounds = LetterboxDetector.detectGameBounds(readyRgb)
        val readyProfile = RoiProfiles.resolve(RoiProfileType.AUTO, readyBounds.width, readyBounds.height)
        val readyOpps = IconPartyRecognizer.identifyOpponentParty(
            readyRgb, readyProfile, readyBounds, pool, signatures,
        )
        val readyCorrect = readyOpps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
        val readyStr = readyOpps.joinToString(", ") {
            "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
        }
        println("[매칭완료_준비완료_4.jpg] OPP ($readyCorrect/6): $readyStr")
        assertEquals("Expected Staraptor(398) at slot 3 on ready 4 ($readyStr)", 398, readyOpps[3].speciesId)
        assertEquals("Expected 6/6 on ready 4 ($readyStr)", 6, readyCorrect)

        // 내 파티 슬롯 4(라티오스) 에스퍼(PSYCHIC) 배지 검증
        val latiosType2 = TypeBadgeClassifier.classify(
            readyRgb,
            readyProfile.readyMyPartySlotRois[4].type2.toPixelRect(readyBounds),
            isLeftCard = true,
        )
        assertEquals("Expected PSYCHIC badge on Latios", "PSYCHIC", latiosType2)
    }

    @Test
    fun `identifies Palafin and Regieleki instead of Rainy Castform and Pikachu on sample 5`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        // 실제 상대: 돌핀맨(964), 라우드본(911), 라티오스(381), 레지에레키(894), 갑주무사(768), 따라큐(778)
        val expectedOppIds = listOf(964, 911, 381, 894, 768, 778)

        val selectRgb = readPng(File("../../samples/team-preview/매칭완료_준비단계_5.jpg"))
        val selectBounds = LetterboxDetector.detectGameBounds(selectRgb)
        val selectProfile = RoiProfiles.resolve(RoiProfileType.AUTO, selectBounds.width, selectBounds.height)
        val selectOpps = IconPartyRecognizer.identifyOpponentParty(
            selectRgb, selectProfile, selectBounds, pool, signatures,
        )
        val selectCorrect = selectOpps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
        val selectStr = selectOpps.joinToString(", ") {
            "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
        }
        println("[매칭완료_준비단계_5.jpg] OPP ($selectCorrect/6): $selectStr")
        assertEquals("Expected Palafin(964) at slot 0 on select 5 ($selectStr)", 964, selectOpps[0].speciesId)
        assertEquals("Expected Regieleki(894) at slot 3 on select 5 ($selectStr)", 894, selectOpps[3].speciesId)
        assertEquals("Expected 6/6 on select 5 ($selectStr)", 6, selectCorrect)

        val readyRgb = readPng(File("../../samples/team-preview/매칭완료_준비완료_5.jpg"))
        val readyBounds = LetterboxDetector.detectGameBounds(readyRgb)
        val readyProfile = RoiProfiles.resolve(RoiProfileType.AUTO, readyBounds.width, readyBounds.height)
        val readyOpps = IconPartyRecognizer.identifyOpponentParty(
            readyRgb, readyProfile, readyBounds, pool, signatures,
        )
        val readyCorrect = readyOpps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
        val readyStr = readyOpps.joinToString(", ") {
            "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
        }
        println("[매칭완료_준비완료_5.jpg] OPP ($readyCorrect/6): $readyStr")
        assertEquals("Expected Regieleki(894) at slot 3 on ready 5 ($readyStr)", 894, readyOpps[3].speciesId)
        assertTrue("Opponent accuracy too low on ready 5: $readyCorrect/6 ($readyStr)", readyCorrect >= 5)
    }

    @Test
    fun `identifies Regieleki and Milotic on sample 6 select and ready`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        // 실제 상대: 플라엣테(670), 레지에레키(894), 망나뇽(149), 히드런(485), 밀로틱(350), 갑주무사(768)
        val expectedOppIds = listOf(670, 894, 149, 485, 350, 768)
        listOf("매칭완료_준비단계_6.jpg", "매칭완료_준비완료_6.jpg").forEach { filename ->
            val rgb = readPng(File("../../samples/team-preview/$filename"))
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val opps = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
            val correct = opps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
            val oppStr = opps.joinToString(", ") {
                "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
            }
            println("[$filename] OPP ($correct/6): $oppStr")
            assertEquals("Expected Regieleki(894) at slot 1 on $filename ($oppStr)", 894, opps[1].speciesId)
            assertEquals("Expected Milotic(350) at slot 4 on $filename ($oppStr)", 350, opps[4].speciesId)
            assertEquals("Expected 6/6 on $filename ($oppStr)", 6, correct)
        }
    }

    @Test
    fun `identifies Rillaboom and Regieleki instead of Simisage and Ampharos on sample 7`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        // 실제 상대: 라티아스(380), 한카리아스(445), 갑주무사(768), 고릴타(812), 히드런(485), 레지에레키(894)
        val expectedOppIds = listOf(380, 445, 768, 812, 485, 894)
        listOf("매칭완료_준비단계_7.jpg", "매칭완료_준비완료_7.jpg").forEach { filename ->
            val rgb = readPng(File("../../samples/team-preview/$filename"))
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val opps = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
            val correct = opps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
            val oppStr = opps.joinToString(", ") {
                "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
            }
            println("[$filename] OPP ($correct/6): $oppStr")
            assertEquals("Expected Rillaboom(812) at slot 3 on $filename ($oppStr)", 812, opps[3].speciesId)
            assertEquals("Expected Regieleki(894) at slot 5 on $filename ($oppStr)", 894, opps[5].speciesId)
            assertTrue(
                "Expected Regieleki confidence >= 0.75 on $filename (${opps[5].confidence})",
                opps[5].confidence >= 0.75f,
            )
            assertEquals("Expected 6/6 on $filename ($oppStr)", 6, correct)
        }
    }

    @Test
    fun `identifies all 6 opponents on sample 8 select and ready`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        // 실제 상대: 히드런(485), 팬텀(94), 누리레느(730), 한카리아스(445), 갑주무사(768), 라티오스(381)
        val expectedOppIds = listOf(485, 94, 730, 445, 768, 381)
        listOf("매칭완료_준비단계_8.jpg", "매칭완료_준비완료_8.jpg").forEach { filename ->
            val rgb = readPng(File("../../samples/team-preview/$filename"))
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val opps = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
            val correct = opps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
            val oppStr = opps.joinToString(", ") {
                "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
            }
            println("[$filename] OPP ($correct/6): $oppStr")
            assertEquals("Expected 6/6 on $filename ($oppStr)", 6, correct)
        }
    }

    @Test
    fun `identifies all 6 opponents on real 16x9 team preview sample`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        // 실제 16:9 상대: 하마돈(450), 알로라 나인테일(38), 싸리용(978), 히드런(485), 라티오스(381), 갑주무사(768)
        val expectedOppIds = listOf(450, 38, 978, 485, 381, 768)
        val rgb = readPng(File("../../samples/team-preview/매칭완료_16x9_1.png"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
        assertEquals(
            "Expected TEAM_PREVIEW on 16:9 sample",
            com.pokechampions.tracker.core.model.ScreenState.TEAM_PREVIEW,
            ScreenClassifier.classify(rgb, RoiProfileType.AUTO).state,
        )
        assertEquals("Expected SELECT layout on 16:9 sample", false, IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds))

        val opps = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
        val correct = opps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
        val oppStr = opps.joinToString(", ") {
            "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
        }
        println("[매칭완료_16x9_1.png] OPP ($correct/6): $oppStr")
        assertEquals("Expected 6/6 on 16:9 sample ($oppStr)", 6, correct)
    }

    @Test
    fun `identifies all 6 shiny opponents using shiny icon signatures`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val shinySigFile = File("src/main/assets/recognition/species_icon_signatures_shiny.csv")
        assertTrue("Shiny signature DB missing at ${shinySigFile.absolutePath}", shinySigFile.exists())
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val shinySignatures = IconSignatureParser.parse(shinySigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val nameByKey = pool.associate { (it.speciesId to it.formId) to it.nameKo }

        // 실제 전원 이로치 상대: 마릴리(184), 밀로틱(350), 입치트(303), 마스카나(908), 마폭시(655), 가디안(282)
        val expectedOppIds = listOf(184, 350, 303, 908, 655, 282)
        val rgb = readPng(File("../../samples/team-preview/매칭완료_이로치_1.jpg"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

        val opps = IconPartyRecognizer.identifyOpponentParty(
            image = rgb,
            profile = profile,
            bounds = bounds,
            candidates = pool,
            signatures = signatures,
            shinySignatures = shinySignatures,
        )
        val correct = opps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
        val oppStr = opps.joinToString(", ") {
            "${nameByKey[it.speciesId to it.formId]}(${(it.confidence * 100).toInt()}%)"
        }
        println("[매칭완료_이로치_1.jpg] OPP ($correct/6): $oppStr")
        assertEquals("Expected Shiny Azumarill(184) at slot 0 ($oppStr)", 184, opps[0].speciesId)
        assertEquals("Expected Shiny Mawile(303) at slot 2 ($oppStr)", 303, opps[2].speciesId)
        assertEquals("Expected Shiny Delphox(655) at slot 4 ($oppStr)", 655, opps[4].speciesId)
        assertTrue("Expected >= 5/6 on full-shiny sample ($oppStr)", correct >= 5)
    }

    @Test
    fun `sylveon cyan ribbon hue penalizes alcremie on red opponent card`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val sylveonSig = signatures[700 to 0]!!
        val alcremieSig = signatures[869 to 0]!!

        // 붉은 상대 카드에서 실제 3D 인게임 님피아 관측 히스토그램 (준비단계 / 준비완료)
        val sylveonSelectObs = intArrayOf(0, 0, 0, 0, 0, 0, 16, 27, 10, 0, 81, 21, 0, 367, 475)
        val sylveonReadyObs = intArrayOf(0, 0, 0, 0, 0, 0, 2, 35, 5, 16, 56, 24, 2, 389, 467)
        val shinySigFile = File("src/main/assets/recognition/species_icon_signatures_shiny.csv")
        val shinySignatures = IconSignatureParser.parse(shinySigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val shinyClefableSig = shinySignatures[36 to 0]!!

        listOf("select" to sylveonSelectObs, "ready" to sylveonReadyObs).forEach { (label, obs) ->
            val sylveonScore = IconPartyRecognizer.histogramIntersection(obs, sylveonSig.hist15, isLeftBlueCard = false)
            val alcremieScore = IconPartyRecognizer.histogramIntersection(obs, alcremieSig.hist15, isLeftBlueCard = false)
            val shinyClefableScore = IconPartyRecognizer.histogramIntersection(
                obs,
                shinyClefableSig.hist15,
                isLeftBlueCard = false,
            )
            assertTrue(
                "Expected Sylveon ($sylveonScore) > Alcremie ($alcremieScore) on $label",
                sylveonScore > alcremieScore,
            )
            assertTrue(
                "Expected Sylveon ($sylveonScore) > Shiny Clefable ($shinyClefableScore) on $label",
                sylveonScore > shinyClefableScore,
            )
        }

        // 반대로 하늘색이 전혀 없는 마휘핑 관측에서는 마휘핑이 우세해야 함
        val alcremieObs = intArrayOf(5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 80, 0, 360, 555)
        val sylveonOnAlcremie = IconPartyRecognizer.histogramIntersection(alcremieObs, sylveonSig.hist15, isLeftBlueCard = false)
        val alcremieOnAlcremie = IconPartyRecognizer.histogramIntersection(alcremieObs, alcremieSig.hist15, isLeftBlueCard = false)
        assertTrue(
            "Expected Alcremie ($alcremieOnAlcremie) > Sylveon ($sylveonOnAlcremie) when no blue hue is observed",
            alcremieOnAlcremie > sylveonOnAlcremie,
        )
    }

    @Test
    fun `assignUniqueSlots enforces species clause across different forms of same dex number`() {
        val pool = loadChampionsPoolSpecies()
        val heatRotom = pool.first { it.speciesId == 479 && it.formId == 1 }
        val baseRotom = pool.first { it.speciesId == 479 && it.formId == 0 }
        val annihilape = pool.first { it.speciesId == 979 && it.formId == 0 }

        val assigned = IconPartyRecognizer.assignUniqueSlots(
            listOf(
                0 to listOf(SlotIconMatch(0, heatRotom, 0.88f)),
                1 to listOf(
                    SlotIconMatch(0, baseRotom, 0.72f),
                    SlotIconMatch(0, annihilape, 0.68f),
                ),
            ),
        )
        assertEquals(479, assigned[0].species.speciesId)
        assertEquals(1, assigned[0].species.formId)
        assertEquals(
            "Base Rotom (479,0) must not be assigned when Heat Rotom (479,1) is already in the party",
            979,
            assigned[1].species.speciesId,
        )
    }

    @Test
    fun `annihilape histogram rejects base rotom with zero similarity`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val annihilapeSig = signatures[979 to 0]!!
        val baseRotomSig = signatures[479 to 0]!!

        // 저승갓숭(무채색 회색/흰색) 관측 히스토그램
        val annihilapeObs = intArrayOf(0, 0, 0, 0, 0, 0, 20, 30, 0, 0, 5, 20, 40, 520, 365)
        val rotomHist = IconPartyRecognizer.histogramIntersection(annihilapeObs, baseRotomSig.hist15, isLeftBlueCard = false)
        val apeHist = IconPartyRecognizer.histogramIntersection(annihilapeObs, annihilapeSig.hist15, isLeftBlueCard = false)
        assertTrue(
            "Expected Rotom histSim <= LOW_HIST_THRESHOLD on Annihilape ($rotomHist)",
            rotomHist <= IconPartyRecognizer.LOW_HIST_THRESHOLD,
        )
        assertTrue("Expected Annihilape histSim >= 0.85 ($apeHist)", apeHist >= 0.85f)
    }

    @Test
    fun `rillaboom outscores gogoat even when green hue shifts across bin 4 and 5`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val rillaboomSig = signatures[812 to 0]!!
        val gogoatSig = signatures[673 to 0]!!

        // 기기 색감/조명으로 고릴타의 진녹색이 bin 5(청록) 쪽으로 치우친 관측 히스토그램
        val shiftedRillaboomObs = intArrayOf(150, 200, 10, 0, 50, 250, 0, 0, 0, 0, 0, 5, 110, 205, 20)
        val rillaboomScore = IconPartyRecognizer.histogramIntersection(
            shiftedRillaboomObs,
            rillaboomSig.hist15,
            isLeftBlueCard = false,
        )
        val gogoatScore = IconPartyRecognizer.histogramIntersection(
            shiftedRillaboomObs,
            gogoatSig.hist15,
            isLeftBlueCard = false,
        )
        assertTrue(
            "Expected Rillaboom ($rillaboomScore) > Gogoat ($gogoatScore) when green shifts into bin 5",
            rillaboomScore > gogoatScore,
        )

        // 실제 고고트 관측에서는 고고트가 우세해야 함
        val gogoatObs = intArrayOf(140, 240, 5, 0, 5, 305, 0, 0, 0, 0, 0, 0, 15, 210, 80)
        val rillaboomOnGogoat = IconPartyRecognizer.histogramIntersection(
            gogoatObs,
            rillaboomSig.hist15,
            isLeftBlueCard = false,
        )
        val gogoatOnGogoat = IconPartyRecognizer.histogramIntersection(
            gogoatObs,
            gogoatSig.hist15,
            isLeftBlueCard = false,
        )
        assertTrue(
            "Expected Gogoat ($gogoatOnGogoat) > Rillaboom ($rillaboomOnGogoat) on actual Gogoat",
            gogoatOnGogoat > rillaboomOnGogoat,
        )
    }

    @Test
    fun `shiny meganium outscores shiny rillaboom when golden yellow falls in bin 1`() {
        val shinySigFile = File("src/main/assets/recognition/species_icon_signatures_shiny.csv")
        val shinySignatures = IconSignatureParser.parse(shinySigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val shinyMeganium = shinySignatures[154 to 0]!!
        val shinyRillaboom = shinySignatures[812 to 0]!!

        // 실제 이로치 메가니움 관측 히스토그램 (준비단계 / 준비완료)
        val selectObs = intArrayOf(230, 547, 103, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 95, 23)
        val readyObs = intArrayOf(125, 550, 37, 0, 0, 0, 0, 0, 0, 0, 0, 6, 181, 75, 25)
        listOf("select" to selectObs, "ready" to readyObs).forEach { (label, obs) ->
            val megScore = IconPartyRecognizer.histogramIntersection(obs, shinyMeganium.hist15, isLeftBlueCard = false)
            val rilScore = IconPartyRecognizer.histogramIntersection(obs, shinyRillaboom.hist15, isLeftBlueCard = false)
            assertTrue(
                "Expected Shiny Meganium ($megScore) > Shiny Rillaboom ($rilScore) on $label",
                megScore > rilScore,
            )
        }
    }

    @Test
    fun `white-washed transition frame without red opponent cards is rejected`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()
        val whiteWash = object : RgbImage {
            override val width = 1024
            override val height = 460
            override fun getRgb(x: Int, y: Int): Int = 0xE6E6E6
        }
        val bounds = PixelRect(0, 0, 1024, 460)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
        val opps = IconPartyRecognizer.identifyOpponentParty(whiteWash, profile, bounds, pool, signatures)
        assertEquals("White-washed transition frame must not produce fake NORMAL/ROCK party", 0, opps.size)
    }

    @Test
    fun `3d calibrated signatures distinguish slowking-g, shiny rillaboom, and delphox`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val shinySigFile = File("src/main/assets/recognition/species_icon_signatures_shiny.csv")
        val sigs = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val shinySigs = IconSignatureParser.parse(shinySigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }

        // 1) 가라르 야도킹(199,1) vs 가라르 야도란(80,2)
        val slowkingObs = intArrayOf(0, 37, 5, 0, 0, 1, 10, 7, 113, 311, 265, 3, 0, 123, 120)
        val slowkingScore = IconPartyRecognizer.histogramIntersection(slowkingObs, sigs[199 to 1]!!.hist15, false)
        val slowbroScore = IconPartyRecognizer.histogramIntersection(slowkingObs, sigs[80 to 2]!!.hist15, false)
        assertTrue("Expected Slowking-G ($slowkingScore) > Slowbro-G ($slowbroScore)", slowkingScore > slowbroScore + 0.20f)

        // 2) 이로치 고릴타(812,0) vs 이로치 고고트(673,0)
        val shinyRillaboomObs = intArrayOf(77, 389, 237, 0, 0, 0, 0, 0, 0, 0, 0, 0, 48, 221, 26)
        val rillaboomScore = IconPartyRecognizer.histogramIntersection(shinyRillaboomObs, shinySigs[812 to 0]!!.hist15, false)
        val gogoatScore = IconPartyRecognizer.histogramIntersection(shinyRillaboomObs, shinySigs[673 to 0]!!.hist15, false)
        assertTrue("Expected Shiny Rillaboom ($rillaboomScore) > Shiny Gogoat ($gogoatScore)", rillaboomScore > gogoatScore + 0.20f)

        // 3) 마폭시(655,0) vs 카디나르마(936,0)
        val delphoxObs = intArrayOf(601, 231, 1, 0, 0, 0, 0, 5, 7, 18, 33, 16, 25, 44, 14)
        val delphoxScore = IconPartyRecognizer.histogramIntersection(delphoxObs, sigs[655 to 0]!!.hist15, false)
        val armarougeScore = IconPartyRecognizer.histogramIntersection(delphoxObs, sigs[936 to 0]!!.hist15, false)
        assertTrue("Expected Delphox ($delphoxScore) > Armarouge ($armarougeScore)", delphoxScore > armarougeScore + 0.20f)
    }
}
