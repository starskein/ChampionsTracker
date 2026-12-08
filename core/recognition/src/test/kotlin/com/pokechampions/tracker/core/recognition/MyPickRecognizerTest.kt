package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.PickSide
import com.pokechampions.tracker.core.model.PokemonSpecies
import com.pokechampions.tracker.core.model.RoiProfileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MyPickRecognizerTest {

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
        return file.readLines(Charsets.UTF_8)
            .drop(1)
            .mapNotNull { line ->
                val p = line.split(",")
                if (p.size < 9 || p[8] != "1") return@mapNotNull null
                PokemonSpecies(p[0].toInt(), p[1].toInt(), p[2], p[3], p[4], p[5], p[6].ifBlank { null }, p[7], true)
            }
    }

    @Test
    fun `detects exact 3 selected slots and species on real ready preview samples`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val pool = loadChampionsPoolSpecies()

        listOf("매칭완료_준비완료_1.png", "매칭완료_준비완료_2.png").forEach { filename ->
            val rgb = readPng(File("../../samples/team-preview/$filename"))
            val bounds = LetterboxDetector.detectGameBounds(rgb)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

            val selectedSlots = MyPickRecognizer.detectSelectedSlots(rgb, bounds)
            assertEquals("Expected slots 0, 1, 2 selected on $filename", listOf(0, 1, 2), selectedSlots)

            val myBySlot = IconPartyRecognizer.identifyMyPartyByIcons(rgb, profile, bounds, pool, signatures)
                .associate { it.slot to it.species.speciesId }
            val orderBySlot = selectedSlots.mapNotNull { slot ->
                MyPickRecognizer.detectOrderDigit(rgb, slot, bounds)?.let { slot to it }
            }.toMap()
            // 실제 샘플: slot 0 = 순번 3 (브리두라스 1018), slot 1 = 순번 2 (왕구리 186), slot 2 = 순번 1 (대짱이 260)
            assertEquals("Expected exact order digits on $filename", mapOf(0 to 3, 1 to 2, 2 to 1), orderBySlot)

            val picks = MyPickRecognizer.buildMyPicks(selectedSlots, myBySlot, orderBySlot)

            assertEquals(3, picks.size)
            assertTrue(picks.all { it.side == PickSide.MINE })
            assertEquals(listOf(260, 186, 1018), picks.map { it.speciesId })
            assertEquals(listOf(1, 2, 3), picks.map { it.order })
        }
    }

    @Test
    fun `detects lower-slot picks and order digits on ready sample 4 with team6 candidates`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val team6Ids = setOf(485, 768, 730, 812, 381, 373)
        val team6 = loadChampionsPoolSpecies().filter { it.speciesId in team6Ids && it.formId == 0 }

        val rgb = readPng(File("../../samples/team-preview/매칭완료_준비완료_4.jpg"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

        val selectedSlots = MyPickRecognizer.detectSelectedSlots(rgb, bounds)
        assertEquals(listOf(1, 3, 4), selectedSlots)

        val myBySlot = IconPartyRecognizer.identifyMyPartyByIcons(rgb, profile, bounds, team6, signatures)
            .associate { it.slot to it.species.speciesId }
        val orderBySlot = selectedSlots.mapNotNull { slot ->
            MyPickRecognizer.detectOrderDigit(rgb, slot, bounds)?.let { slot to it }
        }.toMap()
        // 실제 선출: slot 3 = 순번 1 (고릴타 812), slot 1 = 순번 2 (갑주무사 768), slot 4 = 순번 3 (라티오스 381)
        assertEquals(mapOf(1 to 2, 3 to 1, 4 to 3), orderBySlot)

        val picks = MyPickRecognizer.buildMyPicks(selectedSlots, myBySlot, orderBySlot)
        assertEquals(listOf(812, 768, 381), picks.map { it.speciesId })
        assertEquals(listOf(1, 2, 3), picks.map { it.order })
    }

    @Test
    fun `detects bottom-3 picks on ready sample 8 with team6 candidates`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val team6Ids = setOf(908, 381, 373, 485, 768, 730)
        val team6 = loadChampionsPoolSpecies().filter { it.speciesId in team6Ids && it.formId == 0 }

        val rgb = readPng(File("../../samples/team-preview/매칭완료_준비완료_8.jpg"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

        assertTrue("Expected READY layout on sample 8", IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds))
        val selectedSlots = MyPickRecognizer.detectSelectedSlots(rgb, bounds)
        assertEquals(listOf(3, 4, 5), selectedSlots)

        val myBySlot = IconPartyRecognizer.identifyMyPartyByIcons(rgb, profile, bounds, team6, signatures)
            .associate { it.slot to it.species.speciesId }
        val orderBySlot = selectedSlots.mapNotNull { slot ->
            MyPickRecognizer.detectOrderDigit(rgb, slot, bounds)?.let { slot to it }
        }.toMap()
        // 실제 선출: slot 5 = 순번 1 (누리레느 730), slot 4 = 순번 2 (갑주무사 768), slot 3 = 순번 3 (히드런 485)
        assertEquals(mapOf(3 to 3, 4 to 2, 5 to 1), orderBySlot)

        val picks = MyPickRecognizer.buildMyPicks(selectedSlots, myBySlot, orderBySlot)
        assertEquals(listOf(730, 768, 485), picks.map { it.speciesId })
        assertEquals(listOf(1, 2, 3), picks.map { it.order })
    }

    @Test
    fun `detects 3 picks on real 4x3 ready preview sample`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val team6Ids = setOf(908, 381, 373, 485, 768, 730)
        val team6 = loadChampionsPoolSpecies().filter { it.speciesId in team6Ids && it.formId == 0 }

        val rgb = readPng(File("../../samples/team-preview/매칭완료_준비완료_4x3_1.jpg"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

        assertTrue("Expected READY layout on 4:3 sample", IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds))
        val selectedSlots = MyPickRecognizer.detectSelectedSlots(rgb, bounds)
        assertEquals(listOf(1, 3, 4), selectedSlots)

        val myBySlot = IconPartyRecognizer.identifyMyPartyByIcons(rgb, profile, bounds, team6, signatures)
            .associate { it.slot to it.species.speciesId }
        val orderBySlot = selectedSlots.mapNotNull { slot ->
            MyPickRecognizer.detectOrderDigit(rgb, slot, bounds)?.let { slot to it }
        }.toMap()
        // 실제 선출 3마리: 갑주무사(768), 히드런(485), 라티오스(381)
        val picks = MyPickRecognizer.buildMyPicks(selectedSlots, myBySlot, orderBySlot)
        assertEquals(3, picks.size)
        assertTrue(
            "Expected at least 2 of 3 picked species on 4:3 sample (${picks.map { it.speciesId }})",
            picks.map { it.speciesId }.toSet().intersect(setOf(768, 485, 381)).size >= 2,
        )
        assertEquals(listOf(1, 2, 3), picks.map { it.order })
    }

    @Test
    fun `detects all 4 double battle picks and order digits 1 to 4`() {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        val signatures = IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
        val team6Ids = setOf(908, 381, 373, 485, 768, 730)
        val team6 = loadChampionsPoolSpecies().filter { it.speciesId in team6Ids && it.formId == 0 }

        val rgb = readPng(File("../../samples/team-preview/매칭완료_더블_준비완료_1.jpg"))
        val bounds = LetterboxDetector.detectGameBounds(rgb)
        val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)

        assertTrue("Expected READY layout on double sample", IconPartyRecognizer.isReadyPreviewLayout(rgb, bounds))
        val selectedSlots = MyPickRecognizer.detectSelectedSlots(rgb, bounds)
        assertEquals(listOf(1, 3, 4, 5), selectedSlots)

        val myBySlot = IconPartyRecognizer.identifyMyPartyByIcons(rgb, profile, bounds, team6, signatures)
            .associate { it.slot to it.species.speciesId }
        val orderBySlot = selectedSlots.mapNotNull { slot ->
            MyPickRecognizer.detectOrderDigit(rgb, slot, bounds)?.let { slot to it }
        }.toMap()
        // 실제 더블 선출: 1.갑주무사(768, slot 4) -> 2.누리레느(730, slot 5) -> 3.라티오스(381, slot 1) -> 4.히드런(485, slot 3)
        assertEquals(mapOf(1 to 3, 3 to 4, 4 to 1, 5 to 2), orderBySlot)

        val picks = MyPickRecognizer.buildMyPicks(selectedSlots, myBySlot, orderBySlot)
        assertEquals(listOf(768, 730, 381, 485), picks.map { it.speciesId })
        assertEquals(listOf(1, 2, 3, 4), picks.map { it.order })
    }
}
