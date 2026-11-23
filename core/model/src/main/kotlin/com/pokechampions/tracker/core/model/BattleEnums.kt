package com.pokechampions.tracker.core.model

enum class BattleResult {
    WIN,
    LOSE,
    DRAW,
    UNKNOWN,
}

enum class BattleFormat {
    SINGLE,
    DOUBLE,
}

enum class PickSide {
    MINE,
    OPPONENT,
}

enum class GameLanguage(val code: String, val displayName: String) {
    KOREAN("ko", "한국어"),
    ENGLISH("en", "English"),
    JAPANESE("ja", "日本語"),
}

enum class RoiProfileType(val label: String) {
    AUTO("자동 감지"),
    RATIO_20_9("20:9 (Galaxy S 시리즈 등)"),
    RATIO_19_5_9("19.5:9"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3 (태블릿)"),
}
