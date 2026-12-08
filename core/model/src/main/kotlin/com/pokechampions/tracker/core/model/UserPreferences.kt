package com.pokechampions.tracker.core.model

data class UserPreferences(
    val captureFps: Int = DEFAULT_CAPTURE_FPS,
    val gameLanguage: GameLanguage = GameLanguage.KOREAN,
    val roiProfile: RoiProfileType = RoiProfileType.AUTO,
    val saveDebugSnapshots: Boolean = false,
    val showDebugLog: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val activeTeamId: Long? = null,
) {
    companion object {
        const val DEFAULT_CAPTURE_FPS = 2
    }
}
