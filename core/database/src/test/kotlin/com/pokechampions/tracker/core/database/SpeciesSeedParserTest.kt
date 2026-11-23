package com.pokechampions.tracker.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
