package com.pokechampions.tracker.core.data.mapper

import com.pokechampions.tracker.core.database.dao.OpponentUsageRow
import com.pokechampions.tracker.core.database.entity.MatchEntity
import com.pokechampions.tracker.core.database.entity.MatchPickEntity
import com.pokechampions.tracker.core.database.entity.MatchWithOpponents
import com.pokechampions.tracker.core.database.entity.MyTeamEntity
import com.pokechampions.tracker.core.database.entity.MyTeamMemberEntity
import com.pokechampions.tracker.core.database.entity.MyTeamWithMembers
import com.pokechampions.tracker.core.database.entity.OpponentPokemonEntity
import com.pokechampions.tracker.core.database.entity.PokemonSpeciesEntity
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.MatchPick
import com.pokechampions.tracker.core.model.MyTeam
import com.pokechampions.tracker.core.model.MyTeamMember
import com.pokechampions.tracker.core.model.OpponentPokemon
import com.pokechampions.tracker.core.model.OpponentUsageStat
import com.pokechampions.tracker.core.model.PokemonSpecies

fun MatchWithOpponents.toDomain(): Match = Match(
    id = match.id,
    sessionUuid = match.sessionUuid,
    seasonId = match.seasonId,
    myTeamId = match.myTeamId,
    result = match.result,
    format = match.format,
    opponentName = match.opponentName,
    opponentRank = match.opponentRank,
    startedAt = match.startedAt,
    endedAt = match.endedAt,
    recognitionConfidence = match.recognitionConfidence,
    manuallyEdited = match.manuallyEdited,
    memo = match.memo,
    opponents = opponents.sortedBy { it.slot }.map { it.toDomain() },
    picks = picks.sortedBy { it.order }.map { it.toDomain() },
)

fun MatchPickEntity.toDomain(): MatchPick = MatchPick(
    id = id,
    matchId = matchId,
    side = side,
    speciesId = speciesId,
    order = order,
)

fun MatchPick.toEntity(matchId: Long = this.matchId): MatchPickEntity = MatchPickEntity(
    id = id,
    matchId = matchId,
    side = side,
    speciesId = speciesId,
    order = order,
)

fun OpponentPokemonEntity.toDomain(): OpponentPokemon = OpponentPokemon(
    id = id,
    matchId = matchId,
    slot = slot,
    speciesId = speciesId,
    formId = formId,
    confidence = confidence,
    manuallyCorrected = manuallyCorrected,
)

fun Match.toEntity(): MatchEntity = MatchEntity(
    id = id,
    sessionUuid = sessionUuid,
    seasonId = seasonId,
    myTeamId = myTeamId,
    result = result,
    format = format,
    opponentName = opponentName,
    opponentRank = opponentRank,
    startedAt = startedAt,
    endedAt = endedAt,
    recognitionConfidence = recognitionConfidence,
    manuallyEdited = manuallyEdited,
    memo = memo,
)

fun OpponentPokemon.toEntity(matchId: Long = this.matchId): OpponentPokemonEntity =
    OpponentPokemonEntity(
        id = id,
        matchId = matchId,
        slot = slot,
        speciesId = speciesId,
        formId = formId,
        confidence = confidence,
        manuallyCorrected = manuallyCorrected,
    )

fun PokemonSpeciesEntity.toDomain(): PokemonSpecies = PokemonSpecies(
    speciesId = speciesId,
    formId = formId,
    nameKo = nameKo,
    nameEn = nameEn,
    nameJa = nameJa,
    type1 = type1,
    type2 = type2,
    iconAsset = iconAsset,
    inCurrentPool = inCurrentPool,
)

fun OpponentUsageRow.toDomain(): OpponentUsageStat = OpponentUsageStat(
    speciesId = speciesId,
    formId = formId,
    encounters = encounters,
    winRate = winRate,
)

fun MyTeamWithMembers.toDomain(): MyTeam = MyTeam(
    id = team.id,
    name = team.name,
    createdAt = team.createdAt,
    archived = team.archived,
    members = members.sortedBy { it.slot }.map { it.toDomain() },
)

fun MyTeamMemberEntity.toDomain(): MyTeamMember = MyTeamMember(
    id = id,
    teamId = teamId,
    slot = slot,
    speciesId = speciesId,
    formId = formId,
    item = item,
    ability = ability,
)

fun MyTeam.toEntity(): MyTeamEntity = MyTeamEntity(
    id = id,
    name = name,
    createdAt = createdAt,
    archived = archived,
)

fun MyTeamMember.toEntity(teamId: Long = this.teamId): MyTeamMemberEntity = MyTeamMemberEntity(
    id = id,
    teamId = teamId,
    slot = slot,
    speciesId = speciesId,
    formId = formId,
    item = item,
    ability = ability,
)
