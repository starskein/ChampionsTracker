package com.pokechampions.tracker.core.recognition

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

data class IconSignature(
    val speciesId: Int,
    val formId: Int,
    val dhash: Long,
    val hist15: IntArray,
    val aspect100: Int = 100,
) {
    override fun equals(other: Any?): Boolean =
        other is IconSignature &&
            speciesId == other.speciesId &&
            formId == other.formId &&
            dhash == other.dhash &&
            hist15.contentEquals(other.hist15) &&
            aspect100 == other.aspect100

    override fun hashCode(): Int {
        var result = speciesId
        result = 31 * result + formId
        result = 31 * result + dhash.hashCode()
        result = 31 * result + hist15.contentHashCode()
        result = 31 * result + aspect100
        return result
    }
}

object IconSignatureParser {

    private const val EXPECTED_COLS = 4
    private const val HIST_BINS = 15
    private const val DEFAULT_ASPECT_100 = 100

    fun parse(csvContent: String): List<IconSignature> =
        csvContent
            .lineSequence()
            .drop(1)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split(",")
                if (parts.size < EXPECTED_COLS) return@mapNotNull null
                val sid = parts[0].toIntOrNull() ?: return@mapNotNull null
                val fid = parts[1].toIntOrNull() ?: 0
                val dhash = parts[2].toULongOrNull(16)?.toLong() ?: return@mapNotNull null
                val hist = parts[3].split(";").mapNotNull { it.toIntOrNull() }.toIntArray()
                if (hist.size != HIST_BINS) return@mapNotNull null
                val aspect100 = parts.getOrNull(4)?.toIntOrNull() ?: DEFAULT_ASPECT_100
                IconSignature(sid, fid, dhash, hist, aspect100)
            }
            .toList()
}

@Singleton
class IconSignatureStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val cached: Map<Pair<Int, Int>, IconSignature> by lazy {
        runCatching {
            val csv = context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
            IconSignatureParser.parse(csv).associateBy { it.speciesId to it.formId }
        }.onFailure {
            Timber.e(it, "Failed to load icon signatures asset")
        }.getOrDefault(emptyMap())
    }

    private val cachedShiny: Map<Pair<Int, Int>, IconSignature> by lazy {
        runCatching {
            val csv = context.assets.open(SHINY_ASSET_PATH).bufferedReader().use { it.readText() }
            IconSignatureParser.parse(csv).associateBy { it.speciesId to it.formId }
        }.onFailure {
            Timber.w(it, "Failed to load shiny icon signatures asset")
        }.getOrDefault(emptyMap())
    }

    fun allSignatures(): Map<Pair<Int, Int>, IconSignature> = cached

    fun allShinySignatures(): Map<Pair<Int, Int>, IconSignature> = cachedShiny

    companion object {
        const val ASSET_PATH = "recognition/species_icon_signatures.csv"
        const val SHINY_ASSET_PATH = "recognition/species_icon_signatures_shiny.csv"
    }
}
