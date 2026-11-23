package com.pokechampions.tracker.core.database

import androidx.room.TypeConverter
import com.pokechampions.tracker.core.model.BattleFormat
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.PickSide

class Converters {

    @TypeConverter
    fun fromBattleResult(value: BattleResult): String = value.name

    @TypeConverter
    fun toBattleResult(value: String): BattleResult =
        BattleResult.entries.firstOrNull { it.name == value } ?: BattleResult.UNKNOWN

    @TypeConverter
    fun fromBattleFormat(value: BattleFormat): String = value.name

    @TypeConverter
    fun toBattleFormat(value: String): BattleFormat =
        BattleFormat.entries.firstOrNull { it.name == value } ?: BattleFormat.SINGLE

    @TypeConverter
    fun fromPickSide(value: PickSide): String = value.name

    @TypeConverter
    fun toPickSide(value: String): PickSide =
        PickSide.entries.firstOrNull { it.name == value } ?: PickSide.MINE
}
