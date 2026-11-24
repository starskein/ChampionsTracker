package com.pokechampions.tracker.core.capture

import com.pokechampions.tracker.core.model.ScreenState
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveFpsPolicyTest {

    @Test
    fun `returns state-specific adaptive intervals`() {
        assertEquals(1_000L, AdaptiveFpsPolicy.intervalMs(ScreenState.IDLE))
        assertEquals(250L, AdaptiveFpsPolicy.intervalMs(ScreenState.TEAM_PREVIEW))
        assertEquals(1_000L, AdaptiveFpsPolicy.intervalMs(ScreenState.BATTLE))
        assertEquals(250L, AdaptiveFpsPolicy.intervalMs(ScreenState.RESULT))
    }

    @Test
    fun `clamps manual fps override within safe bounds`() {
        assertEquals(1_000L, AdaptiveFpsPolicy.intervalMs(ScreenState.TEAM_PREVIEW, maxFpsOverride = 0))
        assertEquals(500L, AdaptiveFpsPolicy.intervalMs(ScreenState.IDLE, maxFpsOverride = 2))
        assertEquals(250L, AdaptiveFpsPolicy.intervalMs(ScreenState.IDLE, maxFpsOverride = 10))
    }
}
