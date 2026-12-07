package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.PokemonSpecies
import com.pokechampions.tracker.core.model.RoiProfileType
import com.pokechampions.tracker.core.model.ScreenState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ResolutionAndLetterboxTest {

    private class ArrayRgbImage(
        override val width: Int,
        override val height: Int,
        private val pixels: IntArray,
    ) : RgbImage {
        override fun getRgb(x: Int, y: Int): Int =
            pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)] and 0x00FFFFFF
    }

    private class ScaledRgbImage(
        private val src: RgbImage,
        override val width: Int,
        override val height: Int,
    ) : RgbImage {
        override fun getRgb(x: Int, y: Int): Int {
            val sx = ((x.toLong() * src.width) / width).toInt().coerceIn(0, src.width - 1)
            val sy = ((y.toLong() * src.height) / height).toInt().coerceIn(0, src.height - 1)
            return src.getRgb(sx, sy)
        }
    }

    private class LetterboxedRgbImage(
        private val src: RgbImage,
        private val padLeft: Int,
        private val padTop: Int,
        padRight: Int,
        padBottom: Int,
    ) : RgbImage {
        override val width: Int = src.width + padLeft + padRight
        override val height: Int = src.height + padTop + padBottom

        override fun getRgb(x: Int, y: Int): Int {
            val sx = x - padLeft
            val sy = y - padTop
            return if (sx in 0 until src.width && sy in 0 until src.height) {
                src.getRgb(sx, sy)
            } else {
                0x000000
            }
        }
    }

    private fun readImage(file: File): RgbImage {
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

    private fun loadSignatures(): Map<Pair<Int, Int>, IconSignature> {
        val sigFile = File("src/main/assets/recognition/species_icon_signatures.csv")
        return IconSignatureParser.parse(sigFile.readText(Charsets.UTF_8))
            .associateBy { it.speciesId to it.formId }
    }

    @Test
    fun `recognizes opponent party and my picks across HD+, FHD+, and WQHD+ 20x9 scales`() {
        val pool = loadChampionsPoolSpecies()
        val signatures = loadSignatures()
        val team6Ids = setOf(485, 768, 730, 812, 381, 373)
        val team6 = pool.filter { it.speciesId in team6Ids && it.formId == 0 }
        val expectedOppIds = listOf(279, 260, 1018, 398, 778, 497)

        val selectSrc = readImage(File("../../samples/team-preview/매칭완료_준비단계_4.jpg"))
        val readySrc = readImage(File("../../samples/team-preview/매칭완료_준비완료_4.jpg"))
        val targetSizes = listOf(
            800 to 360,
            1600 to 720,
            2400 to 1080,
            3200 to 1440,
        )

        targetSizes.forEach { (w, h) ->
            val scaledSelect = ScaledRgbImage(selectSrc, w, h)
            assertEquals("Expected TEAM_PREVIEW at ${w}x$h", ScreenState.TEAM_PREVIEW, ScreenClassifier.classify(scaledSelect).state)

            val scaled = ScaledRgbImage(readySrc, w, h)
            val bounds = LetterboxDetector.detectGameBounds(scaled)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val opps = IconPartyRecognizer.identifyOpponentParty(scaled, profile, bounds, pool, signatures)
            val oppCorrect = opps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
            assertTrue("Expected >=5/6 opponents at ${w}x$h, got $oppCorrect/6", oppCorrect >= 5)

            val selected = MyPickRecognizer.detectSelectedSlots(scaled, bounds)
            assertEquals("Expected selected slots [1,3,4] at ${w}x$h", listOf(1, 3, 4), selected)

            val myBySlot = IconPartyRecognizer.identifyMyPartyByIcons(scaled, profile, bounds, team6, signatures)
                .associate { it.slot to it.species.speciesId }
            val orderBySlot = selected.mapNotNull { slot ->
                MyPickRecognizer.detectOrderDigit(scaled, slot, bounds)?.let { slot to it }
            }.toMap()
            val picks = MyPickRecognizer.buildMyPicks(selected, myBySlot, orderBySlot)
            assertEquals("Expected exact picks at ${w}x$h", listOf(812, 768, 381), picks.map { it.speciesId })
        }
    }

    @Test
    fun `handles pillarbox and letterbox black bars without losing accuracy`() {
        val pool = loadChampionsPoolSpecies()
        val signatures = loadSignatures()
        val expectedOppIds = listOf(670, 894, 149, 485, 350, 768)

        val src = readImage(File("../../samples/team-preview/매칭완료_준비완료_6.jpg"))
        val cases = listOf(
            "pillarbox-21x9" to LetterboxedRgbImage(src, padLeft = 72, padTop = 0, padRight = 72, padBottom = 0),
            "letterbox-16x10" to LetterboxedRgbImage(src, padLeft = 0, padTop = 56, padRight = 0, padBottom = 56),
            "mixed-cutout" to LetterboxedRgbImage(src, padLeft = 48, padTop = 24, padRight = 32, padBottom = 24),
        )

        cases.forEach { (label, framed) ->
            val cls = ScreenClassifier.classify(framed)
            assertEquals("Expected TEAM_PREVIEW on $label", ScreenState.TEAM_PREVIEW, cls.state)

            val bounds = LetterboxDetector.detectGameBounds(framed)
            assertEquals("Game width mismatch on $label", src.width, bounds.width)
            assertEquals("Game height mismatch on $label", src.height, bounds.height)

            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val opps = IconPartyRecognizer.identifyOpponentParty(framed, profile, bounds, pool, signatures)
            val correct = opps.count { p -> expectedOppIds.getOrNull(p.slot) == p.speciesId }
            assertEquals("Expected 6/6 opponents on $label", 6, correct)
        }
    }

    @Test
    fun `classifies WIN and LOSE results accurately at HD+ 1600x720 and with letterbox`() {
        val winSrc = readImage(File("../../samples/result/매치 승리_3.jpg"))
        val loseSrc = readImage(File("../../samples/result/매치 패배_1.jpg"))

        listOf(
            "WIN-720p" to (ScaledRgbImage(winSrc, 1600, 720) to BattleResult.WIN),
            "LOSE-720p" to (ScaledRgbImage(loseSrc, 1600, 720) to BattleResult.LOSE),
            "WIN-pillarbox" to (LetterboxedRgbImage(winSrc, 64, 0, 64, 0) to BattleResult.WIN),
            "LOSE-letterbox" to (LetterboxedRgbImage(loseSrc, 0, 48, 0, 48) to BattleResult.LOSE),
        ).forEach { (label, pair) ->
            val (img, expected) = pair
            assertEquals("Expected RESULT screen on $label", ScreenState.RESULT, ScreenClassifier.classify(img).state)
            val bounds = LetterboxDetector.detectGameBounds(img)
            val profile = RoiProfiles.resolve(RoiProfileType.AUTO, bounds.width, bounds.height)
            val pred = ResultVisualClassifier.classifySymmetric(
                image = img,
                myResultBadgeRect = profile.myResultBadge.toPixelRect(bounds),
                oppResultBadgeRect = profile.oppResultBadge.toPixelRect(bounds),
            )
            assertEquals("Expected $expected on $label", expected, pred?.result)
        }
    }

    @Test
    fun `ignores portrait frames even if they contain team preview colors`() {
        val src = readImage(File("../../samples/team-preview/매칭완료_준비완료_4.jpg"))
        val portrait = ScaledRgbImage(src, 720, 1600)
        assertEquals(ScreenState.IDLE, ScreenClassifier.classify(portrait).state)
    }
}
