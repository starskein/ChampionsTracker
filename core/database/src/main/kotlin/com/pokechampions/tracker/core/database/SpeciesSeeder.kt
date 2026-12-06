package com.pokechampions.tracker.core.database

import android.content.Context
import com.pokechampions.tracker.core.database.dao.SpeciesDao
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 버전 기반 포켓몬 마스터 데이터 시더.
 *
 * 앱 업데이트로 [CURRENT_SEED_VERSION]이 올라가면 기존 전적 DB를 건드리지 않고
 * `species_seed.csv`의 신규/변경 항목을 `upsertAll`로 자동 반영합니다.
 */
@Singleton
class SpeciesSeeder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val speciesDao: SpeciesDao,
) {
    /**
     * @return 실제 시딩이 수행되었으면 [CURRENT_SEED_VERSION], 이미 최신이면 null
     */
    suspend fun seedIfNeeded(lastSeededVersion: Int): Int? {
        val isEmpty = speciesDao.count() == 0
        if (!isEmpty && lastSeededVersion >= CURRENT_SEED_VERSION) return null

        val csv = context.assets.open(PokeChampionsDatabase.SPECIES_SEED_ASSET)
            .bufferedReader()
            .use { it.readText() }
        val species = SpeciesSeedParser.parse(csv)
        if (species.isNotEmpty()) {
            speciesDao.upsertAll(species)
        }
        return CURRENT_SEED_VERSION
    }

    companion object {
        /** `species_seed.csv` 패치/풀 갱신 시 이 값을 1씩 증가시킵니다. */
        const val CURRENT_SEED_VERSION = 4
    }
}
