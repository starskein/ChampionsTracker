package com.pokechampions.tracker.core.model

data class Season(
    val id: Long = 0,
    val name: String,
    val startAt: Long,
    val endAt: Long? = null,
)

data class MyTeam(
    val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val archived: Boolean = false,
    val members: List<MyTeamMember> = emptyList(),
)

data class MyTeamMember(
    val id: Long = 0,
    val teamId: Long = 0,
    val slot: Int,
    val speciesId: Int,
    val formId: Int = 0,
    val item: String? = null,
    val ability: String? = null,
)

data class OpponentPokemon(
    val id: Long = 0,
    val matchId: Long = 0,
    val slot: Int,
    val speciesId: Int,
    val formId: Int = 0,
    val confidence: Float = 1.0f,
    val manuallyCorrected: Boolean = false,
)

data class MatchPick(
    val id: Long = 0,
    val matchId: Long = 0,
    val side: PickSide,
    val speciesId: Int,
    val order: Int,
)

data class Match(
    val id: Long = 0,
    val sessionUuid: String,
    val seasonId: Long? = null,
    val myTeamId: Long? = null,
    val result: BattleResult,
    val format: BattleFormat = BattleFormat.SINGLE,
    val opponentName: String? = null,
    val opponentRank: Int? = null,
    val startedAt: Long,
    val endedAt: Long? = null,
    val recognitionConfidence: Float = 1.0f,
    val manuallyEdited: Boolean = false,
    val memo: String? = null,
    val opponents: List<OpponentPokemon> = emptyList(),
    val picks: List<MatchPick> = emptyList(),
)

data class OpponentUsageStat(
    val speciesId: Int,
    val formId: Int,
    val encounters: Int,
    val winRate: Double,
)
