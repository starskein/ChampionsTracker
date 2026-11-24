package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.PokemonSpecies
import com.pokechampions.tracker.core.model.RoiProfileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 실제 Phase 0 팀 프리뷰 샘플(매칭완료_준비단계_1.png)에 대해
 * 1) 18타입 배지 분류 정확도
 * 2) 339종 챔피언스 풀 + 공식 HOME 스프라이트 시그니처 기반 상대 파티 6마리 식별
 * 를 검증하는 회귀 테스트.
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
            setOf("DRAGON", "FLYING"),   // 보만다
            setOf("STEEL", "GHOST"),     // 타부자고
            setOf("NORMAL"),             // 이어롭
            setOf("GROUND"),             // 하마돈
            setOf("POISON", "WATER"),    // 더시마사리
            setOf("DARK", "STEEL"),      // 대도각참
        )

        profile.opponentSlotRois.forEachIndexed { slot, roi ->
            val t1 = TypeBadgeClassifier.classify(rgb, roi.type1.toPixelRect(bounds))
            val t2 = TypeBadgeClassifier.classify(rgb, roi.type2.toPixelRect(bounds))
            assertEquals("Slot $slot type mismatch", expected[slot], setOfNotNull(t1, t2))
        }
    }

    @Test
    fun `identifies opponent party 6 pokemon from real team preview sample`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        assertTrue("Signature DB missing at ${sigFile.absolutePath}", sigFile.exists())
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()

        val rgb = readPng(File("../../samples/team-preview/매칭완료_준비단계_1.png"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

        val opponents = IconPartyRecognizer.identifyOpponentParty(rgb, profile, bounds, pool, signatures)
        assertEquals(6, opponents.size)

        // Expected opponent speciesIds: Salamence(373), Gholdengo(1000), Lopunny(428),
        // Hippowdon(450), Toxapex(748), Kingambit(983)
        val expectedIds = listOf(373, 1000, 428, 450, 748, 983)
        val correctCount = opponents.zip(expectedIds).count { (pred, exp) -> pred.speciesId == exp }
        println("Identified opponents: ${opponents.map { "${it.slot}:${it.speciesId}(${it.confidence})" }} ($correctCount/6)")
        assertTrue("Expected at least 5/6 exact matches, got $correctCount/6: $opponents", correctCount >= 5)
    }
}
