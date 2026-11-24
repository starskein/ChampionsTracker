package com.pokechampions.tracker.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpeciesSeedParserTest {

    @Test
    fun `parses valid csv rows including single-type, form variants, and pool flag`() {
        val csv = """
            speciesId,formId,nameKo,nameEn,nameJa,type1,type2,iconAsset,inCurrentPool
            1018,0,브리두라스,Archaludon,ブリジュラス,STEEL,DRAGON,species_1018_0.png,1
            186,0,왕구리,Politoed,ニョロトノ,WATER,,species_186_0.png,0
            892,1,우라오스(연격),Urshifu Rapid Strike,ウーラオス(れんげき),FIGHTING,WATER,species_892_1.png
        """.trimIndent()

        val result = SpeciesSeedParser.parse(csv)

        assertEquals(3, result.size)
        assertEquals("브리두라스", result[0].nameKo)
        assertEquals("DRAGON", result[0].type2)
        assertTrue(result[0].inCurrentPool)
        assertNull(result[1].type2)
        assertFalse(result[1].inCurrentPool)
        assertEquals(1, result[2].formId)
        assertTrue(result[2].inCurrentPool)
    }

    @Test
    fun `skips malformed lines safely`() {
        val csv = """
            speciesId,formId,nameKo,nameEn,nameJa,type1,type2,iconAsset,inCurrentPool
            not_a_number,0,오류,Error,エラー,NORMAL,,err.png,1
            too,few,columns
            260,0,대짱이,Swampert,ラグラージ,WATER,GROUND,species_260_0.png,1
        """.trimIndent()

        val result = SpeciesSeedParser.parse(csv)

        assertEquals(1, result.size)
        assertEquals(260, result[0].speciesId)
    }

    @Test
    fun `bundled species_seed csv parses cleanly with unique keys and Champions pool`() {
        val assetFile = File("src/main/assets/databases/species_seed.csv")
        assertTrue("Expected bundled asset at ${assetFile.absolutePath}", assetFile.exists())

        val parsed = SpeciesSeedParser.parse(assetFile.readText(Charsets.UTF_8))

        assertTrue("Expected full national dex (>1000 rows), got ${parsed.size}", parsed.size > 1000)
        val uniqueKeys = parsed.map { it.speciesId to it.formId }.toSet()
        assertEquals("Duplicate (speciesId, formId) keys found", parsed.size, uniqueKeys.size)

        val currentPool = parsed.filter { it.inCurrentPool }
        assertTrue("Expected Champions pool (>200 entries), got ${currentPool.size}", currentPool.size > 200)

        val phase0Samples = setOf("브리두라스", "왕구리", "대짱이", "에이스번", "한카리아스", "핫삼", "보만다", "타부자고", "이어롭", "하마돈", "더시마사리", "대도각참")
        val poolNames = currentPool.map { it.nameKo }.toSet()
        assertTrue("Phase 0 sample species missing from current pool", poolNames.containsAll(phase0Samples))
    }
}
