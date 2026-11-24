package com.pokechampions.tracker.core.recognition

import com.pokechampions.tracker.core.model.GameLanguage
import com.pokechampions.tracker.core.model.MyTeam
import com.pokechampions.tracker.core.model.MyTeamMember
import com.pokechampions.tracker.core.model.PokemonSpecies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MyPartyDetectorTest {

    private val candidates = listOf(
        PokemonSpecies(1018, 0, "브리두라스", "Archaludon", "ブリジュラス", "STEEL", "DRAGON", "", true),
        PokemonSpecies(186, 0, "왕구리", "Politoed", "ニョロトノ", "WATER", null, "", true),
        PokemonSpecies(260, 0, "대짱이", "Swampert", "ラグラージ", "WATER", "GROUND", "", true),
        PokemonSpecies(815, 0, "에이스번", "Cinderace", "エースバーン", "FIRE", null, "", true),
        PokemonSpecies(445, 0, "한카리아스", "Garchomp", "ガブリアス", "DRAGON", "GROUND", "", true),
        PokemonSpecies(212, 0, "핫삼", "Scizor", "ハッサム", "BUG", "STEEL", "", true),
        PokemonSpecies(373, 0, "보만다", "Salamence", "ボーマンダ", "DRAGON", "FLYING", "", true),
    )

    @Test
    fun `extracts 6 pokemon and ignores held item lines from real preview OCR`() {
        val ocrLines = listOf(
            "브리두라스",
            "자뭉열매",
            "왕구리",
            "탈출버튼",
            "대짱이",
            "대짱이나이트",
            "에이스번",
            "구애스카프",
            "한카리아스",
            "한카리아스나이트Z",
            "핫삼",
            "울퉁불퉁멧",
        )

        val detected = MyPartyDetector.extractPartyFromOcrLines(ocrLines, candidates, GameLanguage.KOREAN)

        assertEquals(6, detected.size)
        assertEquals(
            listOf(1018, 186, 260, 815, 445, 212),
            detected.map { it.speciesId },
        )
    }

    @Test
    fun `extracts 6 pokemon even when gender symbols are attached in OCR`() {
        val ocrLines = listOf(
            "브리두라스 ♀",
            "자뭉열매",
            "왕구리 ♀",
            "탈출버튼",
            "대짱이 ♂",
            "대짱이나이트",
            "에이스번 ♀",
            "구애스카프",
            "한카리아스 ♀",
            "한카리아스나이트Z",
            "핫삼 ♂",
            "울퉁불퉁멧",
        )

        val detected = MyPartyDetector.extractPartyFromOcrLines(ocrLines, candidates, GameLanguage.KOREAN)

        assertEquals(6, detected.size)
        assertEquals(
            listOf(1018, 186, 260, 815, 445, 212),
            detected.map { it.speciesId },
        )
    }

    @Test
    fun `matches existing team when 5 or 6 members overlap`() {
        val existing = MyTeam(
            id = 42L,
            name = "비파티",
            createdAt = 1_000L,
            members = listOf(1018, 186, 260, 815, 445, 212).mapIndexed { i, id ->
                MyTeamMember(slot = i, speciesId = id)
            },
        )
        val detected = candidates.take(6)

        val matched = MyPartyDetector.findMatchingTeam(detected, listOf(existing))
        assertNotNull(matched)
        assertEquals(42L, matched?.id)

        val differentTeam = MyTeam(
            id = 99L,
            name = "다른 파티",
            createdAt = 2_000L,
            members = listOf(373).mapIndexed { i, id -> MyTeamMember(slot = i, speciesId = id) },
        )
        assertNull(MyPartyDetector.findMatchingTeam(detected, listOf(differentTeam)))
    }

    @Test
    fun `builds readable auto team name`() {
        val name = MyPartyDetector.buildAutoTeamName(candidates.take(6), GameLanguage.KOREAN)
        assertEquals("자동 감지 · 브리두라스 외 5", name)
    }
}
